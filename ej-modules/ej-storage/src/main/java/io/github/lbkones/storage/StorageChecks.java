package io.github.lbkones.storage;

import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.text.StrUtil;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * 统一各存储的对象键、范围和分页边界。只校验原值，禁止通过规范化改变目标对象。
 */
final class StorageChecks {
    static final String TEMP_PREFIX = ".ej-upload-";
    private static final Pattern RESERVED = Pattern.compile(
            "(?i)^(?:con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\\..*)?$");

    /**
     * 校验规则无实例状态。
     */
    private StorageChecks() {
    }

    /**
     * 限制跨平台歧义路径、Windows 设备名和写入中的临时文件名。
     *
     * @param key 完整对象键，不允许末尾斜线
     */
    static void key(String key) {
        CheckUtils.checkTrue(StrUtil.isBlank(key) || key.getBytes(StandardCharsets.UTF_8).length > 1024
                || key.indexOf('\\') >= 0 || key.indexOf(':') >= 0 || key.chars().anyMatch(Character::isISOControl),
                "对象键不能为空、越界或包含非法字符");
        for (String segment : key.split("/", -1)) {
            CheckUtils.checkTrue(segment.isBlank() || segment.endsWith(".") || segment.endsWith(" ")
                    || segment.startsWith(TEMP_PREFIX) || RESERVED.matcher(segment).matches(), "对象键路径不合法");
        }
    }

    /**
     * 限制读取区间，防止构造结束位置时溢出。
     *
     * @param offset 起始偏移，字节
     * @param length 正数长度，-1 表示剩余全部
     */
    static void range(long offset, long length) {
        CheckUtils.checkTrue(offset < 0 || length != -1 && (length <= 0 || length - 1 > Long.MAX_VALUE - offset),
                "对象读取范围不合法");
    }

    /**
     * 校验列表请求。前缀仅用于字符串匹配，不作为目录路径解析。
     *
     * @param limit 每页最大条数
     */
    static void page(int limit) {
        CheckUtils.checkTrue(limit < 1 || limit > 1000, "每页对象数应为 1 到 1000");
    }

    /**
     * 限制临时访问地址的有效期，遵守 S3 V4 签名上限。
     *
     * @param seconds 过期秒数
     */
    static void expiry(int seconds) {
        CheckUtils.checkTrue(seconds < 1 || seconds > 604800, "签名有效期应为 1 到 604800 秒");
    }
}
