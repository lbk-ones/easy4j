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
package io.github.lbkones.base.starter.env;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.bean.SFunction;
import io.github.lbkones.pure.bean.LambdaUtil;
import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.base.diagnostics.StartupFailure;
import io.github.lbkones.base.properties.ApiEncryptionProperties;
import io.github.lbkones.base.properties.CodeGenProperties;
import io.github.lbkones.base.properties.ConsoleProperties;
import io.github.lbkones.base.properties.EjLogProperties;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.EjSysProperties.DisabledProperties;
import io.github.lbkones.base.properties.OrmProperties;
import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.base.properties.SpringVs;
import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.base.starter.Easy4JStarterNd;
import io.github.lbkones.base.starter.Easy4JStarterTest;
import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.jdbc.SqlType;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.user.UserContext;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeansException;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.CommandLinePropertySource;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 管理各应用的环境和上下文绑定，读取属性时按当前作用域解析别名、默认值和必填项。
 * 运行期按需绑定模块配置，读取结果由本次调用使用，避免跨请求保留刷新前的值。
 *
 * @author bokun.li
 * @date 2023/10/30
 */
@Slf4j
public class Easy4j implements ApplicationContextAware {

    public static final String EJ_SYS_ANNOTATION_PROPERTIES = "ej-sys-annotation-properties";

    public static volatile ApplicationContext applicationContext;


    public static volatile Environment environment;

    public static volatile SpringApplication springApplication;

    public static DbType dbType;

    public static String[] inputArgs;

    public static String mainClassPath = "";
    public static Class<?> mainClass;
    private static final AtomicBoolean isReady = new AtomicBoolean(false);

    private static final ThreadLocal<Environment> CURRENT_ENVIRONMENT = new ThreadLocal<>();
    private static final ThreadLocal<ApplicationContext> CURRENT_CONTEXT = new ThreadLocal<>();
    private static volatile boolean environmentRequired;
    private static volatile boolean contextRequired;
    private static final Map<ConfigurableApplicationContext, SpringApplication> contexts = new LinkedHashMap<>();

