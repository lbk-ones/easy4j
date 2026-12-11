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
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * RSA加密提供者实现（使用私钥）
 * 后端使用私钥用于：
 * 1. 解密客户端发送的请求数据（客户端使用公钥加密）
 * 2. 加密服务端返回的响应数据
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

    @Override
    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isEmpty() || privateKey == null) {
            return plaintext;
        }
        try {
            EncryptionProperties encryptProperties = SUtils.getEncryptProperties();
            Integer rsaBlockSize = encryptProperties.getRsaBlockSize();
            byte[] bytes = encryptLongData(plaintext.getBytes(), rsaBlockSize-11);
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
            return new String(plaintext);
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

