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
package io.github.lbkones.base.starter;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.properties.CodeGenProperties;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.common.utils.SysLog;
import io.github.lbkones.pure.text.SP;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationListener;

/**
 * 启动结束
 *
 * @author bokun.li
 * @date 2023/10/30
 */
public class ApplicationRuner implements InitializingBean, CommandLineRunner, DisposableBean,
        ApplicationListener<WebServerInitializedEvent> {


    private final Logger logger = LoggerFactory.getLogger(EasyStarterImport.class);


    /**
     * 输出启动后的组件访问提示，避免把连接信息和认证凭据写入日志。
     *
     * @param args 启动时传入的命令行参数
     */
    @Override
    public void run(String... args) throws Exception {
        SysLog.settingLog();

        /*
         * H2 控制台由自身的配置启用，切换连接池后无需为显示地址加载 Druid。
         */
        if (SP.TRUE.equals(Easy4j.getProperty(SysConstant.SPRING_H2_CONSOLE_ENABLED))) {
            String port = Easy4j.getProperty(SysConstant.SERVER_PORT_STR);
            String h2Path = Easy4j.getProperty(SysConstant.SPRING_H2_CONSOLE_PATH);
            logger.info(LogUtil.compact("h2 数据库管理地址 http://127.0.0.1:" + port + h2Path));
        }
        if (SP.TRUE.equals(Easy4j.getProperty(SysConstant.KNIFE4J_ENABLE))) {
            if (SP.TRUE.equals(Easy4j.getProperty(SysConstant.KNIFE4J_BASIC_ENABLE))) {
                logger.info(LogUtil.compact("接口文档已启用身份验证"));
            }
        }

        logger.info(LogUtil.compact("如果需要mybatis关系型数据库代码生成，请在启动类添加注解@EnableCodeGen"));
        EjSysProperties ejSysProperties = Easy4j.getEjSysProperties();
        CodeGenProperties codeGen = ejSysProperties.getCodeGen();
        if (codeGen.isEnableBasicAuth()) {
            String username = codeGen.getUsername();
            String password = codeGen.getPassword();
            if(StrUtil.isAllNotBlank(username,password)){
                logger.info(LogUtil.compact("代码生成页面已启用身份验证"));
            }
        }

        // println i18n
//        try {
//            logger.info(LogUtil.compact("println i18n:"));
//            InputStream resourceAsStream = ApplicationRuner.class.getResourceAsStream("/i18n/sys_zh_CN.properties");
//            String s1 = IoUtil.readUtf8(resourceAsStream);
//            String[] split = s1.split("\r\n");
//            for (String string : split) {
//                logger.info(LogUtil.compact(string));
//            }
//
//        } catch (Exception e) {
//
//        }


    }

    /**
     * 处理业务 Web 容器的初始化事件，根据实际协议、端口和上下文路径输出组件访问地址。
     *
     * @param event Web 容器初始化事件
     */
    @Override
    public void onApplicationEvent(WebServerInitializedEvent event) {
        var context = event.getApplicationContext();
        /*
         * 管理端口可能使用独立的子容器，只输出业务服务的地址。
         */
        if (context.getServerNamespace() != null) {
            return;
        }
        var environment = context.getEnvironment();
        boolean ssl = environment.getProperty("server.ssl.enabled", Boolean.class, false);
        String contextPath = environment.getProperty("server.servlet.context-path", "");
        String baseUrl = (ssl ? "https" : "http") + "://127.0.0.1:"
                + event.getWebServer().getPort() + contextPath;

        /*
         * 切换为 HikariCP 后仍有 Druid 依赖，只在其 Starter 实际注册监控页面时提示地址。
         */
        if (context.containsBean("statViewServletRegistrationBean")) {
            logger.info(LogUtil.compact("DRUID 监控地址 " + baseUrl + "/druid/login.html"));
        }
        if (SP.TRUE.equals(Easy4j.getProperty(SysConstant.KNIFE4J_ENABLE))) {
            logger.info(LogUtil.compact("接口文档所在地址 " + baseUrl + "/doc.html"));
        }
        logger.info(LogUtil.compact("代码生成页面地址 " + baseUrl + "/e4j/cg/index.html"));
    }

    @Override
    public void afterPropertiesSet() throws Exception {

    }

    @Override
    public void destroy() throws Exception {
        logger.info(LogUtil.compact("系统正在关闭"));
    }
}
