package io.github.lbkones.storage;

import io.github.lbkones.base.properties.StorageProperties.Store;
import io.github.lbkones.base.properties.StorageProperties.Type;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.text.StrUtil;
import io.minio.CopyObjectArgs;
import io.minio.CopySource;
import io.minio.GetObjectArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.ListObjectsArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.credentials.StaticProvider;
import io.minio.errors.ErrorResponseException;
import io.minio.http.Method;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.List;
import java.util.Optional;

/**
 * 通过 S3 兼容接口管理单个桶。每个实例独享可并发复用的客户端，不自动建桶或修改 ACL。
 * 访问地址、区域、寻址风格和列表版本按实例选择，容器关闭时释放客户端。
 */
final class S3Storage implements StorageBackend {
    private final Type type;
    private static final int STREAM_PART_BYTES = 8 * 1024 * 1024;
    private final URI endpoint;
    private final String bucket;
    private final MinioClient client;
    private final boolean listV1;

    /**
     * 解析独立凭据或端点简写。初始化不发送网络请求，固定区域可免去查桶区域的权限。
     *
     * @param store 单个云存储配置，要求端点、桶名和访问凭据
     */
    S3Storage(Store store) {
        type = store.getType();
        bucket = store.getBucket();
        listV1 = store.isListV1();
        var connection = ConnectionString.parse(store.getEndpoint())
                .withDefaults(store.getAccessKey(), store.getSecretKey());
        CheckUtils.checkTrue(StrUtil.isBlank(bucket) || StrUtil.isBlank(connection.url())
                        || StrUtil.isBlank(connection.username()) || StrUtil.isBlank(connection.password()),
                "对象存储需要 endpoint、bucket、accessKey 和 secretKey");
        endpoint = URI.create(connection.url());
        CheckUtils.checkTrue(!("https".equals(endpoint.getScheme()) || "http".equals(endpoint.getScheme()))
                        || endpoint.getHost() == null || endpoint.getRawQuery() != null || endpoint.getFragment() != null
                        || !("".equals(endpoint.getPath()) || "/".equals(endpoint.getPath())),
                "对象存储端点须为不带桶名和查询参数的 HTTP(S) 地址");
        var provider = new StaticProvider(connection.username(), connection.password(), store.getSessionToken());
        var builder = MinioClient.builder().endpoint(connection.url()).credentialsProvider(provider);
        if (StrUtil.isNotBlank(store.getRegion())) {
            builder.region(store.getRegion());
        }
        client = builder.build();
        /*
         * OSS 要求虚拟主机风格，私有部署通常使用路径风格。S3 未指定时保留 SDK 对 AWS 的判断。
         */
        Boolean virtualHost = store.getVirtualHost();
        if (virtualHost == null) {
            virtualHost = switch (type) {
                case ALIYUN_OSS, TENCENT_COS, KS3 -> Boolean.TRUE;
                case MINIO, QINIU, UNICOM_OSS -> Boolean.FALSE;
                default -> null;
            };
        }
        if (Boolean.TRUE.equals(virtualHost)) client.enableVirtualStyleEndpoint();
        if (Boolean.FALSE.equals(virtualHost)) client.disableVirtualStyleEndpoint();
    }

    /**
     * 返回配置中的产品类型。
     *
     * @return 云存储提供方
     */
    @Override
    public Type type() {
        return type;
    }

    /**
     * 仅将服务端明确的对象缺失转换为文件不存在。保留签名、配额和传输异常作为原始原因。
     *
     * @param failure 客户端抛出的异常
     * @return 不包含连接串的存储异常
     */
    private IOException failure(Exception failure) {
        if (failure instanceof ErrorResponseException error && error.errorResponse() != null
                && "NoSuchKey".equals(error.errorResponse().code())) {
            var missing = new FileNotFoundException("存储对象不存在");
            missing.initCause(failure);
            return missing;
        }
        return new IOException(type + " 对象存储请求失败", failure);
    }

    /**
     * 已知长度由 SDK 选择分片大小，未知长度每片 8 MiB，传输失败由 SDK 负责清理分片。
     *
     * @param key 桶内对象键
     * @param data 调用方持有的输入流
     * @param size 上传字节数，传 -1 时按块读至末尾
     * @param contentType 媒体类型，未提供时为二进制
     * @throws IOException 读取或上传失败
     */
    @Override
    public void put(String key, InputStream data, long size, String contentType) throws IOException {
        StorageChecks.key(key);
        CheckUtils.notNull(data, "data");
        CheckUtils.checkTrue(size < -1, "未知长度使用 -1");
        try {
            client.putObject(PutObjectArgs.builder().bucket(bucket).object(key)
                    .contentType(StrUtil.blankToDefault(contentType, "application/octet-stream"))
                    .stream(size < 0 ? data : new RangeInputStream(data, size), size, size < 0 ? STREAM_PART_BYTES : -1)
                    .build());
        } catch (Exception e) {
            throw failure(e);
        }
    }

    /**
     * 直接使用服务端 Range 读取，调用方关闭响应流后归还连接。
     *
     * @param key 对象键
     * @param offset 起始字节
     * @param length 字节长度，-1 表示读至末尾
     * @return 独占本次下载的输入流
     * @throws IOException 对象不存在或读取失败
     */
    @Override
    public InputStream open(String key, long offset, long length) throws IOException {
        StorageChecks.key(key);
        StorageChecks.range(offset, length);
        var builder = GetObjectArgs.builder().bucket(bucket).object(key);
        if (offset > 0 || length > 0) builder.offset(offset);
        if (length > 0) builder.length(length);
        try {
            return client.getObject(builder.build());
        } catch (Exception e) {
            throw failure(e);
        }
    }

