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

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.resolve.BootStrapSpecialVsResolve;
import io.github.lbkones.base.resolve.StandAbstractEasy4jResolve;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.utils.DefLog;
import io.github.lbkones.pure.concurrent.ObjectHolder;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import lombok.Getter;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.env.ConfigTreePropertySource;
import org.springframework.boot.env.PropertiesPropertySourceLoader;
import org.springframework.boot.env.PropertySourceLoader;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * 抽象处理配置
 * 继承这个之后拿取配置一定能拿到除了远程配置中心加载之外的所有配置
 *
 * @author bokun.li
 * @date 2023/10/30
 */
@Getter
public abstract class AbstractEasy4jEnvironment extends StandAbstractEasy4jResolve implements EnvironmentPostProcessor {


    public ConfigurableEnvironment configEnvironment;
    private SpringApplication application;

    /**
     * 返回本次环境处理所属的应用主类。
     *
     * @return 主类或从应用启动源确定的候选类
     */
    protected Class<?> getMainApplicationClass() {
        return Easy4j.mainApplicationClass(application);
    }

    public static final String FIRST_ENV_NAME = "first-load-env-file-for-" + SysConstant.PARAM_PREFIX;

    /**
     * 返回环境处理器的名称，内置模块使用 {@code easy4j-module-<模块名>}。
     * 需要自动读取模块配置文件时，名称包含 {@code .properties}、{@code .yml} 或 {@code .yaml} 后缀。
     *
     * @return 环境处理器名称或模块配置文件名
     */
    public abstract String getName();

    public abstract Properties getProperties();

    public DefLog getLogger() {
        return ObjectHolder.INSTANCE.getOrNewObject(DefLog.class, new DefLog());
    }

