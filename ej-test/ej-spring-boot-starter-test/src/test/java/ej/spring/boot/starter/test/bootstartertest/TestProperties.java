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
package ej.spring.boot.starter.test.bootstartertest;

import ej.spring.boot.starter.test.bootstartertest.StartTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 使用应用实际的启动类和测试配置，复用日志用例的 Spring 上下文与 H2 连接池。
 *
 * @author bokun.li
 * @date 2025-05
 */
@SpringBootTest(classes = StartTest.class)
public class TestProperties {

    @Autowired
    Environment environment;

    /**
     * 验证测试配置优先于应用默认值，日志清理不会误用外部连接或向监控服务注册。
     */
    @Test
    void testProfile() {
        assertThat(environment.getProperty("spring.datasource.url")).startsWith("jdbc:h2:mem:starter_test");
        assertThat(environment.getProperty("spring.boot.admin.client.enabled", Boolean.class)).isFalse();
    }
}
