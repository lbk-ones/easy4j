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
package io.github.lbkones.mybatisplus.codegen.servlet;


import io.github.lbkones.base.properties.CodeGenProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.servletmvc.Easy4jServlet;
import io.github.lbkones.pure.io.MimeType;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.PrintWriter;

/**
 * 提供代码生成页面和接口。容器复用同一 Servlet，各请求独立判断当前应用是否启用代码生成。
 *
 * @author bokun
 * @since 2.0.1
 */
public class E4jCgServlet extends Easy4jServlet {

    /**
     * 注册代码生成控制器，默认首页由资源目录中的 index.html 提供。
     */
    public E4jCgServlet() {
        super("bundle");
        super.setObtainClasses(new Class[]{E4jCgController.class});
        super.setRedirectHome("index.html");
    }

    /**
     * 分发页面或接口前检查代码生成开关，关闭时直接向调用方写入禁用提示。
     *
     * @param request 当前请求
     * @param response 容器提供的响应，写入后由容器关闭
     * @return 关闭时返回 false，启用时沿用父类的拦截结果
     * @throws RuntimeException 获取响应写入器失败时抛出
     */
    @Override
    public boolean intercept(HttpServletRequest request, HttpServletResponse response) {
        /*
         * 运行期间允许关闭和重新启用页面。每次从当前环境读取代码生成配置，避免绑定其他模块的属性。
         */
        CodeGenProperties codeGen = Easy4j.getCodeGenProperties();
        if (codeGen != null && !codeGen.isEnable()) {
            try {
                PrintWriter writer = response.getWriter();
                response.setContentType(MimeType.TEXT_PLAIN.getFullMimeTypeWithUtf8());
                writer.write("This resource has been disabled！");
                writer.flush();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            return false;
        } else {
            return super.intercept(request, response);
        }
    }
}
