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
package io.github.lbkones.common.utils;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.crypto.AES;
import io.github.lbkones.pure.crypto.BouncyCastleSupport;
import io.github.lbkones.pure.crypto.CryptoException;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.crypto.HMac;
import io.github.lbkones.pure.crypto.KeyUtil;
import io.github.lbkones.pure.crypto.PBKDF2;
import io.github.lbkones.pure.crypto.RSA;
import io.github.lbkones.pure.crypto.SecureUtil;
import io.github.lbkones.pure.crypto.Sign;
import io.github.lbkones.pure.crypto.SignAlgorithm;
import io.github.lbkones.pure.crypto.SmUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.Provider;
import java.security.Security;
import java.security.Signature;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PSSParameterSpec;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证密码包公开入口的标准测试向量、JCA 互操作、认证失败以及跨线程复用。
 */
class PureCryptoTest {

    /**
     * 验证 AES-GCM 的已知测试向量，并拒绝经过篡改的密文和 AAD。
     */
    @Test
    void authenticatesGcmCiphertextAndAssociatedData() {
        byte[] zeroKey = new byte[16];
        AES aes = SecureUtil.aes(zeroKey);
        byte[] nonce = new byte[12];
        byte[] plaintext = new byte[16];
        byte[] known = aes.encryptWithNonce(plaintext, nonce, null);
        assertThat(Convert.toHex(known))
                .isEqualTo("0388dace60b6a392f328c2b971b2fe78ab6e47d42cec13bdf53a67b21257bddf");
        assertThat(aes.decryptWithNonce(known, nonce, null)).containsExactly(plaintext);

        byte[] data = "加密内容".getBytes(StandardCharsets.UTF_8);
        byte[] aad = "请求头".getBytes(StandardCharsets.UTF_8);
        byte[] ciphertext = aes.encrypt(data, aad);
        assertThat(aes.encrypt(data, aad)).isNotEqualTo(ciphertext);
        assertThat(aes.decrypt(ciphertext, aad)).containsExactly(data);

        byte[] changed = ciphertext.clone();
        changed[changed.length - 1] ^= 1;
        assertThatThrownBy(() -> aes.decrypt(changed, aad)).isInstanceOf(CryptoException.class);
        assertThatThrownBy(() -> aes.decrypt(ciphertext, new byte[]{42})).isInstanceOf(CryptoException.class);
        assertThatThrownBy(() -> aes.decrypt(new byte[27])).isInstanceOf(CryptoException.class);
        assertThatThrownBy(() -> aes.encryptWithNonce(data, new byte[11], aad)).isInstanceOf(IllegalArgumentException.class);
        assertThat(aes.decryptStr(aes.encryptBase64("中文"))).isEqualTo("中文");
        assertThat(aes.decrypt(aes.encrypt(new byte[0]))).isEmpty();
        AES generated = SecureUtil.aes();
        assertThat(SecureUtil.aes(generated.getSecretKey().getEncoded())
                .decryptStr(generated.encryptBase64("由密钥恢复"))).isEqualTo("由密钥恢复");
    }

    /**
     * 验证不同的 JCA 认证密码在同一线程内切换后仍能正确认证，并能并发复用同一个对象。
     *
     * @throws Exception 测试任务提交或等待失败时抛出
     */
    @Test
    void reusesAuthenticationToolsAcrossThreads() throws Exception {
        AES aes = SecureUtil.aes(new byte[16]);
        var chacha = SecureUtil.chaCha20Poly1305(new byte[32]);
        HMac mac = SecureUtil.hmacSha256("sample-key-for-test".getBytes(StandardCharsets.UTF_8));
        byte[] data = "parallel".getBytes(StandardCharsets.UTF_8);
        byte[] aad = {1, 2, 3};
        byte[] expected = mac.digest(data);
        byte[] chachaEncrypted = chacha.encrypt(data, aad);
        assertThat(chacha.decrypt(chachaEncrypted, aad)).containsExactly(data);
        assertThat(chacha.decrypt(chachaEncrypted, aad)).containsExactly(data);
        assertThatThrownBy(() -> chacha.decrypt(chachaEncrypted, null)).isInstanceOf(CryptoException.class);
        ExecutorService workers = Easy4jThreads.newFixedThreadPool(2, "crypto-tests-");
        try {
            Callable<Boolean> task = () -> {
                for (int count = 0; count < 25; count++) {
                    if (!Arrays.equals(data, aes.decrypt(aes.encrypt(data, aad), aad))
                            || !Arrays.equals(data, chacha.decrypt(chacha.encrypt(data), null))
                            || !mac.verifyDigest(data, expected)) {
                        return false;
                    }
                }
                return true;
            };
            List<Future<Boolean>> results = workers.invokeAll(List.of(task, task), 10, TimeUnit.SECONDS);
            for (Future<Boolean> result : results) {
                assertThat(result.get()).isTrue();
            }
        } finally {
            workers.shutdownNow();
        }
    }

