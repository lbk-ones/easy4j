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
package easy4j.infra.base.starter.env;

import cn.hutool.core.util.StrUtil;
import easy4j.infra.base.properties.EjSysProperties;
import easy4j.infra.base.resolve.BootStrapSpecialVsResolve;
import easy4j.infra.base.resolve.StandAbstractEasy4jResolve;
import easy4j.infra.common.exception.EasyException;
import easy4j.infra.common.utils.DefLog;
import easy4j.infra.common.utils.ObjectHolder;
import easy4j.infra.common.utils.SP;
import easy4j.infra.common.utils.SysConstant;
import easy4j.infra.common.utils.SysLog;
import io.github.lbkones.pure.Easy4jThreads;
import lombok.Getter;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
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

    protected Class<?> getMainApplicationClass() {
        return Easy4j.mainApplicationClass(application);
    }

    public static final String FIRST_ENV_NAME = "first-load-env-file-for-" + SysConstant.PARAM_PREFIX;

    public abstract String getName();

    public abstract Properties getProperties();

    public DefLog getLogger() {
        return ObjectHolder.INSTANCE.getOrNewObject(DefLog.class, new DefLog());
    }

    public abstract void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application);

    // 环境初始化
    public void initEnv(ConfigurableEnvironment environment, SpringApplication application) {
        this.configEnvironment = environment;
        this.application = application;
    }

    /**
     * 根据name兼容获取资源
     *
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
     * custom properties and file together load
     *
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
                System.out.println(SysLog.compact("environment post processor -> " + name));
            }
            if (isSkip()) {
                System.out.println(SysLog.compact("skip " + getName() + " config.."));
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
                Resource resource = loader == null ? null : getResourceFromName(name);
                if (resource != null && resource.exists()) {
                    try {
                        List<PropertySource<?>> load = loader.load(name, resource);
                        PropertySource<?> propertySource = compositeSources(load, name);
                        if (propertySource != null) {
                            environment.getPropertySources().addLast(propertySource);
                            getLogger().info(SysLog.compact("the " + name.toLowerCase() + " parameter is SuccessFull replaced。"));
                            fileSourceName = propertySource.getName();
                        }
                    } catch (IOException e) {
                        throw new IllegalStateException("Failed to load custom configuration " + name, e);
                    }
                }
                if (Objects.nonNull(properties) && !properties.isEmpty()) {
                    String name2 = name;
                    if (fileSourceName != null) {
                        // override file properties
                        name2 += "--";
                        PropertiesPropertySource propertiesPropertySource = new PropertiesPropertySource(name2, properties);
                        propertySources.addBefore(fileSourceName, propertiesPropertySource);
                        getLogger().info(SysLog.compact("the " + name2.toLowerCase() + " parameter is SuccessFull replaced。"));
                    } else {
                        PropertiesPropertySource propertiesPropertySource = new PropertiesPropertySource(name2, properties);
                        propertySources.addLast(propertiesPropertySource);
                        getLogger().info(SysLog.compact("the " + name2.toLowerCase() + " parameter is SuccessFull replaced。"));
                    }

                }
            }
            handlerEnvironMent(environment, application);
        }
    }

    public Properties handlerDefaultAnnotationValues() {
        Easy4j.initExtProperties(configEnvironment, application);
        return new Properties(Easy4j.getExtProperties(configEnvironment));
    }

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

    protected static boolean isInjectionDisabled(ConfigurableEnvironment environment) {
        return environment.getProperty(SysConstant.DISABLED_ENV_INJECT, Boolean.class, false);
    }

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
            if (!configEnvironment.containsProperty("spring.cloud.nacos.config.enabled")) {
                String enabled = local.getProperty("spring.cloud.nacos.config.enabled");
                if (enabled != null) {
                    values.put("spring.cloud.nacos.config.enabled", enabled);
                }
            }
            values.remove(Easy4jThreads.ENABLE_PROPERTY);
            Map<String, Object> aliases = new LinkedHashMap<>(values);
            aliases.values().removeIf(value -> value.toString().contains("${"));
            new BootStrapSpecialVsResolve().handler(aliases, null);
            values.putAll(aliases);
            Set<String> inputSources = new HashSet<>();
            sources.forEach(source -> inputSources.add(source.getName()));
            sources.addLast(new BootstrapPropertySource(values, inputSources));
        }
    }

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
            // Keep the early source's position for the generated aliases and other modules' anchors.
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
            sources.addLast(early);
            throw failure;
        }
    }

    private static final class BootstrapPropertySource extends MapPropertySource {
        private final Set<String> inputSources;

        private BootstrapPropertySource(Map<String, Object> values, Set<String> inputSources) {
            super(FIRST_ENV_NAME, values);
            this.inputSources = Set.copyOf(inputSources);
        }
    }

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
                SysConstant.EASY4J_BOOT_ADMIN_SERVER_URL, SysConstant.DB_URL_STR_NEW,
                SysConstant.EASY4J_REDIS_ENABLE, SysConstant.EASY4J_REDIS_URL,
                SysConstant.EASY4J_REDIS_CONNECTION_TYPE, SysConstant.EASY4J_REDIS_SENTINEL_PASSWORD,
                SysConstant.SPRING_REDIS_PASSWORD)) {
            values.computeIfAbsent(key, name -> resolveBootstrapProperty(environment, placeholders, name));
        }
        return values;
    }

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
                classLoader.loadClass("io.github.lbkones.config.nacos.ScaNacosEnvironmentFirst");
                return true;
            } catch (Exception ignored) {

            }
            try {
                classLoader.loadClass("easy4j.module.boot.sca.Enable");
                return true;
            } catch (ClassNotFoundException e) {
                try {
                    classLoader.loadClass("easy4j.boot.gateway.Enable");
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
