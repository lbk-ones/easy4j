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
import java.io.*;

/**
 * 代码生成servlet
 *
 * @author bokun
 * @since 2.0.1
 */
public class E4jCgServlet extends Easy4jServlet {


    public E4jCgServlet() {
        super("bundle");
        // handler
        super.setObtainClasses(new Class[]{E4jCgController.class});
        super.setRedirectHome("index.html");
    }

    @Override
    public boolean intercept(HttpServletRequest request, HttpServletResponse response) {
        CodeGenProperties codeGen = Easy4j.getEjSysProperties().getCodeGen();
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