    /**
     * 验证 SHA-256、MD5 和 HMAC 的公开测试向量，同时保证流入口由调用方负责关闭。
     *
     * @param directory 测试文件目录，测试框架负责清理
     * @throws Exception 创建测试文件或流失败时抛出
     */
    @Test
    void matchesDigestAndMacVectors(@TempDir Path directory) throws Exception {
        String sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        assertThat(DigestUtil.sha256Hex("abc")).isEqualTo(sha);
        assertThat(DigestUtil.md5Hex("abc")).isEqualTo("900150983cd24fb0d6963f7d28e17f72");
        Path file = Files.writeString(directory.resolve("digest.txt"), "abc");
        assertThat(DigestUtil.sha256().digestHex(file.toFile())).isEqualTo(sha);
        try (TrackingStream stream = new TrackingStream("abc".getBytes(StandardCharsets.UTF_8))) {
            assertThat(DigestUtil.sha256().digestHex(stream)).isEqualTo(sha);
            assertThat(stream.closed).isFalse();
        }

        byte[] key = new byte[20];
        Arrays.fill(key, (byte) 0x0b);
        HMac mac = SecureUtil.hmacSha256(key);
        key[0] = 0;
        byte[] input = "Hi There".getBytes(StandardCharsets.UTF_8);
        String expected = "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7";
        assertThat(mac.digestHex(input)).isEqualTo(expected);
        assertThat(mac.digest(new ByteArrayInputStream(input))).containsExactly(Convert.hexToBytes(expected));
        assertThat(mac.verifyDigest(input, Convert.hexToBytes(expected))).isTrue();
        assertThat(mac.verifyDigest(input, new byte[32])).isFalse();
        assertThat(SecureUtil.constantTimeEquals(null, null)).isFalse();
    }