    /**
     * 读取当前环境的命令行属性，独立运行时解析缓存的启动参数。
     *
     * @return 保留等号等原始文本的命令行参数映射
     */
    public static Map<String, String> getSpringInputArgsMap() {
        EnumerablePropertySource<?> source;
        if (currentEnvironment() instanceof ConfigurableEnvironment current
                && current.getPropertySources().get(CommandLinePropertySource.COMMAND_LINE_PROPERTY_SOURCE_NAME)
                    instanceof EnumerablePropertySource<?> commandLine) {
            source = commandLine;
        } else {
            String[] args = inputArgs;
            if (args == null) {
                return Collections.emptyMap();
            }
            source = new SimpleCommandLinePropertySource(args);
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (String name : source.getPropertyNames()) {
            result.put(name, Objects.toString(source.getProperty(name), null));
        }
        return result;
    }

    /**
     * 返回当前线程绑定或可以唯一选定的 Easy4j 环境。
     *
     * @return 当前环境；尚无环境时返回 {@code null}
     */
    public static Environment currentEnvironment() {
        Environment current = CURRENT_ENVIRONMENT.get();
        // 多个独立环境并存时，未绑定的线程必须显式指定配置归属。
        if (current == null && environmentRequired) {
            throw new IllegalStateException("Multiple Easy4j environments are running. Pass or bind the owning Environment.");
        }
        return current == null ? environment : current;
    }

    /**
     * 从线程绑定或具有同一环境的运行上下文中定位 Spring 上下文。
     *
     * @return 所属应用上下文；尚未关联上下文时返回 {@code null}
     */
    public static ApplicationContext currentApplicationContext() {
        ApplicationContext current = CURRENT_CONTEXT.get();
        Environment bound = CURRENT_ENVIRONMENT.get();
        if (current != null && (bound == null || bound == current.getEnvironment())) {
            return current;
        }
        if (bound != null) {
            synchronized (Easy4j.class) {
                List<ConfigurableApplicationContext> matches = contexts.keySet().stream()
                        .filter(context -> context.getEnvironment() == bound).toList();
                if (matches.size() == 1) {
                    return matches.get(0);
                }
                if (matches.isEmpty() && (applicationContext == null || applicationContext.getEnvironment() != bound)) {
                    return null;
                }
            }
        }
        if (contextRequired) {
            throw new IllegalStateException("Multiple Easy4j contexts are running. Bind the owning ApplicationContext.");
        }
        return applicationContext;
    }

    /**
     * 为当前线程绑定应用上下文及关联环境，便于任务和回调使用所属应用的配置。
     *
     * @param current 本段执行所属的 Spring 应用上下文
     * @return 关闭时恢复之前绑定的作用域
     */
    public static EnvironmentScope useApplicationContext(ApplicationContext current) {
        if (current == null) {
            return () -> {};
        }
        ApplicationContext previous = CURRENT_CONTEXT.get();
        CURRENT_CONTEXT.set(current);
        // 应用上下文和环境同时绑定，退出时按嵌套顺序恢复。
        EnvironmentScope environmentScope = useEnvironment(current.getEnvironment());
        return () -> {
            environmentScope.close();
            if (previous == null) {
                CURRENT_CONTEXT.remove();
            } else {
                CURRENT_CONTEXT.set(previous);
            }
        };
    }

    /**
     * 临时绑定当前线程的环境，支持在嵌套调用结束时恢复外层值。
     *
     * @param current 本段执行所属的环境
     * @return 关闭时恢复之前环境的作用域
     */
    public static EnvironmentScope useEnvironment(Environment current) {
        Environment previous = CURRENT_ENVIRONMENT.get();
        CURRENT_ENVIRONMENT.set(current);
        return () -> {
            if (previous == null) {
                CURRENT_ENVIRONMENT.remove();
            } else {
                CURRENT_ENVIRONMENT.set(previous);
            }
        };
    }

    @FunctionalInterface
    public interface EnvironmentScope extends AutoCloseable {
        /**
         * 结束本次绑定并恢复进入作用域前的线程状态。
         */
        @Override
        void close();
    }

    /**
     * 登记已就绪的应用上下文，并在关闭事件到达时移除登记。
     *
     * @param context 本次处理所属的上下文
     * @param application 本轮启动的 Spring 应用实例
     */
    public static synchronized void registerContext(ConfigurableApplicationContext context, SpringApplication application) {
        // 只在登记的应用自身关闭时清除映射，子上下文传播的关闭事件不会清掉父应用。
        context.addApplicationListener(event -> {
            if (event instanceof ContextClosedEvent closed && closed.getApplicationContext() == context) {
                unregisterContext(context);
            }
        });
        contexts.put(context, application);
        selectDefaultContext();
    }

    /**
     * 移除已关闭的应用，并重新确定旧静态入口可使用的默认环境。
     *
     * @param context 本次处理所属的上下文
     */
    private static synchronized void unregisterContext(ConfigurableApplicationContext context) {
        contexts.remove(context);
        selectDefaultContext();
    }

    /**
     * 基于仍在运行的上下文重新计算环境和应用上下文是否可唯一确定。
     */
    private static void selectDefaultContext() {
        ConfigurableApplicationContext selected = null;
        boolean ambiguousEnvironment = false;
        for (ConfigurableApplicationContext candidate : contexts.keySet()) {
            if (selected != null && candidate.getEnvironment() != selected.getEnvironment()) {
                ambiguousEnvironment = true;
            }
            selected = candidate;
        }
        // 多个上下文可能共用同一个环境。环境读取和 Bean 查找各自判断是否有唯一归属。
        contextRequired = contexts.size() > 1;
        environmentRequired = ambiguousEnvironment;
        useDefaultContext(selected, contexts.get(selected));
        if (environmentRequired) {
            environment = null;
        }
        if (contextRequired) {
            applicationContext = null;
            springApplication = null;
        }
    }

    /**
     * 更新旧静态字段中保存的默认应用元数据和环境引用。
     *
     * @param context 本次处理所属的上下文
     * @param application 本轮启动的 Spring 应用实例
     */
    private static void useDefaultContext(ConfigurableApplicationContext context, SpringApplication application) {
        applicationContext = context;
        environment = context == null ? null : context.getEnvironment();
        springApplication = application;
        mainClass = application == null ? null : mainApplicationClass(application);
        mainClassPath = mainClass == null ? "" : mainClass.getPackageName();
    }

    /**
     * 获取主启动类，未显式指定时从 Spring 应用启动源选择一个类。
     *
     * @param application 本轮启动的 Spring 应用实例
     * @return 主启动类或候选启动源；不存在时返回 {@code null}
     */
    public static Class<?> mainApplicationClass(SpringApplication application) {
        if (application.getMainApplicationClass() != null) {
            return application.getMainApplicationClass();
        }
        return application.getAllSources().stream().filter(Class.class::isInstance)
                .map(source -> (Class<?>) source).findFirst().orElse(null);
    }

    public static boolean isReady() {
        return isReady.get();
    }

    public static void ready() {
        if (isReady.get()) {
            return;
        }
        isReady.compareAndSet(false, true);
    }

    public final static Map<String, AtomicBoolean> isInitPreLoadApplication = MapUtil.newHashMap();



    @Getter
    private static final EjSysProperties defaultEjSysProperties = new EjSysProperties();
    private static final Map<String, Object> defaultMap = new HashMap<>();


    // 提取初始值 不想去用反射拿影响性能
    static {
        Map<String, Object> stringObjectMap = BeanUtil.beanToMap(defaultEjSysProperties, true, false);
        for (String key : stringObjectMap.keySet()) {
            Object o = stringObjectMap.get(key);
            String s = SysConstant.PARAM_PREFIX + SP.DOT + key.replaceAll(SP.UNDERSCORE, SP.DASH);
            defaultMap.put(s, o);
        }
    }


    /**
     * 接收 Spring 容器回调，为缺少启动期作用域的传统调用保存上下文。
     *
     * @param applicationContext Spring 容器传入的应用上下文
     */
    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        if (CURRENT_ENVIRONMENT.get() == null && !contextRequired) {
            Easy4j.applicationContext = applicationContext;
        }
    }

