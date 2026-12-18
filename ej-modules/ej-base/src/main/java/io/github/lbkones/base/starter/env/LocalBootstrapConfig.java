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
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigData;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.config.ConfigDataEnvironmentUpdateListener;
import org.springframework.boot.context.config.ConfigDataLoader;
import org.springframework.boot.context.config.ConfigDataLoaderContext;
import org.springframework.boot.context.config.ConfigDataLocation;
import org.springframework.boot.context.config.ConfigDataLocationResolver;
import org.springframework.boot.context.config.ConfigDataLocationResolverContext;
import org.springframework.boot.context.config.ConfigDataResource;
import org.springframework.boot.context.config.StandardConfigDataResource;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.util.PlaceholderResolutionException;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Runs the local Config Data phase in isolation before Easy4j configures remote imports.
 */
public class LocalBootstrapConfig implements ConfigDataLocationResolver<LocalBootstrapConfig.RemoteLocation>, Ordered {
    private static final Pattern SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]+:");

    /**
     * 在环境副本中执行 Boot Config Data，提前解析本地文件和 Profile。
     *
     * @param original 作为复制起点的正式环境
     * @param application 本轮启动的 Spring 应用实例
     * @return 载入本地配置后的独立环境副本
     */
    static ConfigurableEnvironment load(ConfigurableEnvironment original, SpringApplication application) {
        ConfigurableEnvironment copy = copyOf(original, source -> true);
        DefaultBootstrapContext bootstrap = new DefaultBootstrapContext();
        // 为本地引导阶段注册标记，使远端位置暂时使用占位资源。
        bootstrap.register(LocalBootstrapConfig.class, context -> new LocalBootstrapConfig());
        FirstConfigFile firstConfigFile = new FirstConfigFile();
        ConfigDataEnvironmentPostProcessor.applyTo(copy, new DefaultResourceLoader(application.getClassLoader()),
                bootstrap, application.getAdditionalProfiles(), firstConfigFile);
        if (!AbstractEasy4jEnvironment.isInjectionDisabled(copy)
                && "true".equals(copy.getProperty(SysConstant.EASY4J_ENV_DEBUG))) {
            firstConfigFile.print(copy);
        }
        return copy;
    }

    private static final class FirstConfigFile implements ConfigDataEnvironmentUpdateListener {
        private final Map<PropertySource<?>, Integer> loadOrder = new IdentityHashMap<>();
        private int firstFileIndex = Integer.MAX_VALUE;
        private Resource firstFile;

        @Override
        public ConfigData.Options onConfigDataOptions(ConfigData configData, PropertySource<?> propertySource,
                ConfigData.Options options) {
            // 读取顺序不同于属性源最终加入环境的优先级顺序。
            loadOrder.putIfAbsent(propertySource, loadOrder.size());
            return options;
        }

        @Override
        public void onPropertySourceAdded(PropertySource<?> propertySource, ConfigDataLocation location,
                ConfigDataResource resource) {
            int index = loadOrder.getOrDefault(propertySource, Integer.MAX_VALUE);
            if (resource instanceof StandardConfigDataResource configFile && index < firstFileIndex) {
                firstFileIndex = index;
                firstFile = configFile.getResource();
            }
        }

        private void print(ConfigurableEnvironment local) {
            if (firstFile == null) {
                return;
            }
            byte[] content;
            try {
                content = resolveLocalPlaceholders(firstFile.getContentAsByteArray(), local);
            } catch (IOException e) {
                System.out.println(LogUtil.compact("could not read initial config file " + firstFile.getDescription()
                        + ": " + e.getMessage()));
                return;
            }
            var output = System.out;
            synchronized (output) {
                output.println(LogUtil.compact("initial config file -> " + firstFile.getDescription()));
                output.writeBytes(content);
                if (content.length > 0 && content[content.length - 1] != '\n') {
                    output.println();
                }
                output.flush();
            }
        }

        private byte[] resolveLocalPlaceholders(byte[] content, ConfigurableEnvironment local) {
            String original = decodeConfig(content);
            try {
                String resolved = local.resolvePlaceholders(original);
                return original.equals(resolved) ? content : resolved.getBytes(StandardCharsets.UTF_8);
            } catch (PlaceholderResolutionException e) {
                System.out.println(LogUtil.compact("could not resolve initial config placeholder " + e.getPlaceholder()));
                return content;
            }
        }

        private static String decodeConfig(byte[] content) {
            ByteBuffer bytes = ByteBuffer.wrap(content);
            if (bytes.remaining() >= Character.BYTES) {
                char mark = bytes.getChar(0);
                if (mark == '\uFEFF' || mark == '\uFFFE') {
                    return StandardCharsets.UTF_16.decode(bytes).toString();
                }
            }
            try {
                return StandardCharsets.UTF_8.newDecoder().decode(bytes).toString();
            } catch (CharacterCodingException e) {
                return new String(content, StandardCharsets.ISO_8859_1);
            }
        }
    }

    /**
     * 在未指定完整配置位置时，补充应用 JAR 同级目录和 config 子目录。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param application 本轮启动的 Spring 应用实例
     */
    static void useArchiveDirectory(ConfigurableEnvironment environment, SpringApplication application) {
        Binder binder = Binder.get(environment);
        if (binder.bind("spring.config.location", String[].class).isBound()) {
            return;
        }
        Path directory = archiveDirectory(application);
        if (directory == null || directory.equals(Path.of("").toAbsolutePath().normalize())) {
            return;
        }
        String key = "spring.config.additional-location";
        List<String> locations = new ArrayList<>();
        locations.add("optional:" + directory.toUri() + ";optional:" + directory.resolve("config").toUri()
                .toString().replaceAll("/+$", "") + "/");
        // 归档同级目录作为默认补充位置，用户显式追加的位置排在后面。
        locations.addAll(binder.bind(key, Bindable.listOf(String.class)).orElse(List.of()));
        environment.getPropertySources().addFirst(new MapPropertySource(
                "easy4j-archive-config-locations", Map.of(key, locations)));
    }

    /**
     * 从主类的来源地址提取应用 JAR 所在目录，兼容 Boot 嵌套 JAR。
     *
     * @param application 本轮启动的 Spring 应用实例
     * @return 归档所在目录；从类目录或未知来源运行时返回 {@code null}
     */
    private static Path archiveDirectory(SpringApplication application) {
        Class<?> main = Easy4j.mainApplicationClass(application);
        if (main == null) {
            return null;
        }
        CodeSource source = main.getProtectionDomain().getCodeSource();
        if (source == null || source.getLocation() == null) {
            return null;
        }
        String location = source.getLocation().toExternalForm();
        if (location.startsWith("jar:nested:")) {
            int separator = location.indexOf("/!");
            if (separator < 0) {
                return null;
            }
            location = "file:" + location.substring("jar:nested:".length(), separator);
        }
        if (location.startsWith("file:") && location.endsWith(".jar")) {
            return Path.of(URI.create(location)).toAbsolutePath().normalize().getParent();
        }
        return null;
    }

    /**
     * 复制环境的有序属性源、转换服务与 Profile，便于在独立环境中解析。
     *
     * @param original 作为复制起点的正式环境
     * @param include 判断属性源是否需要复制的条件
     * @return 按筛选条件创建的环境副本
     */
    static ConfigurableEnvironment copyOf(ConfigurableEnvironment original, Predicate<PropertySource<?>> include) {
        ConfigurableEnvironment copy = new StandardEnvironment();
        MutablePropertySources sources = copy.getPropertySources();
        List<String> defaultNames = sources.stream().map(PropertySource::getName).toList();
        defaultNames.forEach(sources::remove);
        for (PropertySource<?> source : original.getPropertySources()) {
            // Boot 聚合源仍引用原环境。复制实际属性源，让副本独立解析。
            if (!ConfigurationPropertySources.isAttachedConfigurationPropertySource(source) && include.test(source)) {
                sources.addLast(source);
            }
        }
        copy.setConversionService(original.getConversionService());
        copy.setActiveProfiles(original.getActiveProfiles());
        copy.setDefaultProfiles(original.getDefaultProfiles());

        return copy;
    }

    /**
     * 声明本地引导解析器的顺序，使远端导入先被引导占位逻辑识别。
     *
     * @return 最高优先级的排序值
     */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /**
     * 判断当前是否处于本地引导阶段，以及该位置是否需要延迟到正式阶段处理。
     *
     * @param context 用于判断是否处于本地引导阶段的解析上下文
     * @param location 待解析的 Config Data 位置
     * @return 本解析器应接管该远端位置时返回 {@code true}
     */
    @Override
    public boolean isResolvable(ConfigDataLocationResolverContext context, ConfigDataLocation location) {
        if (!context.getBootstrapContext().isRegistered(LocalBootstrapConfig.class)) {
            return false;
        }
        String value = location.getValue();
        return SCHEME.matcher(value).find()
                && !location.hasPrefix("file:")
                && !location.hasPrefix("classpath:")
                && !location.hasPrefix("classpath*:")
                && !location.hasPrefix("configtree:");
    }

    /**
     * 为远端位置创建引导用的资源占位，实际远端加载随后执行。
     *
     * @param context Spring Boot 传入的配置位置解析上下文
     * @param location 待解析的 Config Data 位置
     * @return 只包含当前远端占位资源的列表
     */
    @Override
    public List<RemoteLocation> resolve(ConfigDataLocationResolverContext context, ConfigDataLocation location) {
        return List.of(new RemoteLocation(location));
    }

    public static final class RemoteLocation extends ConfigDataResource {
        private final ConfigDataLocation location;

        /**
         * 保存引导阶段识别出的远端位置及其可选标志。
         *
         * @param location 待解析的 Config Data 位置
         */
        private RemoteLocation(ConfigDataLocation location) {
            super(location.isOptional());
            this.location = location;
        }

        /**
         * 按底层配置位置比较两个引导占位资源。
         *
         * @param other 与当前引导资源比较的对象
         * @return 底层配置位置相同时返回 {@code true}
         */
        @Override
        public boolean equals(Object other) {
            return other instanceof RemoteLocation remote && location.equals(remote.location);
        }

        /**
         * 为引导占位资源计算与位置相对应的哈希值。
         *
         * @return 来源位置的哈希值
         */
        @Override
        public int hashCode() {
            return location.hashCode();
        }
    }

    public static final class Loader implements ConfigDataLoader<RemoteLocation> {
        /**
         * 为远端占位资源提供空配置，使本地引导阶段可以继续执行。
         *
         * @param context Spring Boot 传入的 Config Data 加载上下文
         * @param resource 代表延迟加载远端位置的占位资源
         * @return 不包含属性的 Config Data
         */
        @Override
        public ConfigData load(ConfigDataLoaderContext context, RemoteLocation resource) {
            return ConfigData.EMPTY;
        }
    }
}
