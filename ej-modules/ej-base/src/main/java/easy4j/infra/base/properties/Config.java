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
package easy4j.infra.base.properties;


import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import easy4j.infra.common.utils.minio.EasyMinio;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.admin.SpringApplicationAdminJmxAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;


/**
 * Config
 *
 * @author bokun.li
 * @date 2025-05
 */
@EnableConfigurationProperties({EjSysProperties.class})
@Slf4j
@AutoConfigureBefore({SpringApplicationAdminJmxAutoConfiguration.class})
public class Config implements InitializingBean {


    @Override
    public void afterPropertiesSet() throws Exception {

    }

    /**
     * 根据所属应用环境读取 MinIO 配置，并在地址和凭据齐备时创建客户端。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @return MinIO 客户端；配置不完整时返回 {@code null}
     */
    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public EasyMinio easyMinio(Environment environment) {
        String value = Easy4j.getEnvProperty(SysConstant.EASY4J_MINIO_URL, String.class, environment);
        ConnectionString connection = ConnectionString.parse(value).withDefaults(
                Easy4j.getEnvProperty(SysConstant.EASY4J_MINIO_ACCESS_KEY, String.class, environment),
                Easy4j.getEnvProperty(SysConstant.EASY4J_MINIO_SECRET_KEY, String.class, environment));
        if (StrUtil.isNotBlank(connection.url()) && StrUtil.isNotBlank(connection.username())
                && StrUtil.isNotBlank(connection.password())) {
            return new EasyMinio(connection.url(), connection.username(), connection.password());
        }
        return null;
    }
}
