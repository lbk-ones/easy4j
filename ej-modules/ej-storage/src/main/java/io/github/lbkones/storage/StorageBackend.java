package io.github.lbkones.storage;

import io.github.lbkones.base.properties.StorageProperties.Type;
import io.github.lbkones.common.header.CheckUtils;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

/**
 * 一个命名实例对应一个隔离的根目录或已存在的桶。实现须线程安全，由 StorageManager 统一关闭。
 * 直接操作对象不登记托管文件元信息。键为相对路径，使用斜线分隔，不得包含上级目录。
 */
public interface StorageBackend extends AutoCloseable {

    /**
     * 返回此实例的存储类型。
     *
     * @return 配置的提供方
     */
    Type type();

    /**
     * 新建或完整覆盖对象。流由调用方持有，失败时不发布部分内容。
     *
     * @param key 对象键
     * @param data 输入流，指定长度时须提供至少 size 个字节
     * @param size 要读取的字节数，允许为零，传 -1 时读至末尾并自动分片上传
     * @param contentType 媒体类型，可为空
     * @throws IOException 数据不足或存储写入失败
     */
    void put(String key, InputStream data, long size, String contentType) throws IOException;

    /**
     * 打开完整对象，调用方必须关闭返回的流。
     *
     * @param key 对象键
     * @return 从头读取的输入流
     * @throws IOException 对象不存在或读取失败
     */
    default InputStream open(String key) throws IOException {
        return open(key, 0, -1);
    }

    /**
     * 按范围打开对象，不足指定长度时在文件结尾结束。
     *
     * @param key 对象键
     * @param offset 起始偏移，字节，从零开始
     * @param length 正数字节数，-1 表示读至末尾
     * @return 由调用方关闭的输入流
     * @throws IOException 对象不存在、范围不可读或读取失败
     */
    InputStream open(String key, long offset, long length) throws IOException;

    /**
     * 查询对象属性。仅对象不存在时返回空，鉴权或网络失败不视为不存在。
     *
     * @param key 对象键
     * @return 可选对象属性
     * @throws IOException 属性查询失败
     */
    Optional<StorageObject> stat(String key) throws IOException;

    /**
     * 检查对象是否存在。
     *
     * @param key 对象键
     * @return 对象存在时为真
     * @throws IOException 属性查询失败
     */
    default boolean exists(String key) throws IOException {
        return stat(key).isPresent();
    }

    /**
     * 按键顺序列出一页对象，可用最后一个键继续翻页。
     *
     * @param prefix 键前缀，可为空
     * @param after 排他的上一页最后一个键，首页传空
     * @param limit 最大条数，1 至 1000
     * @return 对象快照，不包含目录
     * @throws IOException 枚举失败
     */
    List<StorageObject> list(String prefix, String after, int limit) throws IOException;

    /**
     * 将对象复制至同一实例内的另一个键，目标已存在时覆盖。
     *
     * @param from 来源键
     * @param to 目标键
     * @throws IOException 复制失败
     */
    void copy(String from, String to) throws IOException;

    /**
     * 完成复制后再删除来源。跨两个操作不保证原子性，删除失败时两个键都可能存在。
     *
     * @param from 来源键
     * @param to 与来源不同的目标键
     * @throws IOException 复制或删除失败
     */
    default void move(String from, String to) throws IOException {
        copy(from, to);
        delete(from);
    }

    /**
     * 删除单个对象，重复删除视为成功。
     *
     * @param key 对象键
     * @throws IOException 删除失败
     */
    void delete(String key) throws IOException;

    /**
     * 校验全部键后依次执行幂等删除，重复键只处理一次。请求失败时继续处理剩余对象，
     * 已删除的对象不会恢复，调用者可以重试原集合。
     *
     * @param keys 要删除的对象键，允许空列表
     * @throws IOException 至少一个对象删除失败，其他失败附加到首个异常
     */
    default void deleteAll(List<String> keys) throws IOException {
        CheckUtils.notNull(keys, "keys");
        var distinct = new LinkedHashSet<>(keys);
        distinct.forEach(StorageChecks::key);
        IOException first = null;
        for (String key : distinct) {
            try {
                delete(key);
            } catch (IOException failure) {
                if (first == null) first = failure;
                else first.addSuppressed(failure);
            }
        }
        if (first != null) throw first;
    }

    /**
     * 获取直接上传到指定对象的临时 PUT 地址。签名授权可能覆盖原对象，调用者应自行分配唯一键。
     * 直传不写托管文件元信息，不得将托管对象键交给外部上传。
     *
     * @param key 允许写入的对象键
     * @param seconds 过期秒数，1 至 604800
     * @return 临时签名地址，不支持直传的目录实现返回空
     * @throws IOException 生成签名失败
     */
    default Optional<URI> uploadUrl(String key, int seconds) throws IOException {
        StorageChecks.key(key);
        StorageChecks.expiry(seconds);
        return Optional.empty();
    }

    /**
     * 获取对象临时读取地址。调用方在签发前负责访问授权。
     *
     * @param key 对象键
     * @param seconds 过期秒数，1 至 604800
     * @return 本地及挂载目录不支持直连，返回空
     * @throws IOException 签名失败
     */
    Optional<URI> downloadUrl(String key, int seconds) throws IOException;

    /**
     * 释放实例持有的网络资源。关闭前由调用方确保在途读写已结束。
     *
     * @throws IOException 关闭客户端失败
     */
    @Override
    void close() throws IOException;
}