    public static String getProperty(String name) {
        return getProperty(name, String.class);
    }

    public static String getProperty(String name, String defaultValue) {
        String property = getProperty(name, String.class);
        property = ObjectUtil.isEmpty(property) ? defaultValue : property;
        return property;
    }

    public static <T> T getRequiredProperty(String name, Class<T> aclass) {
        return getPropertyWith(name, aclass, true, null);
    }

    public static String getRequiredProperty(String name) {
        return getPropertyWith(name, String.class, true, null);
    }

    public static <T> T getProperty(String name, Class<T> aclass) {
        return getPropertyWith(name, aclass, false, null);
    }

    public static <T> T getProperty(String name, Class<T> aclass, T defaultValue) {
        T propertyWith = getPropertyWith(name, aclass, false, null);
        propertyWith = ObjectUtil.isEmpty(propertyWith) ? defaultValue : propertyWith;
        return propertyWith;
    }

    public static <T> T getEnvProperty(String name, Class<T> aclass, Environment environment) {
        return getPropertyWith(name, aclass, false, environment);
    }

    public static <T> T getEnvProperty(String name, Class<T> aclass, T defaultValue, Environment environment) {
        T propertyWith = getPropertyWith(name, aclass, false, environment);
        propertyWith = ObjectUtil.isEmpty(propertyWith) ? defaultValue : propertyWith;
        return propertyWith;
    }

    public static <T> T getRequiredEnvProperty(String name, Class<T> aclass, Environment environment) {
        return getPropertyWith(name, aclass, true, environment);
    }

