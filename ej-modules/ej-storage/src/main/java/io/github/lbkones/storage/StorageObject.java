package io.github.lbkones.storage;

import java.time.Instant;

/**
 * 底层文件对象的不可变属性。列表中的媒体类型和校验标记以供应商实际返回值为准。
 *
 * @param key 相对于实例根目录或桶的对象键
 * @param size 对象字节数
 * @param modified 最后修改时间，服务端未提供时为空
 * @param contentType 媒体类型，未知时为空
 * @param etag 供应商的版本标记，不能作为通用内容摘要，可能为空
 */
public record StorageObject(String key, long size, Instant modified, String contentType, String etag) {
}
