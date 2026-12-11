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
package io.github.lbkones.pure.crypto;

/**
 * 提供常用单次摘要入口，复用可并发调用的 Digester。使用 MD5 或 SHA-1 时，
 * 其用途限于已有协议或校验和等兼容场景。
 */
public final class DigestUtil {
    private static final Digester MD5 = new Digester(DigestAlgorithm.MD5);
    private static final Digester SHA1 = new Digester(DigestAlgorithm.SHA1);
    private static final Digester SHA256 = new Digester(DigestAlgorithm.SHA256);
    private static final Digester SHA512 = new Digester(DigestAlgorithm.SHA512);

    /**
     * 通过静态方法使用摘要工具。
     */
    private DigestUtil() {
    }

    /**
     * 取得 MD5 摘要工具。
     *
     * @return 可并发复用的摘要工具
     */
    public static Digester md5() {
        return MD5;
    }

    /**
     * 计算 UTF-8 文本的 MD5 摘要。
     *
     * @param data 非空原始文本
     * @return 小写十六进制摘要
     */
    public static String md5Hex(String data) {
        return MD5.digestHex(data);
    }

    /**
     * 计算字节数据的 MD5 摘要。
     *
     * @param data 非空原始字节
     * @return 小写十六进制摘要
     */
    public static String md5Hex(byte[] data) {
        return MD5.digestHex(data);
    }

    /**
     * 取得 SHA-1 摘要工具。
     *
     * @return 可并发复用的摘要工具
     */
    public static Digester sha1() {
        return SHA1;
    }

    /**
     * 计算 UTF-8 文本的 SHA-1 摘要。
     *
     * @param data 非空原始文本
     * @return 小写十六进制摘要
     */
    public static String sha1Hex(String data) {
        return SHA1.digestHex(data);
    }

    /**
     * 计算字节数据的 SHA-1 摘要。
     *
     * @param data 非空原始字节
     * @return 小写十六进制摘要
     */
    public static String sha1Hex(byte[] data) {
        return SHA1.digestHex(data);
    }

    /**
     * 取得 SHA-256 摘要工具。
     *
     * @return 可并发复用的摘要工具
     */
    public static Digester sha256() {
        return SHA256;
    }

    /**
     * 计算 UTF-8 文本的 SHA-256 摘要。
     *
     * @param data 非空原始文本
     * @return 小写十六进制摘要
     */
    public static String sha256Hex(String data) {
        return SHA256.digestHex(data);
    }

    /**
     * 计算字节数据的 SHA-256 摘要。
     *
     * @param data 非空原始字节
     * @return 小写十六进制摘要
     */
    public static String sha256Hex(byte[] data) {
        return SHA256.digestHex(data);
    }

    /**
     * 取得 SHA-512 摘要工具。
     *
     * @return 可并发复用的摘要工具
     */
    public static Digester sha512() {
        return SHA512;
    }

    /**
     * 计算 UTF-8 文本的 SHA-512 摘要。
     *
     * @param data 非空原始文本
     * @return 小写十六进制摘要
     */
    public static String sha512Hex(String data) {
        return SHA512.digestHex(data);
    }

    /**
     * 计算字节数据的 SHA-512 摘要。
     *
     * @param data 非空原始字节
     * @return 小写十六进制摘要
     */
    public static String sha512Hex(byte[] data) {
        return SHA512.digestHex(data);
    }
}
