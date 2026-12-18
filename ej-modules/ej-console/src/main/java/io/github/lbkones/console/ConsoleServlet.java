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
import io.github.lbkones.common.utils.servletmvc.Easy4jServlet;
import io.github.lbkones.rpcmonitor.query.RpcMonitorController;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.ApplicationContext;
import org.springframework.util.ClassUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 提供同源静态资源和控制台查询接口。
 */
public class ConsoleServlet extends Easy4jServlet {
    private final ApplicationContext context;

    /**
     * 以独立方式创建控制台 Servlet，保留原有的默认入口。
     */
    public ConsoleServlet() {
        this(null);
    }

    /**
     * 创建与指定 Spring 应用绑定的控制台 Servlet，并登记控制器和首页。
     *
     * @param context 本次处理所属的上下文
     */
    ConsoleServlet(ApplicationContext context) {
        super("easy4j-console-ui");
        List<Class<?>> controllers = new ArrayList<>(List.of(LogController.class, SnapshotController.class, RuntimeController.class,
                OverviewController.class, ManagementController.class, RpcMonitorController.class,
                RedisMonitorController.class));
        /*
         * 调度控制器随 ej-schedule 提供，独立使用控制台时只有已安装的模块参与路由注册。
         */
        ClassLoader loader = getClass().getClassLoader();
        String scheduleController = "io.github.lbkones.schedule.ScheduleConsoleController";
        if (ClassUtils.isPresent("org.quartz.Scheduler", loader) && ClassUtils.isPresent(scheduleController, loader)) {
            controllers.add(ClassUtils.resolveClassName(scheduleController, loader));
        }
        String accessController = "io.github.lbkones.sauthadmin.SauthConsoleController";
        if (ClassUtils.isPresent(accessController, loader)) {
            controllers.add(ClassUtils.resolveClassName(accessController, loader));
        }
        /*
         * 文件管理接口复用控制台认证，仅在安装存储模块时参与分发。匿名固定地址仍由独立只读入口提供。
         */
        String storageController = "io.github.lbkones.storage.StorageConsoleController";
        if (ClassUtils.isPresent(storageController, loader)) {
            controllers.add(ClassUtils.resolveClassName(storageController, loader));
        }
        setObtainClasses(controllers.toArray(Class<?>[]::new));
        this.context = context;
        setRedirectHome("index.html");
    }

    /**
     * 在所属应用上下文作用域内处理请求，保证控制器查询使用该应用的配置和 Bean。
     *
     * @param request 当前请求
     * @param response 当前响应
     */
    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        /*
         * 控制台由 Servlet 直接分发请求，进入控制器前需要显式绑定所属应用。
         */
        try (var scope = Easy4j.useApplicationContext(context)) {
            super.service(request, response);
        }
    }

    /**
     * 保留通用静态资源响应头，并要求入口文档重新验证缓存。
     * 首页引用带哈希的资源，内网工具集通过固定路径发布，升级后都应读取当前文档。
     *
     * @param response 需要设置响应头的静态资源响应
     * @param resourcePath 去掉前导斜杠后的类路径资源相对地址
     */
    @Override
    protected void setResponseHeaders(HttpServletResponse response, String resourcePath) {
        super.setResponseHeaders(response, resourcePath);
        if ("index.html".equals(resourcePath) || "tools/intranet-toolkit.html".equals(resourcePath)
                || "tools/rpc-monitor.html".equals(resourcePath) || "tools/sauth/index.html".equals(resourcePath)) {
            response.setHeader("Cache-Control", "no-cache");
            response.setDateHeader("Expires", 0);
        }
    }
}
