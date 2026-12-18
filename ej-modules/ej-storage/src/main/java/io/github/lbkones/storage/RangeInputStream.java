package io.github.lbkones.storage;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * 限制一次顺序读取的剩余字节数。仅供单个读取线程使用，关闭时释放底层流。
 */
final class RangeInputStream extends InputStream {
    private final InputStream source;
    private long remaining;

    /**
     * 接管从目标偏移开始的输入流。
     *
     * @param source 尚未关闭的文件流
     * @param length 最大可读字节数
     */
    RangeInputStream(InputStream source, long length) {
        this.source = source;
        this.remaining = length;
    }

    /**
     * 读取单字节，达到区间末尾后不再向下游读取。
     *
     * @return 无符号字节或 -1 表示结束
     * @throws IOException 底层读取失败
     */
    @Override
    public int read() throws IOException {
        if (remaining == 0) return -1;
        int value = source.read();
        if (value >= 0) remaining--;
        return value;
    }

    /**
     * 将本次读取限制在剩余区间，零长度读取保持 InputStream 的原有契约。
     *
     * @param bytes 目标缓冲区
     * @param offset 写入位置
     * @param length 请求长度
     * @return 实际读取字节数，结束时为 -1
     * @throws IOException 底层读取失败
     */
    @Override
    public int read(byte[] bytes, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, bytes.length);
        if (length == 0) return 0;
        if (remaining == 0) return -1;
        int count = source.read(bytes, offset, (int) Math.min(length, remaining));
        if (count > 0) remaining -= count;
        return count;
    }

    /**
     * 释放本次范围读取独占的文件流。
     *
     * @throws IOException 底层关闭失败
     */
    @Override
    public void close() throws IOException {
        source.close();
    }
}
