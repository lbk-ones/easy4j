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
package io.github.lbkones.context;

import io.github.lbkones.pure.time.SystemClock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;

import java.util.concurrent.TimeUnit;

/**
 * 每个容器刷新后按 Bean 定义顺序注册本容器提供的组件。子容器事件向上传播时，
 * 父容器只处理自己的事件，避免重复注册或将组件放入其他容器。
 */
@Slf4j
public class Easy4jContextAutoRegister implements ApplicationListener<ContextRefreshedEvent> {

    @Autowired
    private ApplicationContext owner;

    @Autowired
    private Easy4jContext easy4jContext;

    private boolean initialized;

    /**
     * 只执行一次本地回调，全部成功后发布完成事件。失败时允许后续刷新重试，
     * 已经执行的回调由实现方保证可重复调用。
     *
     * @param event Spring 刷新事件，可能来自下级容器
     */
    @Override
    public synchronized void onApplicationEvent(ContextRefreshedEvent event) {
        if (initialized || event.getApplicationContext() != owner) {
            return;
        }
        initialized = true;
        try {
            for (AutoRegisterContext callback : owner.getBeansOfType(AutoRegisterContext.class).values()) {
                long start = SystemClock.nanoTime();
                callback.registerToContext(easy4jContext);
                log.debug("上下文组件 {} 注册耗时 {} ms", callback.getName(),
                        TimeUnit.NANOSECONDS.toMillis(SystemClock.nanoTime() - start));
            }
        } catch (RuntimeException | Error failure) {
            initialized = false;
            throw failure;
        }
        owner.publishEvent(new RegisterEvent(this, easy4jContext));
    }
}
