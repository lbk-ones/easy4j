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

import io.github.lbkones.base.resolve.StandAbstractEasy4jResolve;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.CommandLineRunner;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * 在环境处理链完成后初始化当前应用的 Nacos 订阅值。
 * 只消费 Spring Cloud 合并后的快照，不另开 SDK 连接或异步写入线程。
 * 保留原有 Runner 生命周期接口，监听器随所属容器关闭而释放。
 */
public class ScaRunner extends StandAbstractEasy4jResolve
        implements ApplicationContextInitializer<ConfigurableApplicationContext>, InitializingBean,
        CommandLineRunner, DisposableBean {

    /**
     * 启动阶段在环境处理完成后、应用 Bean 创建前提供订阅初值。
     * 手动创建原生刷新器时，等待其合并环境并发布变更事件后再同步订阅。
     *
     * @param context 当前应用上下文
     */
    @Override
    public void initialize(ConfigurableApplicationContext context) {
        ConfigurableEnvironment environment = context.getEnvironment();
        NacosConfigSnapshot initial = NacosConfigSnapshot.get(environment);
        if (initial == null) {
            return;
        }
        initial.commit(environment);
        context.addApplicationListener(event -> {
            if (event instanceof EnvironmentChangeEvent && event.getSource() == context) {
                NacosConfigSnapshot current = NacosConfigSnapshot.get(environment);
                /*
                 * 受管刷新器还要等待重绑定和 RefreshScope 全部成功后才允许提交。
                 */
                if (current != null && !current.managed) {
                    current.commit(environment);
                }
            }
        });
    }

    /**
     * 兼容已有容器的初始化调用，配置监听由 SCA 统一管理。
     */
    @Override
    public void afterPropertiesSet() throws Exception {
    }

    /**
     * 保留原有启动入口，避免再次向同一 Data ID 注册直接修改订阅值的监听器。
     *
     * @param args 应用启动参数
     */
    @Override
    public void run(String... args) throws Exception {
    }

    /**
     * 兼容原有销毁入口，当前实例不持有独立线程或 SDK 监听器。
     */
    @Override
    public void destroy() {
    }
}
