package io.github.lbkones.storage;

import io.github.lbkones.base.properties.StorageProperties;
import io.github.lbkones.base.properties.StorageProperties.Store;
import io.github.lbkones.base.properties.StorageProperties.Type;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.net.HttpUtil;
import io.github.lbkones.pure.text.StrUtil;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 管理单实例或多实例存储。启动时按名称创建后端，运行期只读并允许并发调用。
 * Spring 装配时由容器负责关闭，手工创建时需在所有读写结束后关闭管理器。
 */
public final class StorageManager implements AutoCloseable {
    private final Map<String, StorageBackend> backends = MapUtil.newLinkedHashMap();
    private final String defaultStore;
    private volatile boolean closed;

    /**
     * 合并单实例简写、命名简写和完整配置。多个实例必须明确默认存储，防止顺序影响数据归属。
     *
     * @param settings 已绑定的存储配置，不能为空
     * @throws IOException 创建根目录或初始化存储失败，已创建的实例会被关闭
     */
    public StorageManager(StorageProperties settings) throws IOException {
        CheckUtils.notNull(settings, "storage");
        Map<String, Store> stores = MapUtil.newLinkedHashMap();
        if (StrUtil.isNotBlank(settings.getUrl())) stores.put("default", parse(settings.getUrl()));
        settings.getLocations().forEach((name, spec) ->
                CheckUtils.checkTrue(stores.putIfAbsent(name, parse(spec)) != null, "存储实例名重复"));
        settings.getStores().forEach((name, store) ->
                CheckUtils.checkTrue(stores.putIfAbsent(name, store) != null, "存储实例名重复"));
        defaultStore = StrUtil.blankToDefault(settings.getDefaultStore(),
                stores.size() == 1 ? stores.keySet().iterator().next() : "default");
        CheckUtils.checkTrue(!stores.containsKey(defaultStore), "请配置有效的 easy4j.storage.default-store");
        StorageChecks.expiry(settings.getRedirectSeconds());
        try {
            for (var entry : stores.entrySet()) {
                String name = entry.getKey();
                var store = entry.getValue();
                CheckUtils.checkTrue(name == null || !name.matches("[a-zA-Z0-9_-]{1,64}")
                        || store == null || store.getType() == null, "存储名称或类型不合法");
                StorageBackend backend = switch (store.getType()) {
                    case LOCAL, NFS -> new DirectoryStorage(store.getType(), store.getRoot());
                    default -> new S3Storage(store);
                };
                backends.put(name, backend);
            }
        } catch (IOException | RuntimeException failure) {
            try {
                close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * 解析“类型:目录”或“类型:HTTP端点/桶?region=区域@访问键:密钥”。
     * 先分离类型再按项目连接规则读取凭据，保留密钥内的冒号与 @。
     *
     * @param spec 单条连接简写，未配置区域时由 SDK 判断
     * @return 仅在构造阶段使用的实例参数
     */
    private static Store parse(String spec) {
        CheckUtils.checkTrue(StrUtil.isBlank(spec) || spec.indexOf(':') <= 0, "存储简写需要类型和地址");
        int colon = spec.indexOf(':');
        String kind = spec.substring(0, colon).toUpperCase(Locale.ROOT).replace('-', '_');
        var store = new Store();
        store.setType(switch (kind) {
            case "OSS", "ALIYUN" -> Type.ALIYUN_OSS;
            case "COS", "TENCENT" -> Type.TENCENT_COS;
            case "UNICOM" -> Type.UNICOM_OSS;
            case "K3S" -> Type.KS3;
            default -> Type.valueOf(kind);
        });
        String location = spec.substring(colon + 1);
        if (store.getType() == Type.LOCAL || store.getType() == Type.NFS) {
            store.setRoot(location);
            return store;
        }
        var connection = ConnectionString.parse(location);
        CheckUtils.checkTrue(StrUtil.isBlank(connection.url()), "缺少对象存储地址");
        var uri = URI.create(connection.url());
        CheckUtils.checkTrue(uri.getHost() == null || uri.getFragment() != null
                || !uri.getPath().matches("/[^/]+/?"), "端点后必须指定单个桶名");
        store.setEndpoint(uri.getScheme() + "://" + uri.getRawAuthority());
        store.setBucket(uri.getPath().substring(1).replace("/", ""));
        store.setAccessKey(connection.username());
        store.setSecretKey(connection.password());
        if (uri.getRawQuery() != null) {
            var options = HttpUtil.decodeParamMap(uri.getRawQuery(), StandardCharsets.UTF_8);
            CheckUtils.checkTrue(!Set.of("region", "style", "list").containsAll(options.keySet()),
                    "存储简写仅支持 region、style 和 list");
            store.setRegion(options.get("region"));
            if (options.containsKey("style")) {
                store.setVirtualHost(switch (options.get("style")) {
                    case "virtual" -> true;
                    case "path" -> false;
                    default -> throw new IllegalArgumentException("style 只支持 virtual 或 path");
                });
            }
            String list = options.getOrDefault("list", "v2");
            CheckUtils.checkTrue(!Set.of("v1", "v2").contains(list), "list 只支持 v1 或 v2");
            store.setListV1("v1".equals(list));
        }
        return store;
    }

    /**
     * 返回托管上传未明确指定实例时采用的名称。
     *
     * @return 默认存储实例名
     */
    public String defaultStore() {
        return defaultStore;
    }

    /**
     * 列出实例名，不暴露连接串。
     *
     * @return 只读名称集合
     */
    public Set<String> names() {
        return Collections.unmodifiableSet(backends.keySet());
    }

    /**
     * 按名称选择实例。不存在的名称不能退回默认实例，以免跨桶读写。
     *
     * @param name 传空使用默认实例
     * @return 由管理器持有的共享实例，调用方无需关闭
     * @throws IllegalStateException 管理器已关闭
     */
    public StorageBackend store(String name) {
        if (closed) throw new IllegalStateException("存储管理器已关闭");
        var backend = backends.get(StrUtil.blankToDefault(name, defaultStore));
        CheckUtils.notNullMsg(backend, "找不到指定的存储实例");
        return backend;
    }

    /**
     * 同实例复用后端复制，不同实例使用流传输。移动时仅在目标写入成功后删除来源。
     * 调用方须保证传输期间没有其他写入者修改来源对象，并避免将不同域名映射到同一桶键。
     *
     * @param sourceStore 源实例名，空取默认实例
     * @param sourceKey 源对象键
     * @param targetStore 目标实例名，空取默认实例
     * @param targetKey 目标对象键，已存在时覆盖
     * @param move 是否在复制成功后删除源对象
     * @throws IOException 传输或删除失败，删除失败时目标对象保留
     */
    public void transfer(String sourceStore, String sourceKey, String targetStore, String targetKey, boolean move)
            throws IOException {
        var source = store(sourceStore);
        var target = store(targetStore);
        if (source == target) {
            source.copy(sourceKey, targetKey);
        } else {
            /*
             * 配置名称不同仍可能引用同一个物理对象。在打开来源流和覆盖目标之前拦截，
             * 避免复制后删除来源时把目标一并删除。
             */
            if (source instanceof DirectoryStorage from && target instanceof DirectoryStorage to) {
                from.checkTarget(sourceKey, to, targetKey);
            } else if (source instanceof S3Storage from && target instanceof S3Storage to) {
                CheckUtils.checkTrue(from.sameBucket(to) && sourceKey != null && sourceKey.equals(targetKey),
                        "来源与目标必须不同");
            }
            var object = source.stat(sourceKey).orElseThrow(() -> new FileNotFoundException("来源文件不存在"));
            try (var data = source.open(sourceKey)) {
                target.put(targetKey, data, object.size(), object.contentType());
            }
        }
        if (move) source.delete(sourceKey);
    }

    /**
     * 逐个关闭当前管理器持有的客户端。重复关闭无副作用，多个关闭失败时保留全部异常。
     *
     * @throws IOException 某个客户端未能正常关闭
     */
    @Override
    public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        IOException failure = null;
        for (var backend : backends.values()) {
            try {
                backend.close();
            } catch (IOException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        if (failure != null) throw failure;
    }
}
