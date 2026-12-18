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
package io.github.lbkones.log.operate;

import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 应用显式启用操作日志且允许自动建表时才注册切面，避免为禁用的注解创建代理和执行器。
 */
@Configuration
@ConditionalOnProperty(prefix = SysConstant.PARAM_PREFIX, name = "operate-log-enable", havingValue = "true")
public class OperateLogAutoConfiguration {

    /**
     * 为启用操作日志的应用创建方法切面。
     *
     * @return 收集并异步写入业务操作的切面
     */
    @Bean
    @ConditionalOnProperty(name = SysConstant.DISABLED_DB_AUTO_DDL, havingValue = "false", matchIfMissing = true)
    public OperationLogAspect operationLogAspect() {
        return new OperationLogAspect();
    }

}
