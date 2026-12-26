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
package io.github.lbkones.log.logback;

import ch.qos.logback.classic.PatternLayout;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.LogbackProperties;
import io.github.lbkones.base.properties.LogbackProperties.Format;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.system.SystemUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.logging.LogFile;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;

import java.util.Locale;
import java.util.Properties;

/**
 * 在 Spring Boot 初始化日志系统前提供控制台、文件和滚动策略的默认值。
 * 按当前环境生成属性，应用的原生配置优先。仅在启动时登记转换器，输出流和文件由 Logback 创建并关闭。
 */
public class LogbackEnvironment extends AbstractEasy4jEnvironment {

    public static final String LOG_BACK_NAME = "easy4j-module-logback";

    static final String SEATA_XID = "X-TX-XID";
    static final String SEATA_BRANCH_ID = "X-TX-BRANCH-ID";

    /**
     * 返回用于注册日志默认值的属性源名称。
     *
     * @return 模块属性源名称
     */
    @Override
    public String getName() {
        return LOG_BACK_NAME;
    }

    /**
     * 在应用配置加载后生成低优先级默认值。控制台和文件独立选择编码器，
     * 没有开启结构化输出时继续使用原有文本模板。
     *
     * @return 当前应用的日志默认属性
     * @throws BindException 日志配置中的格式或开关无法绑定时抛出
     */
    @Override
    public Properties getProperties() {
        LogbackProperties settings = settings(configEnvironment);
        Properties properties = new Properties();
        properties.setProperty("logging.level.root", "INFO");
        properties.setProperty("logging.charset.file", SP.UTF_8);

        /*
         * 文本模板保留简单链路和 Jaeger 两条路径。结构化编码器由 Boot 按输出端选择，
         * 不把 JSON 嵌入 pattern，避免异常转换器在事件之后追加多行堆栈。
         */
        boolean simpleTrace = getEnvProperty(Easy4j.getEjSysPropertyName(EjSysProperties::isSimpleLinkTracking),
                boolean.class);
        String trace = simpleTrace ? "%X{" + SysConstant.TRACE_ID_NAME + ":-[]}"
                : SP.PERCENT + SysConstant.TRACE_ID_NAME;
        if (includeSeata(configEnvironment)) {
            trace += " [%X{" + SEATA_XID + ":-}-%X{" + SEATA_BRANCH_ID + ":-}]";
        }
        String service = serviceName(configEnvironment);
        properties.setProperty("logging.pattern.console", "%d{yyyy-MM-dd HH:mm:ss.SSS} %clr(%-5level) "
                + "%clr(${PID:- }){magenta} [" + service + "] [%thread] %clr(%-37.37logger{36}){cyan} "
                + trace + "- %msg%n");
        properties.setProperty("logging.pattern.file", "%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level ${PID:- } ["
                + service + "] [%thread] %-37.37logger{36} " + trace + "- %msg%n");

        configureFormat(properties, "logging.structured.format.console", settings.getConsoleFormat(), service);
        configureFormat(properties, "logging.structured.format.file", settings.getFileFormat(), service);
        if (settings.getConsoleFormat() != Format.TEXT) {
            properties.setProperty("logging.charset.console", SP.UTF_8);
            /*
             * 默认横幅直接写标准输出，采集时会被拆成多条无效事件。应用仍可显式启用横幅。
             */
            properties.setProperty("spring.main.banner-mode", SP.OFF);
        }
        if (settings.isFileEnabled()) {
            configureFile(properties);
        }
        return properties;
    }

    /**
     * 只绑定当前日志子树，避免日志初始化依赖其他尚未装配的业务配置。
     *
     * @param environment 日志初始化所属的应用环境
     * @return 当前启动的独立配置，缺省时使用配置类默认值
     * @throws BindException 日志配置值无法绑定时抛出
     */
    static LogbackProperties settings(Environment environment) {
        return Binder.get(environment).bindOrCreate(Easy4j.getEjSysPropertyName(EjSysProperties::getLogback),
                LogbackProperties.class);
    }

