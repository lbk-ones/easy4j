package io.github.lbkones.nacosdubbo3;

import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.alibaba.nacos.api.exception.NacosException;
import io.github.lbkones.base.resolve.BootStrapSpecialVsResolve;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import io.github.lbkones.base.starter.env.PropertySourceConverter;
import io.github.lbkones.configapi.ConfigCenterFactory;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.collection.SetUtil;
import io.github.lbkones.pure.io.ConfigFormatDetector;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ByteArrayResource;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * 管理一个 Spring 环境的全部 Data ID。按声明顺序维护原文快照，合并后一次替换，
 * 使跨文件占位符、简写派生键和删除回退同时生效。SDK 管理回调线程，
 * 所属环境在最后一个应用关闭时释放客户端，关闭后忽略延迟推送。
 */
@Slf4j
final class NacosConfigListener {

    private final ConfigurableEnvironment environment;
    private final String extension;
    private final Map<String, Map<String, Object>> documents = MapUtil.newLinkedHashMap();
    private MapPropertySource current;
    private boolean closed;

    /**
     * 为一组有序的配置文件创建监听器，不在构造阶段访问网络。
     *
     * @param environment 本次启动所属的环境
     * @param extension 无后缀文件的默认格式，默认 properties
     */
    NacosConfigListener(ConfigurableEnvironment environment, String extension) {
        this.environment = environment;
        this.extension = extension;
    }

    /**
     * 先登记文件次序，再通过同一次请求读取初始内容和注册监听。
     * 初始请求返回前已收到推送时，保留较新的推送结果。
     *
     * @param service 环境独占的配置客户端
     * @param dataId 不含分组参数的标识
     * @param group 配置分组
     * @param strict 是否拒绝缺失或空白的初始内容
     * @throws NacosException SDK 读取失败
     * @throws IllegalStateException 严格模式下初始内容为空
     */
    void load(ConfigService service, String dataId, String group, boolean strict) throws NacosException {
        String key = dataId + SP.AT + group;
        synchronized (this) {
            if (documents.containsKey(key)) {
                return;
            }
            documents.put(key, null);
        }
        String text = service.getConfigAndSignListener(dataId, group, 5000, new Listener() {
            /**
             * 使用 SDK 自有线程池。
             *
             * @return null 表示由 SDK 调度
             */
            @Override
            public Executor getExecutor() {
                return null;
            }

            /**
             * 处理该分组下的单文件完整快照，空白表示已删除。
             *
             * @param text 本次推送的文本
             */
            @Override
            public void receiveConfigInfo(String text) {
                update(key, dataId, group, text);
            }
        });
        synchronized (this) {
            if (documents.get(key) == null) {
                if (strict && StrUtil.isBlank(text)) {
                    throw new IllegalStateException("Nacos 配置为空：" + key);
                }
                documents.put(key, parse(dataId, text));
            }
        }
    }

    /**
     * 首次发布所有文件的合并结果，在所有文件就绪后才解析跨文件引用。
     */
    synchronized void initialize() {
        replace();
    }

    /**
     * 撤销此次订阅，阻止迟到回调重新安装已删除的属性源。
     */
    synchronized void close() {
        closed = true;
        documents.clear();
        if (current != null && environment.getPropertySources().get(current.getName()) == current) {
            environment.getPropertySources().remove(current.getName());
        }
    }

    /**
     * 更新一份文档，解析失败时沿用旧快照。锁外通知业务监听者，
     * 同一配置中心上的其他文件不必等待业务回调结束。
     *
     * @param key 文件与分组的组合标识
     * @param dataId 原始数据标识
     * @param group 配置分组
     * @param text 本次完整配置，空白表示删除
     */
    private void update(String key, String dataId, String group, String text) {
        Set<String> changed;
        synchronized (this) {
            if (closed) {
                return;
            }
            var previous = documents.get(key);
            try {
                documents.put(key, parse(dataId, text));
                if (current == null) {
                    return;
                }
                changed = replace();
            } catch (RuntimeException invalid) {
                documents.put(key, previous);
                log.warn("忽略无效的 Nacos 配置更新 {}，异常类型 {}", key, invalid.getClass().getSimpleName());
                return;
            }
        }
        if (!changed.isEmpty()
                && environment.getPropertySources().get(EnvironmentInit.CLIENT) instanceof EnvironmentResource<?> resource) {
            var event = new NacosConfigChangedEvent(dataId, group, changed);
            for (var context : resource.contexts()) {
                if (context.isActive()) {
                    try {
                        context.publishEvent(event);
                    } catch (RuntimeException failure) {
                        log.warn("Nacos 配置变更通知失败 {}，异常类型 {}", key, failure.getClass().getSimpleName());
                    }
                }
            }
        }
    }

