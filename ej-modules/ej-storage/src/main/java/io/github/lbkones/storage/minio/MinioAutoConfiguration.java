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
package io.github.lbkones.storage.minio;

import io.github.lbkones.base.properties.Config;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.storage.minio.EasyMinio;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;

/**
 * 为显式引入对象存储模块的 Servlet 应用装配 MinIO。端点和凭据来自当前应用的配置，
 * 客户端按需创建，由 Spring 在关闭容器时释放。业务声明的客户端优先。
 */
@AutoConfiguration(after = Config.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = SysConstant.EASY4J_MINIO_URL)
public class MinioAutoConfiguration {

    /**
     * 解析端点简写并补齐未提供的凭据。只读取当前应用绑定的配置，不主动访问存储服务。
     *
     * @param properties 当前应用的 Easy4j 配置
     * @return 共享的对象存储工具，端点或凭据不完整时返回 null
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    public EasyMinio easyMinio(EjSysProperties properties) {
        /*
         * 内联字段优先，分项配置用于补齐空缺，客户端只接收去掉凭据的端点。
         */
        var connection = ConnectionString.parse(properties.getMinioUrl())
                .withDefaults(properties.getMinioAccessKey(), properties.getMinioSecretKey());
        if (StrUtil.isBlank(connection.url()) || StrUtil.isBlank(connection.username())
                || StrUtil.isBlank(connection.password())) {
            return null;
        }
        return new EasyMinio(connection.url(), connection.username(), connection.password());
    }
}