    /**
     * 解析服务名称，允许在仅配置 Easy4j 简写或尚未设置应用名时初始化日志。
     *
     * @param environment 当前应用环境
     * @return 非空的服务名称，缺省为 easy4j-service
     */
    static String serviceName(Environment environment) {
        return StrUtil.firstNonBlank(environment.getProperty(SysConstant.SPRING_SERVER_NAME),
                environment.getProperty(SysConstant.EASY4J_SERVER_NAME), "easy4j-service");
    }

    /**
     * 沿用事务日志的双开关及 Seata 原生启用别名，文本与 Easy4j JSON 使用相同规则。
     *
     * @param environment 当前应用环境
     * @return 启用 Seata 且允许输出事务标识时返回 true
     */
    static boolean includeSeata(Environment environment) {
        String logKey = Easy4j.getEjSysPropertyName(EjSysProperties::isSeataTxLog);
        return Easy4j.getEnvProperty(SysConstant.EASY4J_SEATA_ENABLE, boolean.class, environment)
                && Easy4j.getEnvProperty(logKey, boolean.class, environment);
    }

    /**
     * 映射 Spring Boot 编码器的格式名，并为缺少应用名的 ECS 和 GELF 事件补充来源。
     *
     * @param properties 待注册的默认属性
     * @param key 当前输出端的结构化格式键
     * @param format 当前输出端的格式，文本模式不指定结构化编码器
     * @param service 当前应用的服务名
     */
    private void configureFormat(Properties properties, String key, Format format, String service) {
        if (format == Format.TEXT) {
            return;
        }
        properties.setProperty(key, format == Format.JSON
                ? Easy4jJsonFormatter.class.getName() : format.name().toLowerCase(Locale.ROOT));
        if (format == Format.GELF) {
            properties.setProperty("logging.structured.gelf.host", service);
        } else if (format == Format.ECS) {
            properties.setProperty("logging.structured.ecs.service.name", service);
        }
    }

    /**
     * 在允许默认落盘时提供文件参数。显式指定文件或目录时，让 Boot 按实际文件名推导归档位置。
     *
     * @param properties 本轮启动待注册的默认属性
     */
    private void configureFile(Properties properties) {
        properties.setProperty("logging.logback.rollingpolicy.max-file-size", "200MB");
        /*
         * 同一环境重新处理时排除上次的默认值和聚合视图，避免把模块自己的文件名误判为显式配置。
         */
        boolean configured = configEnvironment.getPropertySources().stream()
                .filter(source -> !LOG_BACK_NAME.equals(source.getName()))
                .filter(source -> !ConfigurationPropertySources.isAttachedConfigurationPropertySource(source))
                .anyMatch(source -> source.containsProperty(LogFile.FILE_NAME_PROPERTY)
                        || source.containsProperty(LogFile.FILE_PATH_PROPERTY));
        if (configured) {
            return;
        }
        /*
         * 自动生成的文件继续按主机名、日期和序号滚动。各平台均读取当前应用的日志目录，
         * 不改变其他模块共用的 getLogPath 对 Windows 的处理。
         */
        String directory = StrUtil.firstNonBlank(getEnvProperty(SysConstant.EASY4J_LOG_PATH),
                Easy4j.getDefaultEjSysProperties().getLogPath());
        String base = StrUtil.addSuffixIfNot(directory, SP.SLASH) + SystemUtil.getHostName();
        properties.setProperty(LogFile.FILE_NAME_PROPERTY, base + ".log");
        properties.setProperty("logging.logback.rollingpolicy.file-name-pattern", base + ".%d{yyyy-MM-dd}.%i.log");
    }

    /**
     * 启动时为没有链路插件的文本日志补充占位转换器。刷新副本仍生成日志默认值，不修改全局转换表。
     *
     * @param environment 应用启动环境或 Spring Cloud 刷新副本
     * @param application 正在准备日志系统的应用
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        /*
         * 默认转换表由同一类加载器中的应用共享。仅在日志系统启动前补位，
         * 避免配置刷新时重新安装应用主动移除的转换器。
         */
        if (EnvironmentRefreshPolicy.isRefresh(environment)) {
            return;
        }
        synchronized (PatternLayout.DEFAULT_CONVERTER_SUPPLIER_MAP) {
            PatternLayout.DEFAULT_CONVERTER_SUPPLIER_MAP.putIfAbsent(SysConstant.TRACE_ID_NAME, TranceIdConverter::new);
        }
    }
}