    public abstract void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application);

    // 环境初始化
    /**
     * 保存本轮处理使用的环境与应用实例。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param application 本轮启动的 Spring 应用实例
     */
    public void initEnv(ConfigurableEnvironment environment, SpringApplication application) {
        this.configEnvironment = environment;
        this.application = application;
    }

    /**
     * 优先按文件路径查找普通文件，再在类路径中查找同名资源。
     *
     * @param name 要查找的文件路径或类路径资源名称
     * @return 可延迟打开的资源；找不到时返回 {@code null}
     * @author bokun.li
     * @date 2025/6/24
     */
    public Resource getResourceFromName(String name) {
        File file = new File(name);
        if (file.isFile()) {
            return new FileSystemResource(file);
        }
        ClassPathResource resource = new ClassPathResource(name);
        return resource.exists() ? resource : null;
    }

    /**
     * 是否跳过环境设置
     * 由子类重写
     *
     * @author bokun.li
     * @date 2025/6/24
     */
    public boolean isSkip() {
        return false;
    }

    /**
     * 组合PropertySource
     *
     * @param load 加载结果
     * @param name 组合PropertySource的名称
     * @return PropertySource<?>
     */
    public static PropertySource<?> compositeSources(List<PropertySource<?>> load, String name) {
        PropertySource<?> propertySource = null;
        if (load.size() == 1) {
            propertySource = load.get(0);
        } else if (load.size() > 1) {
            CompositePropertySource compositePropertySource = new CompositePropertySource(name);
            for (PropertySource<?> source : load) {
                compositePropertySource.addPropertySource(source);
            }
            propertySource = compositePropertySource;
        }
        return propertySource;
    }

    /**
     * 在当前环境作用域中加载配置文件与子类提供的属性，再执行子类的环境处理回调。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param application 本轮启动的 Spring 应用实例
     * @author bokun.li
     * @date 2025/6/24
     */
    @Override
    public final synchronized void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        initEnv(environment, application);
        try (var scope = Easy4j.useEnvironment(environment)) {
            if (isInjectionDisabled(environment)) {
                return;
            }
            String name = getName();
            String initParameterValue = environment.getProperty(SysConstant.EASY4J_ENV_DEBUG);
            if (StrUtil.equals("true", initParameterValue)) {
                System.out.println(LogUtil.compact("environment post processor -> " + name));
            }
            if (isSkip()) {
                System.out.println(LogUtil.compact("skip " + getName() + " config.."));
                return;
            }
            MutablePropertySources propertySources = environment.getPropertySources();
            Properties properties = getProperties();
            if (StrUtil.isNotBlank(name)) {
                String fileSourceName = null;
                PropertySourceLoader loader = null;
                if (name.endsWith(SP.YML_SUFFIX) || name.endsWith(SP.YAML_SUFFIX)) {
                    loader = new YamlPropertySourceLoader();
                } else if (name.endsWith(SP.PROPERTIES_SUFFIX)) {
                    if (name.startsWith(SP.APPLICATION) || name.startsWith(SP.BOOTSTRAP)) {
                        throw new EasyException("name can not start with " + SP.APPLICATION + " , " + SP.BOOTSTRAP);
                    }
                    loader = new PropertiesPropertySourceLoader();
                }
                // 仅在文件后缀受支持时查找资源，文件内容由加载器按需打开。
                Resource resource = loader == null ? null : getResourceFromName(name);
                if (resource != null && resource.exists()) {
                    try {
                        List<PropertySource<?>> load = loader.load(name, resource);
                        PropertySource<?> propertySource = compositeSources(load, name);
                        if (propertySource != null) {
                            environment.getPropertySources().addLast(propertySource);
                            getLogger().info(LogUtil.compact("the " + name.toLowerCase() + " parameter is SuccessFull replaced。"));
                            fileSourceName = propertySource.getName();
                        }
                    } catch (IOException e) {
                        throw new IllegalStateException("Failed to load custom configuration " + name, e);
                    }
                }
                if (Objects.nonNull(properties) && !properties.isEmpty()) {
                    String name2 = name;
                    if (fileSourceName != null) {
                        // 子类提供的属性优先于本处理器加载的同名配置文件。
                        name2 += "--";
                        PropertiesPropertySource propertiesPropertySource = new PropertiesPropertySource(name2, properties);
                        propertySources.addBefore(fileSourceName, propertiesPropertySource);
                        getLogger().info(LogUtil.compact("the " + name2.toLowerCase() + " parameter is SuccessFull replaced。"));
                    } else {
                        PropertiesPropertySource propertiesPropertySource = new PropertiesPropertySource(name2, properties);
                        propertySources.addLast(propertiesPropertySource);
                        getLogger().info(LogUtil.compact("the " + name2.toLowerCase() + " parameter is SuccessFull replaced。"));
                    }

                }
            }
            handlerEnvironMent(environment, application);
        }
    }

    /**
     * 将启动类注解默认值注册到所属环境，并为调用方提供默认值视图。
     *
     * @return 使用当前环境注解属性作为默认值的属性对象
     */
    public Properties handlerDefaultAnnotationValues() {
        Easy4j.initExtProperties(configEnvironment, application);
        return new Properties(Easy4j.getExtProperties(configEnvironment));
    }

    /**
     * 提取启用和额外包含的 Spring Profile，按首次出现顺序去重。
     *
     * @param source 用于读取 Profile 的属性源，为空时查询当前启动参数
     * @return 按配置顺序排列的 Profile 集合
     */
    public Set<String> getProfileNameList(PropertySource<?> source) {
        Set<String> profiles = new LinkedHashSet<>();
        for (String key : List.of(SysConstant.SPRING_PROFILE_ACTIVE, SysConstant.SPRING_PROFILE_INCLUDES)) {
            Object value = source == null ? getInitParameterValue(key) : source.getProperty(key);
            if (value != null) {
                Arrays.stream(value.toString().split(",")).map(String::trim)
                        .filter(profile -> !profile.isEmpty()).forEach(profiles::add);
            }
        }
        return profiles;
    }

    /**
     * 读取关闭 Easy4j 自动注入的开关。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @return 关闭自动注入时返回 {@code true}
     */
    protected static boolean isInjectionDisabled(ConfigurableEnvironment environment) {
        return environment.getProperty(SysConstant.DISABLED_ENV_INJECT, Boolean.class, false);
    }

    /**
     * 按当前启动属性源的优先级读取参数，独立运行时回退到命令行、JVM 属性和系统环境。
     *
     * @param name 待查询的启动参数名称
     * @return 参数值；未配置时返回 {@code null}
     */
    public static String getInitParameterValue(String name) {
        if (Easy4j.currentEnvironment() instanceof ConfigurableEnvironment current) {
            MutablePropertySources startup = new MutablePropertySources();
            for (PropertySource<?> source : current.getPropertySources()) {
                String sourceName = source.getName();
                if (source instanceof CommandLinePropertySource<?> ||
                        CommandLinePropertySource.COMMAND_LINE_PROPERTY_SOURCE_NAME.equals(sourceName) ||
                        StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME.equals(sourceName) ||
                        StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME.equals(sourceName)) {
                    startup.addLast(source);
                }
            }
            return new PropertySourcesPropertyResolver(startup).getProperty(name);
        }
        return StrUtil.firstNonBlank(Easy4j.getSpringInputArgsMap().get(name),
                new StandardEnvironment().getProperty(name));
    }

    /**
     * 在远端导入前预读取本地 Config Data，构建 Easy4j 引导属性源。
     */
    public void preLoadApplicationProfile() {
        MutablePropertySources sources = configEnvironment.getPropertySources();
        if (!sources.contains(FIRST_ENV_NAME)) {
            LocalBootstrapConfig.useArchiveDirectory(configEnvironment, application);
            ConfigurableEnvironment local = LocalBootstrapConfig.load(configEnvironment, application);
            if (isInjectionDisabled(local)) {
                sources.addLast(new BootstrapPropertySource(
                        Map.of(SysConstant.DISABLED_ENV_INJECT, true), Collections.emptySet()));
                return;
            }
            Map<String, Object> values = bootProperties(local, local);
            if (!configEnvironment.containsProperty(SysConstant.SPRING_CLOUD_NACOS_CONFIG_ENABLED)) {
                String enabled = local.getProperty(SysConstant.SPRING_CLOUD_NACOS_CONFIG_ENABLED);
                if (enabled != null) {
                    values.put(SysConstant.SPRING_CLOUD_NACOS_CONFIG_ENABLED, enabled);
                }
            }
            values.remove(Easy4jThreads.ENABLE_PROPERTY);
            Map<String, Object> aliases = new LinkedHashMap<>(values);
            // 远端配置值尚未到位时保留原始占位符，暂不生成对应的 Spring 派生属性。
            aliases.values().removeIf(value -> value.toString().contains("${"));
            new BootStrapSpecialVsResolve().handler(aliases, null);
            values.putAll(aliases);
            Set<String> inputSources = new HashSet<>();
            sources.forEach(source -> inputSources.add(source.getName()));
            sources.addLast(new BootstrapPropertySource(values, inputSources));
        }
    }

    /**
     * 在正式 Config Data 加载后移除早期原始值，使用正式环境重新计算本地派生键。
     *
     * @param environment 本次操作所属的 Spring 环境
     */
    static void finishConfigData(ConfigurableEnvironment environment) {
        MutablePropertySources sources = environment.getPropertySources();
        boolean disabled = isInjectionDisabled(environment);
        PropertySource<?> early = sources.remove(FIRST_ENV_NAME);
        if (disabled) {
            return;
        }
        if (!(early instanceof BootstrapPropertySource bootstrap)) {
            if (early != null) {
                sources.addLast(early);
            }
            return;
        }
        try {
            ConfigurableEnvironment local = LocalBootstrapConfig.copyOf(environment, source ->
                    bootstrap.inputSources.contains(source.getName())
                            || source.getName().startsWith("Config resource ")
                            || source instanceof ConfigTreePropertySource);
            Map<String, Object> values = bootProperties(local, environment);
            Set<String> rawNames = new HashSet<>(values.keySet());
            new BootStrapSpecialVsResolve().handler(values, null);
            rawNames.forEach(values::remove);
            // 用正式配置重算派生键，并沿用早期源名称，为其他处理器保留插入位置。
            String next = sources.stream().map(PropertySource::getName)
                    .filter(name -> name.startsWith("Config resource ") || name.equals("defaultProperties"))
                    .findFirst().orElse(null);
            MapPropertySource aliases = new MapPropertySource(FIRST_ENV_NAME, values);
            if (next == null) {
                sources.addLast(aliases);
            } else {
                sources.addBefore(next, aliases);
            }
        } catch (RuntimeException failure) {
            // 如果重算失败，先恢复原有早期源，再向调用方传播异常。
            sources.addLast(early);
            throw failure;
        }
    }

    private static final class BootstrapPropertySource extends MapPropertySource {
        private final Set<String> inputSources;

        /**
         * 创建早期属性源并记录处理前的输入源名称。
         *
         * @param values 待写入的配置键值
         * @param inputSources 引导处理前已存在的属性源名称
         */
        private BootstrapPropertySource(Map<String, Object> values, Set<String> inputSources) {
            super(FIRST_ENV_NAME, values);
            this.inputSources = Set.copyOf(inputSources);
        }
    }

    /**
     * 从指定环境收集 Easy4j 键和需要转换的已知键，并使用给定环境解析引用。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param placeholders 用于解析占位符的环境
     * @return 按发现顺序排列的引导属性
     */
    private static Map<String, Object> bootProperties(ConfigurableEnvironment environment,
            ConfigurableEnvironment placeholders) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (PropertySource<?> source : environment.getPropertySources()) {
            if (source instanceof EnumerablePropertySource<?> enumerable) {
                for (String key : enumerable.getPropertyNames()) {
                    if (key.startsWith(SysConstant.PARAM_PREFIX_DOT)) {
                        values.computeIfAbsent(key, name -> resolveBootstrapProperty(environment, placeholders, name));
                    }
                }
            }
        }
        for (String key : List.of(SysConstant.EASY4J_SERVER_PORT, SysConstant.EASY4J_SERVER_NAME,
                SysConstant.EASY4J_NACOS_CONFIG_ENABLE, SysConstant.EASY4J_NACOS_DISCOVERY_ENABLE,
                SysConstant.EASY4J_BOOT_ADMIN_SERVER_URL, SysConstant.DB_URL_STR_NEW,
                SysConstant.EASY4J_REDIS_ENABLE, SysConstant.EASY4J_REDIS_URL,
                SysConstant.EASY4J_REDIS_CONNECTION_TYPE, SysConstant.EASY4J_REDIS_SENTINEL_PASSWORD,
                SysConstant.SPRING_REDIS_PASSWORD)) {
            values.computeIfAbsent(key, name -> resolveBootstrapProperty(environment, placeholders, name));
        }
        return values;
    }

    /**
     * 从候选源中选取优先级最高的原始值，交给指定环境解析其中的占位符。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param placeholders 用于解析占位符的环境
     * @param key 配置键或待更新数据标识
     * @return 解析后的值；未找到时返回 {@code null}
     */
    private static String resolveBootstrapProperty(ConfigurableEnvironment environment,
            ConfigurableEnvironment placeholders, String key) {
        for (PropertySource<?> source : environment.getPropertySources()) {
            Object value = source.getProperty(key);
            if (value != null) {
                return placeholders.resolvePlaceholders(value.toString());
            }
        }
        return null;
    }

    /**
     * 判断是否使用了 sca 体系
     *
     * @return
     */
    public boolean isSca() {
        boolean isEnableSca = getEnvProperty(SysConstant.EASY4J_SCA_ENABLE, boolean.class);
        if (isEnableSca) {
            return true;
        } else {
            ClassLoader classLoader = this.getClass().getClassLoader();
            try {
                classLoader.loadClass("io.github.lbkones.scconfignacos.ScaNacosEnvironmentFirst");
                return true;
            } catch (Exception ignored) {

            }
            try {
                classLoader.loadClass("io.github.lbkones.scastarter.Enable");
                return true;
            } catch (ClassNotFoundException e) {
                try {
                    classLoader.loadClass("io.github.lbkones.scagatewaystarter.Enable");
                    return true;
                } catch (ClassNotFoundException ignored) {
                }
            }
            return false;
        }
    }

    public <T> T getEnvProperty(String name, Class<T> tClass) {
        return Easy4j.getEnvProperty(name, tClass, this.configEnvironment);
    }

    public <T> T getEnvProperty(String name, Class<T> tClass, T defaultValue) {
        return Easy4j.getEnvProperty(name, tClass, defaultValue, this.configEnvironment);
    }

    public EjSysProperties getEnvEjSysProperties() {
        return Easy4j.getEjSysPropertiesFromEnv(this.configEnvironment);
    }

    // 这个默认使用String类型
    public String getEnvProperty(String name) {
        return Easy4j.getEnvProperty(name, String.class, this.configEnvironment);
    }

    // 这个没有会报错
    public String getRequiredEnvProperty(String name) {
        return Easy4j.getRequiredEnvProperty(name, String.class, this.configEnvironment);
    }

}