    /**
     * 按所属环境读取并转换属性，必要时尝试标准键映射和 Easy4j 默认值。
     *
     * @param <T> 目标属性的类型
     * @param name 待查询的配置键
     * @param aclass 目标属性类型
     * @param isRequired 是否要求该属性存在
     * @param _environment 显式指定的属性来源，为空时使用当前绑定的环境
     * @return 转换后的属性值；可选属性未配置时可能返回 {@code null}
     */
    private static <T> T getPropertyWith(String name, Class<T> aclass, boolean isRequired, Environment _environment) {
        boolean isNullEnv = _environment == null;
        Environment source = isNullEnv ? currentEnvironment() : _environment;
        T property = source == null ? null : source.getProperty(name, aclass);
        String[] staticVs = null;
        if (name.startsWith(SysConstant.PARAM_PREFIX + SP.DOT)) {
            if (ObjectUtil.isEmpty(property)) {
                staticVs = EjSysProperties.getStaticVs(name);
                /*
                 * SpringVs 的空字符串表示未声明别名。Cloud 刷新环境可能包含同名空键，
                 * 读取它会将无关的布尔值转换成端口。仍只查首个映射并沿用当前应用环境。
                 */
                if (staticVs != null && staticVs.length > 0) {
                    String alias = staticVs[0];
                    if (StrUtil.isNotBlank(alias) && !StrUtil.equalsAnyIgnoreCase(alias, name)) {
                        property = getPropertyWith(alias, aclass, false, source);
                    }
                }
            }
            if (ObjectUtil.isEmpty(property)) {
                Object orDefault = defaultMap.get(name);
                if (!ObjectUtil.isEmpty(orDefault)) {
                    return Convert.convert(aclass, orDefault);
                }
            }
        }
        if (isRequired && ObjectUtil.isEmpty(property)) {
            errorInfo(name, staticVs);
        }
        return property;
    }

    /**
     * 必填项在别名和默认值回退后仍缺失时，列出可选属性键和允许的枚举值。
     *
     * @param name 调用方要求的属性键
     * @param staticVs 可用别名，允许为空
     * @throws StartupFailure.InvalidProperty 必填属性缺失
     */
    private static void errorInfo(String name, String[] staticVs) {
        Set<String> objects = new LinkedHashSet<>();
        objects.add(name);
        if (staticVs != null) {
            for (String staticV : staticVs) {
                if (StrUtil.isNotBlank(staticV)) {
                    objects.add(staticV);
                }
            }
        }

        String join = String.join("或", objects);

        String enums = Optional.ofNullable(EjSysProperties.getSpringVs(name))
                .map(SpringVs::valueEnums)
                .map(e -> String.join("、", e))
                .orElse("");
        if (StrUtil.isNotBlank(enums)) join += SP.SPACE + StrUtil.wrap(enums, "【", "】");

        throw new StartupFailure.InvalidProperty("请设置参数：" + join,
                "请在当前应用的配置文件或环境变量中提供必填项，并检查活动 Profile 和配置中心的加载顺序。");
    }

    /**
     * 先从给定的map拿、如果没有再走getProperty接下来的流程
     *
     * @param init
     * @param name
     * @param aclass
     * @param <T>
     * @return
     */
    public static <T> T getProperty(Map<String, Object> init, String name, Class<T> aclass) {
        Object o = Optional.ofNullable(init)
                .map(e -> e.get(name))
                .orElse(null);
        if (Objects.nonNull(o)) {
            return Convert.convert(aclass, o);
        }
        return getProperty(name, aclass);
    }


    /**
     * 从本次运行环境读取原生 JDBC 地址。仅在缺少 Spring 地址时解析 Easy4j 简写。
     *
     * @return 不含简写凭据的 JDBC 地址，未配置时为 null
     */
    private static String getDbUrlByEnvironment() {
        String url = getProperty(SysConstant.DB_URL_STR);
        if (StrUtil.isNotBlank(url)) {
            return url;
        }
        return ConnectionString.parse(getProperty(SysConstant.DB_URL_STR_NEW)).url();
    }

    /**
     * 判断应用是否禁止框架自动建表以及依赖这些表的后台任务。
     * 启动早期尚无应用环境时沿用启动参数，避免后台线程重新推断配置归属。
     *
     * @param owner 所属应用环境，为空时使用当前绑定的环境
     * @return 显式禁用时为真，未配置时保持自动建表
     */
    public static boolean isDbAutoDdlDisabled(Environment owner) {
        Environment env = owner == null ? currentEnvironment() : owner;
        return env == null
                ? Boolean.parseBoolean(AbstractEasy4jEnvironment.getInitParameterValue(SysConstant.DISABLED_DB_AUTO_DDL))
                : env.getProperty(SysConstant.DISABLED_DB_AUTO_DDL, Boolean.class, false);
    }

    /**
     * 启动阶段仅使用当前环境的 JDBC 协议选择数据库类型，实际连接上的产品识别交给方言模块。
     *
     * @return 规范产品标识，缺少地址或协议未知时返回 other
     */
    private static String getDbTypeByEnvironment() {
        return SqlType.resolve(getDbUrlByEnvironment()).dbType().getDb();
    }