    /**
     * 构造独立属性快照，优先级为本地配置、声明顺序靠前的远端文件、注解默认值。
     * 展开简写后保留显式原生键。先更新环境再通知已有按键订阅，避免回调读到旧值。
     *
     * @return 合并后新增、修改和删除的键
     */
    private Set<String> replace() {
        String name = EnvironmentInit.APP_CONFIG_FILE_NAME;
        Map<String, Object> raw = MapUtil.newLinkedHashMap();
        documents.values().forEach(document -> document.forEach(raw::putIfAbsent));
        MutablePropertySources sources = environment.getPropertySources();
        MutablePropertySources snapshot = new MutablePropertySources();
        sources.forEach(source -> {
            if (!ConfigurationPropertySources.isAttachedConfigurationPropertySource(source)) {
                snapshot.addLast(source);
            }
        });
        install(snapshot, new MapPropertySource(name, raw));
        var resolver = new PropertySourcesPropertyResolver(snapshot);
        Map<String, Object> values = MapUtil.newLinkedHashMap();
        raw.forEach((key, value) -> values.put(key, resolver.resolvePlaceholders(value.toString())));
        /*
         * Nacos 推送线程没有应用线程的环境绑定。旧的启动转换器可能读取其他分项，
         * 只在当前环境作用域内展开，防止同一进程的应用互相借用连接信息。
         */
        try (var ignored = Easy4j.useEnvironment(environment)) {
            Map<String, Object> mapped = MapUtil.newLinkedHashMap(values);
            new BootStrapSpecialVsResolve().handler(mapped, null);
            mapped.forEach(values::putIfAbsent);
        }
        Map<String, Object> previous = current == null ? Map.of() : current.getSource();
        Set<String> changed = SetUtil.newHashSet(previous.keySet());
        changed.addAll(values.keySet());
        changed.removeIf(key -> Objects.equals(previous.get(key), values.get(key)));
        MapPropertySource next = new MapPropertySource(name, values);
        install(snapshot, next);
        Map<String, String> effective = MapUtil.newLinkedHashMap();
        for (String key : changed) {
            String value = resolver.getProperty(key);
            if (value != null) {
                effective.put(key, value);
            }
        }
        install(sources, next);
        current = next;
        ConfigCenterFactory.replace(environment, changed, effective);
        return changed;
    }

    /**
     * 为预演快照与运行环境使用相同的优先级，后续替换不改变文件位置。
     *
     * @param sources 待更新的属性源集合
     * @param next 完整远端快照
     */
    private void install(MutablePropertySources sources, MapPropertySource next) {
        if (sources.contains(next.getName())) {
            sources.replace(next.getName(), next);
        } else if (sources.contains(Easy4j.EJ_SYS_ANNOTATION_PROPERTIES)) {
            sources.addBefore(Easy4j.EJ_SYS_ANNOTATION_PROPERTIES, next);
        } else {
            sources.addLast(next);
        }
    }

    /**
     * 文件名后缀优先。无标准后缀时兼容配置格式声明和历史无后缀的嵌套 YAML。
     *
     * @param dataId 数据标识，用于判断文件后缀
     * @param text 非空的完整配置文本
     * @return 字符串键映射，多文档 YAML 中同名键以后一个文档为准
     * @throws IllegalStateException 配置无法读取
     */
    private Map<String, Object> parse(String dataId, String text) {
        Map<String, Object> raw = MapUtil.newLinkedHashMap();
        if (StrUtil.isBlank(text)) {
            return raw;
        }
        boolean yaml = dataId.endsWith(SP.YML_SUFFIX) || dataId.endsWith(SP.YAML_SUFFIX);
        if (!yaml && !dataId.endsWith(SP.PROPERTIES_SUFFIX)) {
            yaml = "yaml".equalsIgnoreCase(extension) || "yml".equalsIgnoreCase(extension)
                    || "yml".equals(ConfigFormatDetector.detect(text));
        }
        try {
            if (yaml) {
                var resource = new ByteArrayResource(text.getBytes(StandardCharsets.UTF_8));
                for (var document : new YamlPropertySourceLoader().load(dataId, resource)) {
                    raw.putAll(PropertySourceConverter.toMap(document));
                }
            } else {
                Properties properties = new Properties();
                properties.load(new StringReader(text));
                properties.forEach((key, value) -> raw.put(key.toString(), value));
            }
        } catch (IOException failure) {
            throw new IllegalStateException("无法解析 Nacos 配置 " + dataId, failure);
        }
        return raw;
    }
}
