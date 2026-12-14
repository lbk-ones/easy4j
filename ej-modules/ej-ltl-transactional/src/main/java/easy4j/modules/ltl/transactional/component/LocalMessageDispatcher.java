/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package easy4j.modules.ltl.transactional.component;

import easy4j.infra.base.properties.LtlProperties;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.modules.ltl.transactional.LocalMessage;
import easy4j.modules.ltl.transactional.LocalMessageHandler;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.core.Assert;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 从数据库驱动已提交消息的投递。每个应用上下文最多有一个后台轮询线程，
 * 多实例间通过数据库租约协调，关闭时停止轮询并中断正在执行的后台任务。
 */
@Slf4j
public class LocalMessageDispatcher implements SmartLifecycle {
    private final LtlTransactionService service;
    private final LtlProperties properties;
    private final boolean autoDdlDisabled;
    private final Map<String, LocalMessageHandler> handlers;
    private ScheduledExecutorService executor;

    /**
     * 创建投递器，并验证同一个主题只注册一个处理器。
     *
     * @param service 负责数据访问和状态转换的服务
     * @param properties 已绑定的投递配置
     * @param handlers 应用注册的主题处理器，可为空列表
     */
    public LocalMessageDispatcher(LtlTransactionService service, LtlProperties properties,
                                  List<LocalMessageHandler> handlers) {
        this(service, properties, handlers, Easy4j.isDbAutoDdlDisabled(null));
    }

    /**
     * 在应用启动时固定全局开关，保留手动投递能力，避免调度线程跨应用读取配置。
     *
     * @param service 负责消息状态转换的服务
     * @param properties 当前应用的本地消息设置
     * @param handlers 主题处理器列表，可为空列表
     * @param autoDdlDisabled 全局禁用自动建表时为真，此时不启动轮询
     */
    public LocalMessageDispatcher(LtlTransactionService service, LtlProperties properties,
                                  List<LocalMessageHandler> handlers, boolean autoDdlDisabled) {
        this.service = service;
        this.properties = properties;
        this.autoDdlDisabled = autoDdlDisabled;
        Map<String, LocalMessageHandler> routes = new LinkedHashMap<>();
        for (LocalMessageHandler handler : handlers) {
            String topic = handler.topic();
            LtlTransactionService.checkTopic(topic);
            Assert.state(routes.putIfAbsent(topic, handler) == null, "本地消息主题 {} 注册了多个处理器", topic);
        }
        this.handlers = Map.copyOf(routes);
    }

    /**
     * 容器完成 Bean 装配后安排轮询，同一实例重复启动保持幂等。
     */
    @Override
    public synchronized void start() {
        if (executor != null || !isAutoStartup()) return;
        executor = Easy4jThreads.newSingleThreadScheduledExecutor("easy4j-ltl-outbox-", true);
        executor.scheduleWithFixedDelay(this::runPoll, 0, properties.getPollInterval().toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * 停止当前后台线程。进程退出前没有提交的回执由租约过期后的领取处理。
     */
    @Override
    public synchronized void stop() {
        if (executor == null) return;
        executor.shutdownNow();
        executor = null;
    }

    /**
     * 返回当前是否已经安排后台任务。
     *
     * @return 后台投递器已启动时为真
     */
    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }

    /**
     * 让只发布消息的实例可以保留发件能力而不启动后台投递。
     *
     * @return 是否由 Spring 自动启动轮询
     */
    @Override
    public boolean isAutoStartup() {
        return !autoDdlDisabled && properties.isDispatchEnabled();
    }

    /**
     * 在无业务事务的线程中执行一轮有上限的领取和投递，适用于手工触发和回归测试。
     *
     * @return 本轮实际调用处理流程的消息数，含成功及失败
     * @throws IllegalStateException 调用线程正在持有业务事务
     */
    public int dispatchOnce() {
        Assert.state(!TransactionSynchronizationManager.isActualTransactionActive(),
                "本地消息后台投递需要在业务事务之外运行");
        int handled = 0;
        for (String id : service.candidates()) {
            if (Thread.currentThread().isInterrupted()) break;
            String token = UUID.randomUUID().toString();
            LocalMessage message = service.claim(id, token);
            if (message == null) continue;
            deliver(id, token, message);
            handled++;
        }
        return handled;
    }

    /**
     * 在数据库事务之外执行处理器逻辑并提交带令牌的回执。处理器异常按消息预算处理。
     *
     * @param id 数据库中的稳定消息 ID
     * @param token 当前领取的独占令牌
     * @param message 本次领取时读取的消息
     */
    private void deliver(String id, String token, LocalMessage message) {
        int attempts = message.getDeliveryAttempts();
        int retries = message.getMaxRetries();
        String topic = message.getTopic();
        Throwable failure = null;
        try {
            var handler = handlers.get(topic);
            Assert.state(handler != null, "本地消息主题 {} 没有注册处理器", topic);
            handler.handle(message);
        } catch (Exception | AssertionError | LinkageError error) {
            failure = error;
        }
        if (failure instanceof InterruptedException) {
            /*
             * 容器停止时中断可能发生在外部调用已产生效果之后。保留租约，后续由其他节点重新判断。
             */
            Thread.currentThread().interrupt();
            return;
        }
        if (!service.complete(id, token, attempts, retries, failure)) {
            log.debug("本地消息 {} 的租约已被其他投递接管", id);
        } else if (failure != null) {
            log.warn("本地消息投递失败，消息 ID {}，主题 {}，尝试次数 {}，异常类型 {}",
                    id, topic, attempts, failure.getClass().getSimpleName());
        }
    }

    /**
     * 执行周期任务。数据库暂时不可用时保留下次轮询机会。
     */
    private void runPoll() {
        try {
            dispatchOnce();
        } catch (RuntimeException failure) {
            log.error("本地消息轮询失败", failure);
        }
    }
}