    public static String getDbUrl() {
        return getDbUrlByEnvironment();
    }

    public static String getDbType() {
        return getDbTypeByEnvironment();
    }

    // load ext properties
    // load bootstrap class annotation metadata
    /**
     * 按当前已绑定环境初始化主类注解提供的默认属性。
     */
    public static void initExtProperties() {
        if (currentEnvironment() instanceof ConfigurableEnvironment current && springApplication != null) {
            initExtProperties(current, springApplication);
        }
    }

    /**
     * 取出当前环境中的启动类注解默认属性。
     *
     * @return 注解默认属性的副本
     */
    public static Properties getExtProperties() {
        return getExtProperties(currentEnvironment());
    }

    /**
     * 复制指定环境中已注册的启动类注解默认属性。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @return 属性副本；没有对应属性源时为空
     */
    static Properties getExtProperties(Environment environment) {
        Properties result = new Properties();
        if (environment instanceof ConfigurableEnvironment current
                && current.getPropertySources().get(EJ_SYS_ANNOTATION_PROPERTIES) instanceof MapPropertySource source) {
            result.putAll(source.getSource());
        }
        return result;
    }

    /**
     * 读取启动类注解，并将生成的属性放到所属环境的低优先级来源。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param application 本轮启动的 Spring 应用实例
     */
    static void initExtProperties(ConfigurableEnvironment environment, SpringApplication application) {
        MutablePropertySources sources = environment.getPropertySources();
        if (sources.contains(EJ_SYS_ANNOTATION_PROPERTIES)) {
            return;
        }
        Class<?> mainClass = mainApplicationClass(application);
        Map<String, Object> extMap = new HashMap<>();
        if (Objects.nonNull(mainClass)) {
            String serverName = null;
            int serverPort = 0;
            String ejDataSource = null;
            boolean enableH2 = false;
            String h2Url = "";
            String h2ConsoleUsername = "sa";
            String h2ConsolePassword = "password";
            String author = "";
            String serviceDesc = "";
            Easy4JStarter annotation = mainClass.getAnnotation(Easy4JStarter.class);
            Easy4JStarterNd annotation2 = mainClass.getAnnotation(Easy4JStarterNd.class);
            Easy4JStarterTest annotation3 = mainClass.getAnnotation(Easy4JStarterTest.class);
            if (Objects.nonNull(annotation)) {
                serverName = annotation.serverName();
                serverPort = annotation.serverPort();
                ejDataSource = annotation.ejDataSourceUrl();
                enableH2 = annotation.enableH2();
                h2Url = annotation.h2Url();
                author = annotation.author();
                serviceDesc = annotation.serviceDesc();
                h2ConsoleUsername = annotation.h2ConsoleUsername();
                h2ConsolePassword = annotation.h2ConsolePassword();
            } else if (Objects.nonNull(annotation2)) {
                serverName = annotation2.serverName();
                serverPort = annotation2.serverPort();
                ejDataSource = annotation2.ejDataSourceUrl();
                enableH2 = annotation2.enableH2();
                h2Url = annotation2.h2Url();
                author = annotation2.author();
                serviceDesc = annotation2.serviceDesc();
                h2ConsoleUsername = annotation2.h2ConsoleUsername();
                h2ConsolePassword = annotation2.h2ConsolePassword();
            } else if (Objects.nonNull(annotation3)) {
                serverName = annotation3.serverName();
                serverPort = annotation3.serverPort();
                ejDataSource = annotation3.ejDataSourceUrl();
                enableH2 = annotation3.enableH2();
                h2Url = annotation3.h2Url();
                author = annotation3.author();
                serviceDesc = annotation3.serviceDesc();
                h2ConsoleUsername = annotation3.h2ConsoleUsername();
                h2ConsolePassword = annotation3.h2ConsolePassword();
            }
            if (StrUtil.isNotBlank(serverName)) {
                extMap.put(SysConstant.SPRING_SERVER_NAME, serverName);
            }
            extMap.put(SysConstant.H2_ENABLE, enableH2);
            if (StrUtil.isNotBlank(h2Url)) {
                extMap.put(SysConstant.H2_URL, h2Url);
            }
            if (StrUtil.isNotBlank(author)) {
                extMap.put(SysConstant.AUTHOR, author);
            }
            if (StrUtil.isNotBlank(serviceDesc)) {
                extMap.put(SysConstant.EASY4J_SERVICE_DESC, serviceDesc);
            }
            if (StrUtil.isNotBlank(h2ConsoleUsername)) {
                extMap.put(SysConstant.H2_USER_NAME, h2ConsoleUsername);
            }
            if (StrUtil.isNotBlank(h2ConsolePassword)) {
                extMap.put(SysConstant.H2_PASSWORD, h2ConsolePassword);
            }
            if (StrUtil.isNotBlank(ejDataSource)) {
                extMap.put(SysConstant.DB_URL_STR_NEW, ejDataSource);
            }
            if (serverPort > 0) {
                extMap.put(SysConstant.SPRING_SERVER_PORT, serverPort);
            }
        }

        sources.addLast(new MapPropertySource(EJ_SYS_ANNOTATION_PROPERTIES, extMap));
    }

