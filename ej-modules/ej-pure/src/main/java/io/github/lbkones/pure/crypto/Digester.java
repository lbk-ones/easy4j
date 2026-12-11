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

import io.github.lbkones.pure.bean.Convert;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.Provider;
import java.util.Objects;

/**
 * 用 JCA 计算摘要。实例可跨线程复用，字节数组入口复用当前线程最后使用的摘要器，
 * 流式入口使用独立摘要器，源流由调用方关闭。
 */
public final class Digester {
    private static final ThreadLocal<State> LOCAL = new ThreadLocal<>();

    private final String algorithm;
    private final Provider provider;

    /**
     * 使用标准摘要算法。SM3 通过可选 BC 实现。
     *
     * @param algorithm 非空摘要算法
     */
    public Digester(DigestAlgorithm algorithm) {
        this(Objects.requireNonNull(algorithm, "摘要算法").getValue());
    }

    /**
     * 使用 JCA 算法名称创建摘要工具。
     *
     * @param algorithm 非空 JCA 名称
     */
    public Digester(String algorithm) {
        this(algorithm, "SM3".equalsIgnoreCase(algorithm) ? BouncyCastleSupport.provider() : null);
    }

    /**
     * 为特定 Provider 创建摘要工具。
     *
     * @param algorithm 非空 JCA 名称
     * @param provider 指定 Provider，为空时使用 JDK 默认选择规则
     */
    public Digester(String algorithm, Provider provider) {
        this.algorithm = Objects.requireNonNull(algorithm, "摘要算法");
        this.provider = provider;
    }

    /**
     * 计算字节数组的摘要。
     *
     * @param data 非空原始字节，允许为空数组
     * @return 新摘要数组
     */
    public byte[] digest(byte[] data) {
        Objects.requireNonNull(data, "摘要输入");
        State state = LOCAL.get();
        if (state == null || state.provider() != provider || !algorithm.equals(state.algorithm())) {
            state = new State(algorithm, provider, newDigest());
            LOCAL.set(state);
        }
        try {
            return state.digest().digest(data);
        } catch (RuntimeException failure) {
            LOCAL.remove();
            throw failure;
        }
    }

    /**
     * 以 UTF-8 解释文本后计算摘要。
     *
     * @param data 非空原始文本
     * @return 新摘要数组
     */
    public byte[] digest(String data) {
        return digest(data, StandardCharsets.UTF_8);
    }

    /**
     * 以指定字符集编码文本后计算摘要。
     *
     * @param data 非空原始文本
     * @param charset 非空文本字符集
     * @return 新摘要数组
     */
    public byte[] digest(String data, Charset charset) {
        return digest(data.getBytes(charset));
    }

    /**
     * 从当前位置读取流直到 EOF，并返回摘要。
     *
     * @param input 非空源流，调用方负责关闭
     * @return 新摘要数组
     * @throws CryptoException 摘要器创建或流读取失败时抛出
     */
    public byte[] digest(InputStream input) {
        MessageDigest digest = newDigest();
        CryptoSupport.read(input, digest::update);
        return digest.digest();
    }

    /**
     * 读取文件并计算摘要，读取完成后关闭内部打开的流。
     *
     * @param path 非空可读文件路径
     * @return 新摘要数组
     * @throws CryptoException 文件打开、读取或关闭失败时抛出
     */
    public byte[] digest(Path path) {
        try (InputStream input = Files.newInputStream(path)) {
            return digest(input);
        } catch (IOException failure) {
            throw new CryptoException("无法读取摘要输入文件", failure);
        }
    }

    /**
     * 计算文件的摘要。
     *
     * @param file 非空可读文件
     * @return 新摘要数组
     */
    public byte[] digest(File file) {
        return digest(file.toPath());
    }

    /**
     * 计算字节数据的小写十六进制摘要。
     *
     * @param data 非空原始字节
     * @return 摘要的十六进制文本
     */
    public String digestHex(byte[] data) {
        return Convert.toHex(digest(data));
    }

    /**
     * 计算 UTF-8 文本的小写十六进制摘要。
     *
     * @param data 非空原始文本
     * @return 摘要的十六进制文本
     */
    public String digestHex(String data) {
        return Convert.toHex(digest(data));
    }

    /**
     * 计算输入流的小写十六进制摘要。
     *
     * @param input 非空源流，调用方负责关闭
     * @return 摘要的十六进制文本
     */
    public String digestHex(InputStream input) {
        return Convert.toHex(digest(input));
    }

    /**
     * 计算文件的小写十六进制摘要。
     *
     * @param file 非空可读文件
     * @return 摘要的十六进制文本
     */
    public String digestHex(File file) {
        return Convert.toHex(digest(file));
    }

    /**
     * 创建当前算法对应的独立摘要器。
     *
     * @return 尚未输入数据的摘要器
     */
    private MessageDigest newDigest() {
        try {
            return provider == null ? MessageDigest.getInstance(algorithm)
                    : MessageDigest.getInstance(algorithm, provider);
        } catch (GeneralSecurityException failure) {
            throw new CryptoException("无法创建摘要算法 " + algorithm, failure);
        }
    }

    /**
     * 保留当前线程最近使用的一种摘要器。
     *
     * @param algorithm 摘要算法名称
     * @param provider Provider，空值表示默认
     * @param digest 对应的摘要器
     */
    private record State(String algorithm, Provider provider, MessageDigest digest) {
    }
}
