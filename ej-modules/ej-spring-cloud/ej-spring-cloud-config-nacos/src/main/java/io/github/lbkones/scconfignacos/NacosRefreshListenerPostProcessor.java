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
package io.github.lbkones.scconfignacos;

import com.alibaba.cloud.nacos.configdata.NacosConfigRefreshEventListener;
import com.alibaba.cloud.nacos.refresh.NacosConfigRefreshEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.cloud.autoconfigure.RefreshAutoConfiguration;
import org.springframework.cloud.autoconfigure.RefreshAutoConfiguration.RefreshProperties;
import org.springframework.cloud.context.refresh.ConfigDataContextRefresher;
import org.springframework.cloud.context.scope.refresh.RefreshScope;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * 为当前容器的默认刷新器增加失败恢复，并在 SCA 转发配置变更时隔离同步刷新异常。
 * 组件由容器负责释放，启动错误和手动刷新异常仍向调用方传播。
 */
@Slf4j
final class NacosRefreshListenerPostProcessor implements BeanPostProcessor {
    private final ConfigurableApplicationContext context;

    /**
     * 只保存当前容器，在 Spring Cloud 已选择默认刷新器后再访问相关 Bean。
     *
     * @param context 注册后处理器的应用上下文
     */
    NacosRefreshListenerPostProcessor(ConfigurableApplicationContext context) {
        this.context = context;
    }

    /**
     * 仅接管 Spring Cloud 默认的 Config Data 刷新器，保留应用自定义刷新器及禁用开关。
     * 在监听器注册前替换，继续由 Spring Cloud 注入原始 SpringApplication。
     *
     * @param bean 待初始化组件
     * @param beanName 当前容器中的组件名称
     * @return 按本容器配置构造的刷新器，其他组件原样返回
     */
    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean.getClass() != ConfigDataContextRefresher.class
                || !"configDataContextRefresher".equals(beanName)
                || NacosConfigSnapshot.get(context.getEnvironment()) == null) {
            return bean;
        }
        var factory = context.getBeanFactory();
        if (!factory.containsBeanDefinition(beanName)) {
            return bean;
        }
        String owner = factory.getBeanDefinition(beanName).getFactoryBeanName();
        if (owner == null || !factory.isTypeMatch(owner, RefreshAutoConfiguration.class)) {
            return bean;
        }
        return new ScaConfigDataContextRefresher(context, context.getBean(RefreshScope.class),
                context.getBean(RefreshProperties.class));
    }

    /**
     * 装饰 SCA 已绑定应用上下文的刷新监听器，保留原有 Bean 类型和事件转发逻辑。
     *
     * @param bean 已完成初始化的组件
     * @param beanName 当前容器中的组件名称
     * @return 包装后的刷新监听器，其他组件原样返回
     */
    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (!"nacosConfigSpringCloudRefreshEventListener".equals(beanName)
                || !(bean instanceof NacosConfigRefreshEventListener listener)) {
            return bean;
        }
        return new NacosConfigRefreshEventListener() {
            /**
             * 转发本次推送，刷新失败时记录配置标识和异常，等待后续变更。
             *
             * @param event 由 SCA 发布的配置变更事件
             * @throws RuntimeException 非 Nacos 刷新事件的处理异常
             * @throws Error 虚拟机错误、线程终止或非 Nacos 刷新事件的错误
             */
            @Override
            public void onApplicationEvent(ApplicationEvent event) {
                try {
                    listener.onApplicationEvent(event);
                } catch (RuntimeException | Error failure) {
                    if (!(event instanceof NacosConfigRefreshEvent change)
                            || failure instanceof VirtualMachineError || failure instanceof ThreadDeath) {
                        throw failure;
                    }
                    /*
                     * Nacos 只在回调正常返回后更新 lastCallMd5。在刷新链因异常中止后
                     * 处理失败，防止客户端重复投递，也避免继续执行剩余环境处理器。
                     */
                    log.error("Nacos 配置刷新失败，等待下一次变更，dataId={}, group={}",
                            change.getDataId(), change.getGroup(), failure);
                }
            }
        };
    }
}
