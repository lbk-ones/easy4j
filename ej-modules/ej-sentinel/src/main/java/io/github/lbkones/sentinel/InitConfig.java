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
package io.github.lbkones.sentinel;

import io.github.lbkones.pure.text.StrUtil;
import com.alibaba.csp.sentinel.config.SentinelConfig;
import com.alibaba.csp.sentinel.init.InitExecutor;
import com.alibaba.csp.sentinel.transport.config.TransportConfig;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import lombok.Getter;

public class InitConfig {
    @Getter
    private static  Boolean init = false;

    public static void init(){
        synchronized (InitConfig.class){
            if(init) return;
            init = true;
            // 初始化 Sentinel 核心

            // 配置 Dashboard 地址（如果配置了）
            Boolean enabled = Easy4j.getProperty(SysConstant.EASY4J_SENTINEL_DASHBOARD_ENABLE, Boolean.class, false);
            String url = Easy4j.getProperty(SysConstant.EASY4J_SENTINEL_DASHBOARD_CONSOLE_URL, String.class,"");
            Integer runtimePort = Easy4j.getProperty(SysConstant.EASY4J_SENTINEL_DASHBOARD_RUNTIME_PORT, Integer.class, 8179);
            if(enabled && runtimePort>0 && StrUtil.isNotBlank(url)){
                TransportConfig.setRuntimePort(runtimePort);
                SentinelConfig.setConfig(TransportConfig.SERVER_PORT,String.valueOf(runtimePort));
                SentinelConfig.setConfig(TransportConfig.CONSOLE_SERVER,url);
                SentinelConfig.setConfig(SentinelConfig.PROJECT_NAME_PROP_KEY,Easy4j.getProperty(SysConstant.SPRING_SERVER_NAME));
                SentinelConfig.setConfig(SentinelConfig.APP_NAME_PROP_KEY,Easy4j.getProperty(SysConstant.SPRING_SERVER_NAME));

                InitExecutor.doInit();
            }
        }

    }
}