    /**
     * 绑定当前环境中的 Easy4j 配置。
     *
     * @return 当前环境的 Easy4j 配置对象
     */
    public static EjSysProperties getEjSysProperties() {
        return getEjSysPropertiesFromEnv(currentEnvironment());
    }

    /**
     * 使用指定环境绑定 Easy4j 配置，手动绑定时同步传递所属环境，缺少环境或配置时使用默认值。
     *
     * @param env 传入的属性环境
     * @return 绑定得到的配置对象或默认对象
     */
    public static EjSysProperties getEjSysPropertiesFromEnv(Environment env) {
        if (env == null) env = currentEnvironment();
        if (env == null) return new EjSysProperties();
        EjSysProperties properties = Binder.get(env).bind(SysConstant.PARAM_PREFIX, EjSysProperties.class)
                .orElseGet(EjSysProperties::new);
        properties.setEnvironment(env);
        return properties;
    }

    /**
     * 读取当前应用的认证和登录策略，保留固定账号推导的默认开关。
     *
     * @return 当前认证配置，无环境时使用默认值
     * @throws BindException 认证配置无法绑定
     */
    public static SauthProperties getSauthProperties() {
        return getSauthPropertiesFromEnv(currentEnvironment());
    }

    /**
     * 读取指定应用的认证配置。与完整绑定共用该环境的缺省签名密钥，切换应用时独立取值。
     *
     * @param env 所属应用环境，为空时沿用当前环境
     * @return 本次读取的认证配置，无环境时使用默认值
     * @throws BindException 认证配置无法绑定
     */
    public static SauthProperties getSauthPropertiesFromEnv(Environment env) {
        Environment current = env == null ? currentEnvironment() : env;
        var settings = bindSection(current, "easy4j.sauth", SauthProperties.class,
                SauthProperties::new, EjSysProperties::getSauth);
        if (current != null) {
            settings.setEnvironment(current);
        }
        return settings;
    }

    /**
     * 按当前应用读取控制台展示和分页选项，配置刷新后下次查询生效。
     *
     * @return 控制台配置，缺省时使用模块默认值
     * @throws BindException 控制台配置无法绑定
     */
    public static ConsoleProperties getConsoleProperties() {
        return bindSection(currentEnvironment(), "easy4j.console", ConsoleProperties.class,
                ConsoleProperties::new, EjSysProperties::getConsole);
    }

    /**
     * 按当前应用读取代码生成页面的访问控制选项。
     *
     * @return 代码生成配置，缺省时使用模块默认值
     * @throws BindException 代码生成配置无法绑定
     */
    public static CodeGenProperties getCodeGenProperties() {
        return bindSection(currentEnvironment(), "easy4j.code-gen", CodeGenProperties.class,
                CodeGenProperties::new, EjSysProperties::getCodeGen);
    }

    /**
     * 按当前应用读取日志采集、写入和清理配置，独立的全局日志开关仍按原键读取。
     *
     * @return 请求日志配置，缺省时使用模块默认值
     * @throws BindException 请求日志配置无法绑定
     */
    public static EjLogProperties getRequestLogProperties() {
        return bindSection(currentEnvironment(), "easy4j.request-log", EjLogProperties.class,
                EjLogProperties::new, EjSysProperties::getRequestLog);
    }

