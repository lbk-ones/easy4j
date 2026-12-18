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
package io.github.lbkones.rpcmonitorstarter;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.servletmvc.Easy4jServlet;
import io.github.lbkones.rpcmonitor.query.RpcMonitorController;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.ApplicationContext;

import java.io.IOException;

/**
 * 从监控模块加载页面与资源，使用同一认证入口分发监控查询。
 */
final class RpcMonitorServlet extends Easy4jServlet {
    private final ApplicationContext context;

    /**
     * 登记监控控制器和入口文档，Servlet 生命周期由嵌入式容器管理。
     *
     * @param context 提供监控查询 Bean 的应用上下文
     */
    RpcMonitorServlet(ApplicationContext context) {
        super("easy4j-console-ui");
        this.context = context;
        setObtainClasses(new Class<?>[]{RpcMonitorController.class});
        setRedirectHome("tools/rpc-monitor.html");
    }

    /**
     * 在所属应用的上下文作用域内分发请求，结束后恢复调用线程原有作用域。
     *
     * @param request 当前请求
     * @param response 当前响应
     * @throws ServletException Servlet 分发失败
     * @throws IOException 响应写入失败
     */
    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        try (var scope = Easy4j.useApplicationContext(context)) {
            super.service(request, response);
        }
    }

    /**
     * 让浏览器每次重新验证引用哈希资源的入口文档。
     *
     * @param response 当前静态资源响应
     * @param resourcePath 相对于资源根目录的路径
     */
    @Override
    protected void setResponseHeaders(HttpServletResponse response, String resourcePath) {
        super.setResponseHeaders(response, resourcePath);
        if ("tools/rpc-monitor.html".equals(resourcePath)) {
            response.setHeader("Cache-Control", "no-cache");
            response.setDateHeader("Expires", 0);
        }
    }
}
