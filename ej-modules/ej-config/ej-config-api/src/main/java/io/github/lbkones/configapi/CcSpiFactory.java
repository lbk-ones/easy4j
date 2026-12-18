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
package io.github.lbkones.configapi;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.List;
import java.util.ServiceLoader;

public class CcSpiFactory {

    public static final List<CcSpi> ccSpiList = ServiceLoader.load(CcSpi.class).stream()
            .map(ServiceLoader.Provider::get).toList();

    private static volatile CcSpi ccSpi = null;

    /**
     * 通过服务加载机制创建本次启动所用的 SPI 客户端。
     *
     * @return 当前服务加载器找到的实现或默认实现
     */
    static CcSpi newClient() {
        return ServiceLoader.load(CcSpi.class).findFirst().orElseGet(DefaultCcSpi::new);
    }

    /**
     * 优先从当前环境取得已启动的客户端，缺少客户端时使用传统默认实例。
     *
     * @return 环境关联的配置中心客户端
     */
    public static CcSpi get() {
        if (Easy4j.currentEnvironment() instanceof ConfigurableEnvironment environment
                && environment.getPropertySources().get(Easy4jConfigEnvironment.RESOURCE_NAME)
                    instanceof EnvironmentResource<?> resource
                && resource.getSource() instanceof CcSpi client) {
            return client;
        }
        if (ccSpi == null) {
            synchronized (CcSpiFactory.class) {
                if (ccSpi == null) {
                    ccSpi = ListTs.get(ccSpiList, 0);
                    if (null == ccSpi) {
                        ccSpi = new DefaultCcSpi();
                    }
                    String name = ccSpi.getName();
                    System.out.println(LogUtil.compact("current config center is " + name));
                }
            }
        }
        return ccSpi;
    }
}