    /**
     * 确认 OAEP 的两层摘要显式使用 SHA-256，并验证 DER 和 PEM 密钥导入导出的互操作性。
     *
     * @throws Exception JCA 算法创建或运算失败时抛出
     */
    @Test
    void interoperatesWithJcaOaepAndPem() throws Exception {
        KeyPair keys = KeyUtil.generateKeyPair("RSA");
        RSA encryptor = SecureUtil.rsa(null, KeyUtil.readPublicKey("RSA", KeyUtil.toPem(keys.getPublic())));
        RSA decryptor = SecureUtil.rsa(KeyUtil.readPrivateKey("RSA", KeyUtil.toPem(keys.getPrivate())), null);
        byte[] data = "OAEP interoperability".getBytes(StandardCharsets.UTF_8);
        Cipher jca = Cipher.getInstance("RSA/ECB/OAEPPadding");
        OAEPParameterSpec params = new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256,
                PSource.PSpecified.DEFAULT);
        jca.init(Cipher.DECRYPT_MODE, keys.getPrivate(), params);
        assertThat(jca.doFinal(encryptor.encrypt(data))).containsExactly(data);
        jca.init(Cipher.ENCRYPT_MODE, keys.getPublic(), params);
        assertThat(decryptor.decrypt(jca.doFinal(data))).containsExactly(data);
        byte[] first = encryptor.encrypt(data);
        byte[] second = encryptor.encrypt(data);
        assertThat(second).isNotEqualTo(first);
        assertThat(decryptor.decrypt(first)).containsExactly(data);
        assertThat(decryptor.decrypt(second)).containsExactly(data);
        assertThatThrownBy(() -> encryptor.encrypt(new byte[191])).isInstanceOf(CryptoException.class);
        assertThatThrownBy(() -> decryptor.encrypt(data)).isInstanceOf(CryptoException.class);
    }

    /**
     * 验证 RSA-PSS 的独立 JCA 验签、Ed25519 篡改检测及 PBKDF2 派生向量。
     *
     * @throws Exception 构建或执行独立 JCA 验签时抛出
     */
    @Test
    void verifiesSignaturesAndDerivesKeys() throws Exception {
        byte[] data = "signature text".getBytes(StandardCharsets.UTF_8);
        KeyPair keys = KeyUtil.generateKeyPair("RSA");
        Sign pss = SecureUtil.sign(SignAlgorithm.RSASSA_PSS_SHA256, keys);
        byte[] signed = pss.sign(data);
        Signature jca = Signature.getInstance("RSASSA-PSS");
        jca.setParameter(new PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 1));
        jca.initVerify(keys.getPublic());
        jca.update(data);
        assertThat(jca.verify(signed)).isTrue();
        assertThat(pss.verify(data, signed)).isTrue();

        Sign ed25519 = SecureUtil.sign(SignAlgorithm.Ed25519, KeyUtil.generateKeyPair("Ed25519"));
        byte[] edSignature = ed25519.sign(data);
        assertThat(ed25519.verify(data, edSignature)).isTrue();
        assertThat(ed25519.verify(new byte[]{1}, edSignature)).isFalse();
        assertThat(ed25519.verify(data, new byte[]{1})).isFalse();

        char[] password = "password".toCharArray();
        byte[] salt = "1234567890abcdef".getBytes(StandardCharsets.UTF_8);
        try {
            assertThat(Convert.toHex(PBKDF2.encrypt(password, salt, 4096, 32)))
                    .isEqualTo("59fedfe4aa14b23445d67bf4e9d35a9131db86a9a76752f8a60afda3e766e813");
            assertThatThrownBy(() -> PBKDF2.encrypt(password, new byte[5], 2, 32))
                    .isInstanceOf(IllegalArgumentException.class);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    /**
     * 在运行时装有 BC 时验证国密路径，否则验证缺少可选依赖时的明确失败及 JDK 路径可用性。
     */
    @Test
    void usesBouncyCastleOnlyWhenAvailableWithoutRegisteringIt() {
        Provider registered = Security.getProvider("BC");
        if (BouncyCastleSupport.isAvailable()) {
            assertThat(SmUtil.sm3("abc"))
                    .isEqualTo("66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0");
            var sm4 = SmUtil.sm4(new byte[16]);
            assertThat(sm4.decryptStr(sm4.encryptBase64("国密 SM4"))).isEqualTo("国密 SM4");
            var sm2 = SmUtil.sm2();
            byte[] data = "国密 SM2".getBytes(StandardCharsets.UTF_8);
            assertThat(sm2.decrypt(sm2.encrypt(data))).containsExactly(data);
            assertThat(sm2.verify(data, sm2.sign(data))).isTrue();
        } else {
            assertThatThrownBy(() -> SmUtil.sm3("abc"))
                    .isInstanceOf(CryptoException.class).hasMessageContaining("bcprov-jdk18on");
            assertThat(SecureUtil.sha256("abc")).hasSize(64);
        }
        assertThat(Security.getProvider("BC")).isSameAs(registered);
    }

    /**
     * 记录关闭状态，便于验证摘要方法不会关闭传入的流。
     */
    private static final class TrackingStream extends ByteArrayInputStream {
        private boolean closed;

        /**
         * 使用固定字节作为流数据。
         *
         * @param data 非空原始字节
         */
        private TrackingStream(byte[] data) {
            super(data);
        }

        /**
         * 记录关闭调用。
         */
        @Override
        public void close() {
            closed = true;
        }
    }
}
