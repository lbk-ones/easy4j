package io.github.lbkones.context.api.storage;

/**
 * 托管文件完成上传后的不可变快照，不携带存储凭据和磁盘路径。
 *
 * @param id 不可预测的文件标识
 * @param store 持久化的存储实例名
 * @param name 文件原名，仅用于展示
 * @param contentType 文件媒体类型
 * @param size 实际写入的字节数
 * @param sha256 原始字节的 SHA-256 十六进制摘要
 * @param createdAt 创建时间，UTC 毫秒时间戳
 * @param url 公开文件相对于应用上下文的固定路径，私有文件为 null
 */
public record StoredFile(String id, String store, String name, String contentType,
                         long size, String sha256, long createdAt, String url) {
}
