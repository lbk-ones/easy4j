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

import org.springframework.context.annotation.Bean;

/**
 * 整合spring alibaba nacos config 和 spring cloud nacos config
 */
public class NacosCustomAutoConfiguration {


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
