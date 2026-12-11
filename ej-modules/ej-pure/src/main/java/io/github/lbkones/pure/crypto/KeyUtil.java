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

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.spec.AlgorithmParameterSpec;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 生成、导入和导出 JCA 密钥。公钥使用 X.509 SubjectPublicKeyInfo，私钥使用 PKCS#8，
 * 密钥持有和存储由调用方负责。
 */
public final class KeyUtil {
    /**
     * 通过静态方法使用密钥工具。
     */
    private KeyUtil() {
    }

    /**
     * 按算法默认长度生成随机对称密钥。AES 和 ChaCha20 使用 256 位，SM4 使用 128 位。
     *
     * @param algorithm 非空 JCA 密钥算法
     * @return 新生成的对称密钥
     */
    public static SecretKey generateKey(String algorithm) {
        int bits = switch (algorithm.toUpperCase(Locale.ROOT)) {
            case "AES", "CHACHA20" -> 256;
            case "SM4" -> 128;
            default -> 0;
        };
        return generateKey(algorithm, bits);
    }

    /**
     * 在指定长度下生成随机对称密钥。
     *
     * @param algorithm 非空 JCA 密钥算法
     * @param bits 正位数表示指定长度，零表示 Provider 的默认长度
     * @return 新生成的对称密钥
     * @throws CryptoException Provider 找不到指定算法时抛出
     */
    public static SecretKey generateKey(String algorithm, int bits) {
        if (bits < 0) {
            throw new IllegalArgumentException("密钥位数不能为负数");
        }
        Provider provider = providerFor(algorithm);
        try {
            KeyGenerator generator = provider == null ? KeyGenerator.getInstance(algorithm)
                    : KeyGenerator.getInstance(algorithm, provider);
            if (bits > 0) {
                generator.init(bits, CryptoSupport.random());
            }
            return generator.generateKey();
        } catch (GeneralSecurityException failure) {
            throw new CryptoException("无法生成对称密钥 " + algorithm, failure);
        }
    }

    /**
     * 按算法生成密钥对。RSA 使用 2048 位，EC 使用 secp256r1，SM2 使用 sm2p256v1。
     *
     * @param algorithm 非空 JCA 算法名称，可使用 SM2 别名
     * @return 新生成的密钥对
     */
    public static KeyPair generateKeyPair(String algorithm) {
        return switch (algorithm.toUpperCase(Locale.ROOT)) {
            case "RSA", "RSASSA-PSS" -> generateKeyPair(algorithm, 2048);
            case "EC" -> generateKeyPair(algorithm, new ECGenParameterSpec("secp256r1"));
            case "SM2" -> generateKeyPair("SM2", new ECGenParameterSpec("sm2p256v1"));
            default -> generateKeyPair(algorithm, 0);
        };
    }

    /**
     * 按位数生成密钥对。曲线算法可通过参数规范重载明确选择曲线。
     *
     * @param algorithm 非空 JCA 算法名称
     * @param bits 正位数表示指定长度，零表示 Provider 的默认长度
     * @return 新生成的密钥对
     */
    public static KeyPair generateKeyPair(String algorithm, int bits) {
        if (bits < 0) {
            throw new IllegalArgumentException("密钥位数不能为负数");
        }
        KeyPairGenerator generator = keyPairGenerator(algorithm);
        if (bits > 0) {
            generator.initialize(bits, CryptoSupport.random());
        }
        return generator.generateKeyPair();
    }

    /**
     * 按指定参数规范生成密钥对。
     *
     * @param algorithm 非空 JCA 算法名称，可使用 SM2 别名
     * @param parameters 非空算法参数，如命名曲线
     * @return 新生成的密钥对
     * @throws CryptoException 算法或参数不受支持时抛出
     */
    public static KeyPair generateKeyPair(String algorithm, AlgorithmParameterSpec parameters) {
        try {
            KeyPairGenerator generator = keyPairGenerator(algorithm);
            generator.initialize(Objects.requireNonNull(parameters, "密钥参数"), CryptoSupport.random());
            return generator.generateKeyPair();
        } catch (GeneralSecurityException failure) {
            throw new CryptoException("无法初始化密钥算法 " + algorithm, failure);
        }
    }

    /**
     * 从 X.509 SubjectPublicKeyInfo 的 DER 编码读取公钥。
     *
     * @param algorithm 非空密钥算法名称
     * @param encoded 非空公钥 DER 字节
     * @return 解析后的公钥
     */
    public static PublicKey generatePublicKey(String algorithm, byte[] encoded) {
        try {
            return factory(algorithm).generatePublic(new X509EncodedKeySpec(encoded));
        } catch (GeneralSecurityException failure) {
            throw new CryptoException("无法读取公钥", failure);
        }
    }

    /**
     * 从 PKCS#8 PrivateKeyInfo 的 DER 编码读取私钥。
     *
     * @param algorithm 非空密钥算法名称
     * @param encoded 非空私钥 DER 字节
     * @return 解析后的私钥
     */
    public static PrivateKey generatePrivateKey(String algorithm, byte[] encoded) {
        try {
            return factory(algorithm).generatePrivate(new PKCS8EncodedKeySpec(encoded));
        } catch (GeneralSecurityException failure) {
            throw new CryptoException("无法读取私钥", failure);
        }
    }

