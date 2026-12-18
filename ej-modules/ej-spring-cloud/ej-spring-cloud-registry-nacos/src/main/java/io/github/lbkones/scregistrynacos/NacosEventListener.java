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
package io.github.lbkones.scregistrynacos;

import com.alibaba.cloud.nacos.NacosServiceManager;
import com.alibaba.nacos.api.naming.pojo.Instance;
import io.github.lbkones.context.event.NacosServicesRegisterEvent;
import io.github.lbkones.pure.system.SysConstant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 为所属应用同步注册额外服务名，在容器销毁时注销成功登记的实例。
 * 由应用管理的 Nacos 客户端仍交给原管理器关闭，注册和销毁共用同一把锁。
 *
 * @since 2.1.4
 */
@Slf4j
public class NacosEventListener implements DisposableBean {
    private final Map<String, Set<Instance>> registrations = new LinkedHashMap<>();
    private boolean closed;

    @Autowired(required = false)
    NacosServiceManager nacosServiceManager;

    @Autowired
    private Environment environment;

    /**
     * 在开启注册和发现时，使用当前应用配置的实例地址向 Nacos 注册额外服务。
     * 失败时记录异常并保持原有的非阻塞启动约定。
     *
     * @param event 服务名、分组和端口信息，注册时写回实际使用的地址
     */
    @EventListener
    public synchronized void listen1(NacosServicesRegisterEvent event) {
        if (closed || nacosServiceManager == null
                || !environment.getProperty(SysConstant.SPRING_REGISTER_TO_NACOS, Boolean.class, true)
                || !environment.getProperty(SysConstant.SPRING_REGISTER_AND_DISCOVERY_NACOS, Boolean.class, true)) {
            return;
        }
        try {
            String ip = environment.getProperty("spring.cloud.nacos.discovery.ip",
                    environment.getProperty("spring.cloud.client.ip-address"));
            event.setIpAddr(ip);
            Instance instance = new Instance();
            instance.setServiceName(event.getServerName());
            instance.setIp(ip);
            instance.setPort(event.getPort());
            instance.setWeight(1.0);
            instance.setHealthy(true);
            instance.setEnabled(true);
            instance.setEphemeral(true);

            /*
             * 只有服务端确认注册成功后才登记本地清理信息，避免保留事件对象及其发布者。
             */
            nacosServiceManager.getNamingService().registerInstance(event.getServerName(), event.getGroup(), instance);
            registrations.computeIfAbsent(event.getGroup(), ignored -> new LinkedHashSet<>()).add(instance);
        } catch (Exception failure) {
            log.error("注册额外 Nacos 服务失败，服务 {}，分组 {}", event.getServerName(), event.getGroup(), failure);
        }
    }

    /**
     * 即使 JVM 尚未退出也应注销本应用的额外实例，单个注销失败不能阻止其余服务清理。
     */
    @Override
    public synchronized void destroy() {
        closed = true;
        registrations.forEach((group, instances) -> {
            for (Instance instance : instances) {
                try {
                    nacosServiceManager.getNamingService().deregisterInstance(instance.getServiceName(),
                            group, instance.getIp(), instance.getPort());
                } catch (Exception failure) {
                    log.error("注销额外 Nacos 服务失败，服务 {}，分组 {}", instance.getServiceName(), group, failure);
                }
            }
        });
        registrations.clear();
    }
}
