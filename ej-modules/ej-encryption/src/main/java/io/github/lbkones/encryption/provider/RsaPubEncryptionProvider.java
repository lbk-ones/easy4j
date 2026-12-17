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

import io.github.lbkones.encryption.enums.EncryptProviderType;
import io.github.lbkones.encryption.util.SUtils;

import javax.crypto.Cipher;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * 客户端使用公钥按既有协议封装 UTF-8 请求并还原响应。
 * 初始化时设置公钥，处理请求时只读取密钥，每次操作独立创建密码器。
 */
public class RsaPubEncryptionProvider implements EncryptionProvider {

    private PublicKey publicKey;


    @Override
    public void setPrivateKey(String key) {

    }
    @Override
    public void setPublicKey(String key) {
        try {
            this.publicKey = loadPublicKey(key);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }


    @Override
    public String getName() {
        return EncryptProviderType.RSA_PUBLIC.getCode();
    }

    /**
     * 将请求文本按 UTF-8 编码后分块处理，再对拼接后的字节做 Base64 编码。
     *
     * @param plaintext 请求明文，可为空
     * @return 请求密文，明文为空或未配置公钥时返回原值
     * @throws RuntimeException 分块处理失败时保留原始异常
     */
    @Override
    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isEmpty() || publicKey == null) {
            return plaintext;
        }
        try {
            /*
             * 分块长度按协议字节数计算，避免客户端默认字符集影响请求内容和块边界。
             */
            byte[] bytes = encryptLongData(plaintext.getBytes(StandardCharsets.UTF_8),
                    SUtils.getEncryptProperties().getRsaBlockSize() - 11);
            return Base64.getEncoder().encodeToString(bytes);
        } catch (Exception e) {
            throw new RuntimeException("RSA encryption failed", e);
        }
    }

    /**
     * 还原服务端用私钥分块处理的 UTF-8 响应。
     *
     * @param ciphertext Base64 响应密文，可为空
     * @return 响应明文，密文为空或未配置公钥时返回原值
     * @throws RuntimeException 解码或分块处理失败时保留原始异常
     */
    @Override
    public String decrypt(String ciphertext) {
        if (ciphertext == null || ciphertext.isEmpty() || publicKey == null) {
            return ciphertext;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(ciphertext);
            byte[] plaintext = decryptLongData(decoded, SUtils.getEncryptProperties().getRsaBlockSize());
            /*
             * 等所有明文块合并后再解码，保留跨块的多字节字符。
             */
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new RuntimeException("RSA decryption failed", e);
        }
    }

    private PublicKey loadPublicKey(String publicKeyStr) throws Exception {
        if (publicKeyStr == null || publicKeyStr.isEmpty()) {
            return null;
        }
        byte[] publicKeyBytes = Base64.getDecoder().decode(publicKeyStr);
        X509EncodedKeySpec keySpec = new X509EncodedKeySpec(publicKeyBytes);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        return keyFactory.generatePublic(keySpec);
    }

    /**
     * 分块加密长数据
     * @param data 原文数据
     * @param blockSize 分块大小（RSA-2048 为 256） 1024 为 117
     */
    private byte[] encryptLongData(byte[] data, int blockSize)
            throws Exception {
        int dataLength = data.length;
        // 默认P1
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, publicKey);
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
     * 分块解密长数据
     * @param data 密文数据
     * @param blockSize 分块大小（RSA-2048 为 256）
     */
    private byte[] decryptLongData( byte[] data, int blockSize)
            throws Exception {
        // 默认P1
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.DECRYPT_MODE, publicKey);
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
}