    /**
     * 从 PUBLIC KEY PEM 文本中读取公钥。
     *
     * @param algorithm 非空密钥算法名称
     * @param pem 非空 PUBLIC KEY PEM 文本
     * @return 解析后的公钥
     */
    public static PublicKey readPublicKey(String algorithm, String pem) {
        return generatePublicKey(algorithm, decodePem(pem, "PUBLIC KEY"));
    }

    /**
     * 从 PRIVATE KEY PEM 文本中读取未加密的 PKCS#8 私钥。
     *
     * @param algorithm 非空密钥算法名称
     * @param pem 非空 PRIVATE KEY PEM 文本
     * @return 解析后的私钥
     */
    public static PrivateKey readPrivateKey(String algorithm, String pem) {
        return generatePrivateKey(algorithm, decodePem(pem, "PRIVATE KEY"));
    }

    /**
     * 导出 X.509 公钥或未加密的 PKCS#8 私钥。调用方需按密钥类型保护返回的文本。
     *
     * @param key 非空且支持标准编码导出的公钥或私钥
     * @return 含头尾标识的 PEM 文本
     * @throws IllegalArgumentException 密钥格式无法导出为对应 PEM 时抛出
     */
    public static String toPem(Key key) {
        String label;
        if (key instanceof PublicKey && "X.509".equalsIgnoreCase(key.getFormat())) {
            label = "PUBLIC KEY";
        } else if (key instanceof PrivateKey && "PKCS#8".equalsIgnoreCase(key.getFormat())) {
            label = "PRIVATE KEY";
        } else {
            throw new IllegalArgumentException("需要 X.509 公钥或 PKCS#8 私钥");
        }
        byte[] encoded = key.getEncoded();
        if (encoded == null) {
            throw new IllegalArgumentException("密钥无法导出");
        }
        String data = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encoded);
        return "-----BEGIN " + label + "-----\n" + data + "\n-----END " + label + "-----\n";
    }

    /**
     * 校验固定长度的原始密钥。
     *
     * @param bytes 非空密钥
     * @param length 预期字节数
     * @param algorithm 算法名称，用于定位校验失败
     * @return 通过校验的原密钥数组
     */
    static byte[] requireLength(byte[] bytes, int length, String algorithm) {
        if (Objects.requireNonNull(bytes, "密钥").length != length) {
            throw new IllegalArgumentException(algorithm + " 密钥长度必须为 " + length + " 字节");
        }
        return bytes;
    }

    /**
     * 创建密钥对生成器，SM2 使用 BC 的 EC 密钥生成器。
     *
     * @param algorithm JCA 算法或 SM2 别名
     * @return 独立密钥对生成器
     */
    private static KeyPairGenerator keyPairGenerator(String algorithm) {
        Provider provider = providerFor(algorithm);
        String name = "SM2".equalsIgnoreCase(algorithm) ? "EC" : algorithm;
        try {
            return provider == null ? KeyPairGenerator.getInstance(name) : KeyPairGenerator.getInstance(name, provider);
        } catch (GeneralSecurityException failure) {
            throw new CryptoException("无法创建密钥对算法 " + algorithm, failure);
        }
    }

    /**
     * 创建密钥导入工厂。
     *
     * @param algorithm JCA 算法或 SM2 别名
     * @return 独立密钥工厂
     * @throws GeneralSecurityException JCA 无法创建工厂时抛出
     */
    private static KeyFactory factory(String algorithm) throws GeneralSecurityException {
        Provider provider = providerFor(algorithm);
        String name = "SM2".equalsIgnoreCase(algorithm) ? "EC" : algorithm;
        return provider == null ? KeyFactory.getInstance(name) : KeyFactory.getInstance(name, provider);
    }

    /**
     * 只对需要可选实现的国密算法显式选择 BC。
     *
     * @param algorithm 非空算法名称
     * @return BC Provider 或空值
     */
    private static Provider providerFor(String algorithm) {
        return switch (algorithm.toUpperCase(Locale.ROOT)) {
            case "SM2", "SM3", "SM4", "HMACSM3" -> BouncyCastleSupport.provider();
            default -> null;
        };
    }

    /**
     * 解析单个指定类型的 PEM 区块，验证头尾并严格解码 Base64。
     *
     * @param pem 非空 PEM 文本
     * @param label 预期的区块类型
     * @return 解码后的 DER 数据
     */
    private static byte[] decodePem(String pem, String label) {
        String value = Objects.requireNonNull(pem, "PEM").strip();
        String header = "-----BEGIN " + label + "-----";
        String footer = "-----END " + label + "-----";
        if (!value.startsWith(header) || !value.endsWith(footer)
                || value.length() <= header.length() + footer.length()) {
            throw new IllegalArgumentException("PEM 类型必须为 " + label);
        }
        String data = value.substring(header.length(), value.length() - footer.length())
                .lines().map(String::strip).collect(Collectors.joining());
        return Base64.getDecoder().decode(data);
    }
}
