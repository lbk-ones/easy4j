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
package io.github.lbkones.xxljob;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.core.LogUtil;
import com.xxl.job.core.executor.impl.XxlJobSpringExecutor;
import io.github.lbkones.base.resolve.StandAbstractEasy4jResolve;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.module.ModuleBoolean;
import io.github.lbkones.common.module.ModuleNotBlank;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * xxl-job 配置
 *
 * @author bokun.li
 * @date 2025/7/1
 */
@ModuleBoolean(SysConstant.EASY4J_XXLJOB_ENABLE)
@ModuleNotBlank(value = {SysConstant.EASY4J_XXLJOB_ADMIN_URL, SysConstant.EASY4J_SERVER_NAME})
@Configuration(proxyBeanMethods = false)
public class Config extends StandAbstractEasy4jResolve {
    private final Logger logger = LoggerFactory.getLogger(Config.class);


    /**
     * 展开调度中心地址和令牌。集群地址共享末尾的令牌，省略时沿用原令牌配置。
     * 执行器的启动和关闭由 Spring 管理。
     *
     * @return 已配置的执行器
     */
    @Bean
    public XxlJobSpringExecutor xxlJobExecutor() {
        logger.info(LogUtil.compact(">>>>>>>>>>> xxl-job config init."));
        String logPath = getLogPath() + SP.SLASH + "job";
        ConnectionString admin = ConnectionString.parse(Easy4j.getProperty(SysConstant.EASY4J_XXLJOB_ADMIN_URL))
                .withDefaults(null, Easy4j.getProperty(SysConstant.EASY4J_XXLJOB_ACCESS_TOKEN));
        XxlJobSpringExecutor xxlJobSpringExecutor = new XxlJobSpringExecutor();
        xxlJobSpringExecutor.setAdminAddresses(admin.url());
        xxlJobSpringExecutor.setAppname(Easy4j.getProperty(SysConstant.EASY4J_SERVER_NAME));
        xxlJobSpringExecutor.setAccessToken(admin.password());
        xxlJobSpringExecutor.setTimeout(3);
        xxlJobSpringExecutor.setLogPath(logPath);
        xxlJobSpringExecutor.setLogRetentionDays(7);

        return xxlJobSpringExecutor;
    }


}
