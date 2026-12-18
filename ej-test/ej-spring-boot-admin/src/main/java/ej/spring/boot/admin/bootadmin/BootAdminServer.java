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
package ej.spring.boot.admin.bootadmin;


import de.codecentric.boot.admin.server.config.EnableAdminServer;
import io.github.lbkones.base.starter.Easy4JStarterNd;
import org.springframework.boot.SpringApplication;

/**
 * Spring Boot Admin 4 独立监控服务，通过无数据源的 Easy4j 入口启动。
 *
 * @author bokun.li
 * @date 2025-06-05 21:53:25
 */
@Easy4JStarterNd
@EnableAdminServer
public class BootAdminServer {
    /**
     * 启动监控 Web 服务，进程退出时由 Spring 关闭上下文。
     *
     * @param args Spring Boot 命令行配置
     */
    public static void main(String[] args) {
        SpringApplication.run(BootAdminServer.class, args);
    }
}
