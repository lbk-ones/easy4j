package io.github.lbkones.base.properties;

import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.text.StrUtil;
import lombok.Getter;
import lombok.Setter;

import java.util.Map;

/**
 * 绑定 easy4j.storage。配置在启动时按名称解析，未配置存储时不创建客户端和元数据表。
 * 地址可能包含凭据，不生成输出字段内容的 toString 方法。
 */
@Getter
@Setter
public class StorageProperties {

    /**
     * 单实例简写，等价于 locations.default。
     */
    private String url;

    /**
     * 多实例连接简写，键是持久化的存储名称。
     */
    private Map<String, String> locations = MapUtil.newLinkedHashMap();

    /**
     * 结构化实例配置，与简写共享名称空间。
     */
    private Map<String, Store> stores = MapUtil.newLinkedHashMap();

    /**
     * 多实例的默认存储名。只有一个实例时自动使用它。
     */
    private String defaultStore;

    /**
     * 有主库时启用托管文件和固定地址。关闭后仍可直接操作命名存储。
     */
    private boolean metadataEnabled = true;

    /**
     * 云端固定地址每次兑换的临时签名有效期，单位秒。
     */
    private int redirectSeconds = 300;

    /**
     * 判断应用是否配置了至少一个命名存储，不解析凭据或触发网络访问。
     *
     * @return 单实例简写、命名简写和完整配置任一存在时为真
     */
    public boolean configured() {
        return StrUtil.isNotBlank(url) || !locations.isEmpty() || !stores.isEmpty();
    }

    /**
     * 文件提供方。云厂商使用各自的 S3 兼容端点，NFS 使用系统挂载目录。
     */
    public enum Type {
        LOCAL, NFS, S3, MINIO, ALIYUN_OSS, TENCENT_COS, QINIU, UNICOM_OSS, KS3
    }

    /**
     * 单个存储实例的启动参数。目录和桶一经用于持久化文件，应保持与名称的映射不变。
     */
    @Getter
    @Setter
    public static class Store {
        private Type type;
        private String root;
        private String endpoint;
        private String bucket;
        private String region;
        private String accessKey;
        private String secretKey;
        private String sessionToken;
        private Boolean virtualHost;
        private boolean listV1;
    }
}
