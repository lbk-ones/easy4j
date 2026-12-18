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
package easy4j.sca.test.scaacount;

import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.nacos.api.config.ConfigService;
import io.github.lbkones.base.starter.Easy4JStarter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

import java.util.List;

/**
 * 供手工联调时检查外部 Nacos 中的账户实例，依赖运行环境提供真实注册中心。
 * 该入口不参与默认的隔离测试，测试结束时由 Spring 关闭客户端。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Easy4JStarter(
        serverPort = 10010,
        serverName = "test-account",
        serviceDesc = "测试",
        author = "bokun.li",
        enableH2 = true,
        h2Url = "jdbc:h2:mem:testaccount"
)
@EnableDiscoveryClient
@SpringBootTest
public class StartApp {

    @Autowired
    DiscoveryClient discoveryClient;

    @Autowired
    NacosConfigManager nacosConfigManager;

    @Test
    void testDiscoveryClient() {
        ConfigService configService = nacosConfigManager.getConfigService();

        List<ServiceInstance> instances = discoveryClient.getInstances("template-account");
        for (ServiceInstance instance : instances) {
            String host = instance.getHost() + ":" + instance.getPort();
            System.out.println(host);
        }
    }
}