    /**
     * 查询当前应用的 ORM 覆盖项，未指定时继续由数据库操作决定默认行为。
     *
     * @return 当前 ORM 覆盖项，无环境或未配置时返回 null
     * @throws BindException ORM 配置无法绑定
     */
    public static OrmProperties getOrmProperties() {
        return bindSection(currentEnvironment(), OrmProperties.PREFIX, OrmProperties.class,
                () -> null, EjSysProperties::getOrm);
    }

    /**
     * 读取指定应用的接口加解密选项，密钥随环境重新解析。
     *
     * @param env 所属应用环境，为空时沿用当前环境
     * @return 加解密配置，缺省时使用模块默认值
     * @throws BindException 加解密配置无法绑定
     */
    public static ApiEncryptionProperties getEncryptionPropertiesFromEnv(Environment env) {
        return bindSection(env, ApiEncryptionProperties.PREFIX, ApiEncryptionProperties.class,
                ApiEncryptionProperties::new, EjSysProperties::getEncryption);
    }

    /**
     * 从调用方所属应用读取 RPC 配置，不保留客户端或注册中心的连接状态。
     *
     * @param env 所属应用环境，为空时沿用当前环境
     * @return RPC 配置，缺省时使用模块默认值
     * @throws BindException RPC 配置无法绑定
     */
    public static RpcProperties getRpcPropertiesFromEnv(Environment env) {
        return bindSection(env, RpcProperties.PREFIX, RpcProperties.class, RpcProperties::new, EjSysProperties::getRpc);
    }

    /**
     * 读取当前应用的功能禁用选项，兼容直接提供配置对象的属性源。
     *
     * @param env 所属应用环境，为空时沿用当前环境
     * @return 禁用选项，缺省时使用模块默认值
     * @throws BindException 禁用选项无法绑定
     */
    public static DisabledProperties getDisabledPropertiesFromEnv(Environment env) {
        return bindSection(env, "easy4j.disabled", DisabledProperties.class,
                DisabledProperties::new, EjSysProperties::getDisabled);
    }

    /**
     * 查询框架数据源简写，供注册方式判断使用。原生 Spring 数据源由调用方单独检查。
     *
     * @param env 所属应用环境，为空时沿用当前环境
     * @return 数据源简写，未指定时返回 null
     * @throws BindException 数据源简写无法绑定
     */
    public static String getDataSourceUrlFromEnv(Environment env) {
        return bindSection(env, SysConstant.DB_URL_STR_NEW, String.class, () -> null, EjSysProperties::getDataSourceUrl);
    }

    /**
     * 只绑定调用方需要的配置项，保留 Spring 的宽松命名、占位符、属性源顺序及绑定异常。
     *
     * @param env 所属应用环境，为空时沿用当前环境
     * @param key 以 easy4j 开头的规范配置键
     * @param type 配置项类型
     * @param defaults 无环境或未配置时提供原有默认值
     * @param fromRoot 属性源直接提供根配置对象时读取对应字段
     * @param <T> 本次读取的配置类型
     * @return 当前值或模块默认值
     * @throws BindException 指定配置项无法绑定
     */
    private static <T> T bindSection(Environment env, String key, Class<T> type, Supplier<T> defaults,
                                     Function<EjSysProperties, T> fromRoot) {
        if (env == null) env = currentEnvironment();
        if (env == null) return defaults.get();
        /*
         * 编程式属性源可直接提供根对象。此时 Binder 优先使用该实例，即使另有显式子键。
         * 常规配置按子键从本次环境绑定，属性源的新增、替换和移除无需额外的失效通知。
         */
        if (env.getProperty(SysConstant.PARAM_PREFIX, Object.class) instanceof EjSysProperties root) {
            return fromRoot.apply(root);
        }
        return Binder.get(env).bind(key, type).orElseGet(defaults);
    }


//    public static String jsonSerialization(Object object) {
//        ObjectMapper objectMapper = new ObjectMapper();
//
//
//    }

    public static String getEjSysPropertyName(Field field) {
        int modifiers = field.getModifiers();
        if (Modifier.isStatic(modifiers) || Modifier.isFinal(modifiers) || Modifier.isTransient(modifiers)) {
            return null;
        }
        String name = field.getName();
        String underlineCase = StrUtil.toUnderlineCase(name);
        String lowerCase = underlineCase.toLowerCase();
        String s = lowerCase.replaceAll(SP.UNDERSCORE, SP.DASH);
        return SysConstant.PARAM_PREFIX + SP.DOT + s;
    }

