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
package io.github.lbkones.pure.io;

import java.io.IOException;
import java.io.BufferedInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 提供字节流的顺序读取与复制，流由调用方负责关闭。
 */
public final class IoUtil {
    /**
     * 通过静态方法操作流。
     */
    private IoUtil() {
    }

    /**
     * 打开文件的缓冲输入流，调用方负责关闭。
     *
     * @param path 非空可读文件路径
     * @return 文件输入流
     */
    public static BufferedInputStream openInputStream(Path path) {
        try {
            return new BufferedInputStream(Files.newInputStream(path));
        } catch (IOException failure) {
            throw new UncheckedIOException("打开输入文件失败 " + path, failure);
        }
    }

    /**
     * 复制字节并保留源流和目标流的所有权。
     *
     * @param input 非空源流
     * @param output 非空目标流
     * @param bufferSize 正缓冲区字节数
     * @return 写入字节数
     * @throws UncheckedIOException 底层读取或写入失败时抛出
     */
    public static long copy(InputStream input, OutputStream output, int bufferSize) {
        if (bufferSize <= 0) {
            throw new IllegalArgumentException("缓冲区必须大于零");
        }
        byte[] buffer = new byte[bufferSize];
        long total = 0;
        try {
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
                total += read;
            }
            return total;
        } catch (IOException failure) {
            throw new UncheckedIOException("复制流失败", failure);
        }
    }

    /**
     * 从当前流位置读取到末尾并按 UTF-8 解码。
     *
     * @param input 非空源流
     * @return 读取到的文本
     */
    public static String readUtf8(InputStream input) {
        try {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException("读取 UTF-8 文本失败", failure);
        }
    }
}
