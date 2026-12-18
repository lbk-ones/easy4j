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


import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.properties.CodeGenProperties;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.collection.ListTs;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class Config {


    @Bean(name = "e4jCgServletServletRegistrationBean")
    public ServletRegistrationBean<E4jCgServlet> e4jCgServletServletRegistrationBean(){
        EjSysProperties ejSysProperties = Easy4j.getEjSysProperties();
        CodeGenProperties codeGen = ejSysProperties.getCodeGen();
        ServletRegistrationBean<E4jCgServlet> servletRegistrationBean = new ServletRegistrationBean<>();
        servletRegistrationBean.setUrlMappings(ListTs.asList("/e4j/cg/*"));
        servletRegistrationBean.setServlet(new E4jCgServlet());
        servletRegistrationBean.addInitParameter("enableCrossOrigin",codeGen.isEnableCrossOrigin()+"");
        servletRegistrationBean.addInitParameter("enableBasicAuth",codeGen.isEnableBasicAuth()+"");
        String username = codeGen.getUsername();
        if(StrUtil.isNotBlank(username)){
            servletRegistrationBean.addInitParameter("username",username);
        }
        String password = codeGen.getPassword();
        if(StrUtil.isNotBlank(password)){
            servletRegistrationBean.addInitParameter("password", password);
        }
        return servletRegistrationBean;
    }
}
