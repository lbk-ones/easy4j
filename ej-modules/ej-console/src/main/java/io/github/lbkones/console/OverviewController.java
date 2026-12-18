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
package io.github.lbkones.console;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.servletmvc.MethodType;
import io.github.lbkones.common.utils.servletmvc.UMapping;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.util.ClassUtils;

import java.util.ArrayList;
import java.util.List;
import static io.github.lbkones.console.ConsoleResponses.*;

/**
 * 提供控制台展示文案和首页模块清单，实际连通性由模块页面单独检查。
 */
public class OverviewController {
    /**
     * 读取当前 Servlet 所属应用的控制台文案，并禁止缓存，确保重新打开页面时读取当前配置。
     *
     * @param response 当前响应，用于设置缓存策略
     * @return 仅包含页面展示所需的纯文本文案
     */
    @UMapping(url = "/api/appearance", method = MethodType.GET)
    public Appearance appearance(HttpServletResponse response) {
        var appearance = Easy4j.getEjSysProperties().getConsole().getAppearance();
        response.setHeader("Cache-Control", "no-store");
        return new Appearance(
                appearance.getBrandName(),
                appearance.getBrandSubtitle(),
                appearance.getHomeEyebrow(),
                appearance.getHomeTitle(),
                appearance.getHomeDescription(),
                appearance.getFooterText()
        );
    }

    /**
     * 检测当前应用的模块及外部工具入口。文件管理依赖托管文件服务，单独配置对象客户端时保持禁用。
     *
     * @param request 当前请求，用于获取 Servlet 映射和应用上下文路径
     * @return 供首页展示的模块和工具清单
     */
    @UMapping(url = "/api/modules", method = MethodType.GET)
    public Overview modules(HttpServletRequest request) {
        List<ConsoleResponses.Module> modules = List.of(
                module("logs", "日志中心", "io.github.lbkones.log.RequestLog"),
                module("idempotency", "幂等", "io.github.lbkones.idempotent.WebIdempotent"),
                module("locks", "数据库锁", "io.github.lbkones.lock.db.DbLockImpl"),
                module("schedule", "任务调度", "io.github.lbkones.schedule.Easy4jScheduler"),
                module("rpc", "RPC 注册中心", RuntimeController.RPC_FACTORY),
                module("redis", "Redis", "io.github.lbkones.redis.Config"),
                availability("storage", "文件存储管理", ManagementController.hasBean("io.github.lbkones.storage.ManagedFileStorage"),
                        "请启用 ej-storage 和主库文件元数据"),
                availability("datasources", "数据源管理", ManagementController.hasBean("io.github.lbkones.datasource.dynamic.DynamicDataSource"), "多数据源未启用"),
                availability("metrics", "指标管理", ManagementController.installed("io.github.lbkones.sactuator.MetricsProvider") && ManagementController.hasBean("io.micrometer.core.instrument.MeterRegistry"), "指标模块未启用"),
                availability("security", "权限管理", ManagementController.hasBean("io.github.lbkones.sauth.core.SecurityService"), "认证模块未启用"),
                availability("flyway", "Flyway 脚本管理", Boolean.parseBoolean(Easy4j.getProperty("easy4j.flyway-enable")) && ManagementController.hasBean("org.flywaydb.core.Flyway"), "Flyway 未启用")
        );
        /*
         * 工具可以独立引入。根据实际注册的 Servlet 和应用上下文构造入口。
         */
        String contextPath = request.getContextPath();
        var registrations = request.getServletContext().getServletRegistrations();
        boolean initializr = registrations.values().stream()
                .anyMatch(registration -> registration.getMappings().contains("/e4j/initializr/*"));
        boolean codegen = registrations.values().stream().anyMatch(registration -> registration.getMappings().contains("/e4j/cg/*"));
        String druidPath = registrations.values().stream()
                .filter(registration -> "com.alibaba.druid.support.jakarta.StatViewServlet".equals(registration.getClassName())
                        || "com.alibaba.druid.support.http.StatViewServlet".equals(registration.getClassName()))
                .flatMap(registration -> registration.getMappings().stream())
                .filter(mapping -> mapping.startsWith("/") && mapping.endsWith("/*"))
                .map(mapping -> mapping.substring(0, mapping.length() - 1) + "login.html")
                .findFirst().orElse(null);
        boolean knife4j = Boolean.parseBoolean(Easy4j.getProperty("knife4j.enable"));
        List<Tool> tools = new ArrayList<>();
        if (ManagementController.hasBean("io.github.lbkones.sauthadmin.AccessManagement")) {
            tools.add(tool("sauth", "身份与访问管理", "./tools/sauth/index.html", true));
        }
        tools.add(tool("initializr", "初始化项目", contextPath + "/e4j/initializr/index.html", initializr));
        tools.add(tool("codegen", "代码生成", contextPath + "/e4j/cg/index.html", codegen));
        tools.add(tool("druid", "Druid 监控", contextPath + (druidPath == null ? "/druid/login.html" : druidPath), druidPath != null));
        tools.add(tool("knife4j", "Knife4j", contextPath + "/doc.html", knife4j));
        return new Overview("当前应用依赖", modules, tools);
    }

    /**
     * 将依赖实际运行状态的模块转为展示项。
     *
     * @param id 模块标识
     * @param label 展示名称
     * @param enabled 模块是否已启用
     * @param reason 未启用时的提示
     * @return 带检测结果的模块展示项
     */
    private ConsoleResponses.Module availability(String id, String label, boolean enabled, String reason) {
        return new ConsoleResponses.Module(id, label, enabled, enabled ? "" : reason);
    }

    /**
     * 根据可选类型是否存在确定模块安装状态。
     *
     * @param id 模块标识
     * @param label 展示名称
     * @param className 用于检测可选模块的完整类名
     * @return 模块展示项
     */
    private ConsoleResponses.Module module(String id, String label, String className) {
        boolean installed = ClassUtils.isPresent(className, getClass().getClassLoader());
        return new ConsoleResponses.Module(id, label, installed, null);
    }

    /**
     * 构造一个工具入口。
     *
     * @param id 工具标识
     * @param label 展示名称
     * @param url 浏览器访问的同源地址
     * @param available 工具是否可以访问
     * @return 工具展示项
     */
    private Tool tool(String id, String label, String url, boolean available) {
        return new Tool(id, label, url, available);
    }
}