    public static <T> String getEjSysPropertyName(SFunction<T, ?> func) {
        Field field = ReflectUtil.getField(EjSysProperties.class, LambdaUtil.getFieldName(func));
        return getEjSysPropertyName(field);
    }

    /**
     * 从所属 Spring 应用获取 Easy4j 上下文，兼容独立运行时的 Bean 查询。
     *
     * @return 用于读取应用和线程数据的 Easy4j 上下文
     */
    public static Easy4jContext getContext() {
        ApplicationContext context = currentApplicationContext();
        if (context == null && CURRENT_ENVIRONMENT.get() != null) {
            throw new IllegalStateException("The bound Environment has no owning ApplicationContext yet.");
        }
        return context == null ? SpringUtil.getBean(Easy4jContext.class) : context.getBean(Easy4jContext.class);
    }


    /**
     * 获取全局简单的用户信息上下文
     * @return
     */
    public static UserContext getUserContext() {
        Easy4jContext context = getContext();
        Optional<Object> threadHashValue = context.getThreadHashValue(UserContext.USER_CONTEXT_NAME, UserContext.USER_CONTEXT_NAME);
        if (threadHashValue.isPresent()) {
            Object o = threadHashValue.get();
            return (UserContext) o;
        }
        UserContext userContext = new UserContext();
        userContext.setEmpty(true);
        return userContext;
    }


    public static void info(String msg, Object... objects) {
        log.info(msg, objects);
    }

    public static void error(String msg, Object... objects) {
        log.error(msg, objects);
    }

    public static void error(String msg, Throwable objects) {
        log.error(msg, objects);
    }

    public static void debug(String msg, Object... objects) {
        log.debug(msg, objects);
    }

    public static void warn(String msg, Object... objects) {
        log.warn(msg, objects);
    }


    /**
     * 运行期间沿用启动时的数据库类型识别，兼容仅提供 Easy4j 连接简写的环境。
     *
     * @return 主库类型名称，无法识别时返回 other
     */
    public static String getType() {
        return getDbTypeByEnvironment();
    }

    /**
     * 实时控制状态拦截
     * 从环境中拿取规则，根据规则检查状态是否合法
     * ps: releaseStatus-发布状态不允许操作:1,2,3;
     *
     * @param key 配置的key
     * @param obj 要检查的对象
     */
    @Desc("从环境中拿取规则，根据规则检查状态是否合法,key的规则 [状态参数]-[状态解释]:拒绝的值逗号分割;  status-该项目状态不允许操作:1-已提交,2-已核对,3-已发送;")
    public static void checkStatusFromProperty(String key, Object obj) {
        if (StrUtil.isBlank(key) || obj == null) return;
        String property = getProperty(key, "");
        try {
            if (StrUtil.isBlank(property)) return;
            String[] split = ListTs.split(property, ";");
            for (String s : split) {
                String[] split1 = ListTs.split(s, ":");
                String[] split2 = ListTs.split(ListTs.get(split1, 0), "-");
                String name = ListTs.get(split2, 0);
                if (StrUtil.isBlank(name)) continue;
                String nameDesc = ListTs.get(split2, 1);
                String[] valueArray = ListTs.split(ListTs.get(split1, 1), ",");
                Object fieldValue = ReflectUtil.getFieldValue(obj, name);
                for (String value : valueArray) {
                    // null值也会匹配
                    if (StrUtil.equals(value, Convert.toStr(fieldValue))) {
                        String[] split3 = ListTs.split(value, "-");
                        String s1 = ListTs.get(split3, 1);
                        if (StrUtil.isNotBlank(nameDesc)) {
                            if (StrUtil.isNotBlank(s1)) {
                                nameDesc = nameDesc + "【" + s1 + "】";
                            }
                        } else {
                            if (StrUtil.isNotBlank(s1)) {
                                nameDesc = name + "状态不合法【" + s1 + "】";
                            } else {
                                nameDesc = name + "状态不合法【" + fieldValue + "】";
                            }
                        }
                        throw new EasyException(nameDesc);
                    }
                }
            }
        } catch (Exception ignored) {

        }
    }

}
