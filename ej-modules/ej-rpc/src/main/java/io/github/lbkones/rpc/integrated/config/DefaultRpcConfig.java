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
package io.github.lbkones.rpc.integrated.config;


import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.rpc.config.E4jRpcConfig;

import java.io.InputStream;
import java.util.Properties;

public class DefaultRpcConfig extends AbstractRpcConfig {
    /**
     * 独立运行时使用的类路径配置文件。
     */
    private static final String CONFIG_RESOURCE = "easy4j.properties";

    public static final Properties fileProperties = new Properties();

    public static DefaultRpcConfig INSTANCE = new DefaultRpcConfig();

    E4jRpcConfig e4jRpcConfig = new E4jRpcConfig();

    static {
        try {
            InputStream resourceAsStream = DefaultRpcConfig.class.getClassLoader().getResourceAsStream(CONFIG_RESOURCE);
            fileProperties.load(resourceAsStream);
        } catch (Exception ignored) {

        }
    }

    @Override
    public String defaultGet(String key) {
        if (null == key) return null;
        String value = ObjectUtil.defaultIfBlank(System.getenv(key), System.getProperty(key));
        if (StrUtil.isBlank(value)) {
            value = fileProperties.getProperty(key);
        }
        return value;
    }

    @Override
    public E4jRpcConfig getConfig() {
        return e4jRpcConfig;
    }

}
