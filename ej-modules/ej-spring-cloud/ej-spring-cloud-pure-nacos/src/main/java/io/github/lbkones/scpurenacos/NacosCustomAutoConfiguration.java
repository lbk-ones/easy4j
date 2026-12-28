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
package io.github.lbkones.scpurenacos;

import com.alibaba.nacos.api.exception.NacosException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;

/**
 * 为启用独立 Nacos 配置的应用注册刷新组件，并在主容器关闭时释放启动期建立的连接。
 */
public class NacosCustomAutoConfiguration {

    /**
     * 容器关闭时通知加载器停止该环境的 Nacos 监听和重连。
     *
     * @param event 正在关闭的应用上下文事件
     * @throws NacosException SDK 无法关闭连接或停止监听
     */
    @EventListener
    public void closeNacosClient(ContextClosedEvent event) throws NacosException {
        NacosConfigLoader.close(event.getApplicationContext().getEnvironment());
    }


    @Bean
    public CloudPropertiesRefresh propertiesRefresh(){
        return new CloudPropertiesRefresh();
    }

    @Bean
    public CloudPropertiesRefreshHolder propertiesRefreshHolder(CloudPropertiesRefresh propertiesRefresh){
        CloudPropertiesRefreshHolder holder = new CloudPropertiesRefreshHolder();
        holder.setPropertiesRefresh(propertiesRefresh);
        return holder;
    }

}