    /**
     * 使用 HEAD 获取远程元信息，拒绝将鉴权失败降级为不存在。
     *
     * @param key 对象键
     * @return 对象不存在时为空
     * @throws IOException 远程查询失败
     */
    @Override
    public Optional<StorageObject> stat(String key) throws IOException {
        StorageChecks.key(key);
        try {
            var info = client.statObject(StatObjectArgs.builder().bucket(bucket).object(key).build());
            return Optional.of(new StorageObject(key, info.size(), info.lastModified().toInstant(),
                    info.contentType(), info.etag()));
        } catch (Exception e) {
            var cause = failure(e);
            if (cause instanceof FileNotFoundException) return Optional.empty();
            throw cause;
        }
    }

    /**
     * 列出前缀下的一页对象，不下载对象正文。V1 使用 marker，V2 使用 startAfter。
     *
     * @param prefix 键前缀，空表示全部
     * @param after 上页末键，首页为空
     * @param limit 每页 1 至 1000 条
     * @return 按服务端顺序返回的文件快照
     * @throws IOException 列表请求失败
     */
    @Override
    public List<StorageObject> list(String prefix, String after, int limit) throws IOException {
        StorageChecks.page(limit);
        var builder = ListObjectsArgs.builder().bucket(bucket).recursive(true).maxKeys(limit)
                .useApiVersion1(listV1);
        if (StrUtil.isNotEmpty(prefix)) builder.prefix(prefix);
        if (StrUtil.isNotEmpty(after)) {
            if (listV1) builder.marker(after);
            else builder.startAfter(after);
        }
        var result = ListTs.<StorageObject>mutableListOf();
        try {
            for (var entry : client.listObjects(builder.build())) {
                var item = entry.get();
                if (item.isDir() || item.objectName().endsWith("/")) continue;
                result.add(new StorageObject(item.objectName(), item.size(),
                        item.lastModified() == null ? null : item.lastModified().toInstant(), null, item.etag()));
                if (result.size() == limit) break;
            }
        } catch (Exception e) {
            throw failure(e);
        }
        return List.copyOf(result);
    }

    /**
     * 调用同桶服务端复制，避免内容绕行应用进程。
     *
     * @param from 源对象键
     * @param to 不同的目标键
     * @throws IOException 服务端复制失败
     */
    @Override
    public void copy(String from, String to) throws IOException {
        StorageChecks.key(from);
        StorageChecks.key(to);
        CheckUtils.checkTrue(from.equals(to), "来源与目标必须不同");
        try {
            client.copyObject(CopyObjectArgs.builder().bucket(bucket).object(to)
                    .source(CopySource.builder().bucket(bucket).object(from).build()).build());
        } catch (Exception e) {
            throw failure(e);
        }
    }

    /**
     * 删除当前对象，版本控制和历史版本回收遵循桶策略。
     *
     * @param key 对象键
     * @throws IOException 删除请求失败
     */
    @Override
    public void delete(String key) throws IOException {
        StorageChecks.key(key);
        try {
            client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(key).build());
        } catch (Exception e) {
            throw failure(e);
        }
    }

    /**
     * 忽略凭据和寻址风格，识别相同端点和桶。默认端口的显式写法和省略写法视为一处。
     *
     * @param other 当前传输的目标实例
     * @return 是否指向同一主机、端口和桶
     */
    boolean sameBucket(S3Storage other) {
        return bucket.equals(other.bucket) && endpoint.getHost().equalsIgnoreCase(other.endpoint.getHost())
                && (endpoint.getPort() == other.endpoint.getPort()
                || defaultPort(endpoint) && defaultPort(other.endpoint));
    }

    /**
     * 同一服务经标准 HTTP、HTTPS 入口访问时可能共享桶，移动同名对象时保守拒绝。
     *
     * @param address 已通过协议和主机校验的端点
     * @return 是否使用协议的默认端口或省略端口
     */
    private static boolean defaultPort(URI address) {
        return address.getPort() == -1 || address.getPort() == ("https".equals(address.getScheme()) ? 443 : 80);
    }

    /**
     * 生成限时 PUT 地址，签名仅允许向这个键上传。
     *
     * @param key 目标键
     * @param seconds 有效期秒数，最多七天
     * @return 临时签名 URI
     * @throws IOException 签名失败
     */
    @Override
    public Optional<URI> uploadUrl(String key, int seconds) throws IOException {
        return sign(Method.PUT, key, seconds);
    }

    /**
     * 生成限时 GET 地址，不改变桶访问策略。
     *
     * @param key 对象键
     * @param seconds 有效期秒数，最多七天
     * @return 临时签名 URI
     * @throws IOException 签名失败
     */
    @Override
    public Optional<URI> downloadUrl(String key, int seconds) throws IOException {
        return sign(Method.GET, key, seconds);
    }

    /**
     * 统一校验键和授权时限，不为未开放的 HTTP 操作生成签名。
     *
     * @param method 已选定的 GET 或 PUT 请求方法
     * @param key 桶内对象键
     * @param seconds 有效期秒数
     * @return 限时签名地址
     * @throws IOException 签名失败
     */
    private Optional<URI> sign(Method method, String key, int seconds) throws IOException {
        StorageChecks.key(key);
        StorageChecks.expiry(seconds);
        try {
            return Optional.of(URI.create(client.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(method).bucket(bucket).object(key).expiry(seconds).build())));
        } catch (Exception e) {
            throw failure(e);
        }
    }

    /**
     * 关闭本实例独占的客户端。
     *
     * @throws IOException 资源释放失败
     */
    @Override
    public void close() throws IOException {
        try {
            client.close();
        } catch (Exception e) {
            throw failure(e);
        }
    }
}
