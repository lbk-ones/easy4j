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
package io.github.lbkones.encryption.provider;

import io.github.lbkones.encryption.config.EncryptionProperties;
import io.github.lbkones.encryption.enums.EncryptProviderType;
import io.github.lbkones.encryption.util.SUtils;

import javax.crypto.Cipher;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * 服务端使用私钥还原 UTF-8 请求并按既有协议封装响应。
 * 初始化时设置私钥，处理请求时只读取密钥，每次操作独立创建密码器。
 */
public class RsaEncryptionProvider implements EncryptionProvider {

    private PrivateKey privateKey;

    @Override
    public void setPrivateKey(String key) {
        try {
            this.privateKey = loadPrivateKey(key);

        } catch (Exception e) {
            throw new RuntimeException(e);
        }

    }

    @Override
    public void setPublicKey(String key) {

    }


    @Override
    public String getName() {
        return EncryptProviderType.RSA_PRIVATE.getCode();
    }

    /**
     * 将响应文本按 UTF-8 编码后分块处理，再对拼接后的字节做 Base64 编码。
     *
     * @param plaintext 响应明文，可为空
     * @return 响应密文，明文为空或未配置私钥时返回原值
     * @throws RuntimeException 分块处理失败时保留原始异常
     */
    @Override
    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isEmpty() || privateKey == null) {
            return plaintext;
        }
        try {
            EncryptionProperties encryptProperties = SUtils.getEncryptProperties();
            Integer rsaBlockSize = encryptProperties.getRsaBlockSize();
            /*
             * 客户端按 UTF-8 还原整段 JSON。先编码再按字节分块，避免 JDK 17 的平台编码改变报文。
             */
            byte[] bytes = encryptLongData(plaintext.getBytes(StandardCharsets.UTF_8), rsaBlockSize - 11);
            return Base64.getEncoder().encodeToString(bytes);
        } catch (Exception e) {
            throw new RuntimeException("RSA encryption failed", e);
        }
    }


    /**
     * 分块加密长数据
     * @param data 原文数据
     * @param blockSize 分块大小（RSA-2048 为 256） 1024 为 117
     */
    private byte[] encryptLongData(byte[] data, int blockSize)
            throws Exception {
        // 默认P1
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, privateKey);
        int dataLength = data.length;

        // 如果数据不超过块大小，直接加密
        if (dataLength <= blockSize) {
            return cipher.doFinal(data);
        }

        // 分块加密
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int offset = 0;

        while (offset < dataLength) {
            int len = Math.min(blockSize, dataLength - offset);
            byte[] encryptedBlock = cipher.doFinal(data, offset, len);
            baos.write(encryptedBlock);
            offset += len;
        }

        return baos.toByteArray();
    }



    /**
     * 还原客户端用公钥分块处理的 UTF-8 请求。
     *
     * @param ciphertext Base64 请求密文，可为空
     * @return 请求明文，密文为空或未配置私钥时返回原值
     * @throws RuntimeException 解码或分块处理失败时保留原始异常
     */
    @Override
    public String decrypt(String ciphertext) {
        if (ciphertext == null || ciphertext.isEmpty() || privateKey == null) {
            return ciphertext;
        }
        try {

            byte[] decoded = Base64.getDecoder().decode(ciphertext);
            EncryptionProperties encryptProperties = SUtils.getEncryptProperties();
            Integer rsaBlockSize = encryptProperties.getRsaBlockSize();
            byte[] plaintext = decryptLongData(decoded, rsaBlockSize);
            /*
             * 分块边界可能位于一个多字节字符中间，须在所有块合并后统一解码。
             */
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new RuntimeException("RSA decryption failed", e);
        }
    }

    /**
     * 分块解密长数据
     * @param data 密文数据
     * @param blockSize 分块大小（RSA-2048 为 256）
     */
    private byte[] decryptLongData( byte[] data, int blockSize)

            throws Exception {
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.DECRYPT_MODE, privateKey);
        int dataLength = data.length;

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int offset = 0;

        while (offset < dataLength) {
            int len = Math.min(blockSize, dataLength - offset);
            byte[] decryptedBlock = cipher.doFinal(data, offset, len);
            baos.write(decryptedBlock);
            offset += len;
        }

        return baos.toByteArray();
    }

    private PrivateKey loadPrivateKey(String privateKeyStr) throws Exception {
        if (privateKeyStr == null || privateKeyStr.isEmpty()) {
            return null;
        }
        byte[] privateKeyBytes = Base64.getDecoder().decode(privateKeyStr);
        PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(privateKeyBytes);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        return keyFactory.generatePrivate(keySpec);
    }
}

