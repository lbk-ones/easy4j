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
package io.github.lbkones.rpc.codec;

import io.github.lbkones.pure.bean.Convert;
import java.nio.ByteOrder;
import java.util.zip.CRC32;

/**
 * 编码常量
 *
 * @author bokun
 * @since 2.0.1
 */
public class Codec {
    /**
     * 帧头先写入一个长整型消息编号，其后的整型魔术字用于协议探测。
     */
    public static final int MAGIC_OFFSET = Long.BYTES;
    /**
     * 探测完整魔术字所需的最少字节数。
     */
    public static final int PROBE_LENGTH = MAGIC_OFFSET + Integer.BYTES;
    /**
     * 协议版本和帧类型各占一个字节，随后写入正文长度。
     */
    public static final int BODY_LENGTH_OFFSET = PROBE_LENGTH + Byte.BYTES + Byte.BYTES;
    /**
     * 长度字段以字节计数，校验和不计入正文长度。
     */
    public static final int BODY_LENGTH_BYTES = Integer.BYTES;
    /**
     * 校验和保存 CRC32 的低十六位。
     */
    public static final int CHECKSUM_BYTES = Short.BYTES;


    /**
     * 魔术字
     */
    public static final int MAGIC_NUMBER = 0x65346A;

    /**
     * 版本
     */
    public static final byte VERSION = 1;

    /**
     * 头部总长度（不含数据）
     */
    public static final int HEADER_LENGTH = BODY_LENGTH_OFFSET + BODY_LENGTH_BYTES + CHECKSUM_BYTES;

    /**
     * 最大有效数据长度为 10 MiB
     */
    public static final int MAX_BODY_LENGTH = 10 * 1024 * 1024;

    /**
     * 最大包长度
     */
    public static final int MAX_FRAME_LENGTH = MAX_BODY_LENGTH + HEADER_LENGTH;

    /**
     * 获取校验和
     *
     * @param msgId      消息ID
     * @param magic      魔术字
     * @param version    版本
     * @param frameType  消息类型
     * @param dataLength body长度
     * @param body       数据体
     * @return 32位转16位
     * @author bokun
     * @since 2.0.1
     */
    public static short getCheckSum(long msgId, int magic, byte version, byte frameType, int dataLength, byte[] body) {
        CRC32 crc32 = new CRC32();
        crc32.update(Convert.longToBytes(msgId, ByteOrder.BIG_ENDIAN));
        crc32.update(Convert.intToBytes(magic, ByteOrder.BIG_ENDIAN));
        crc32.update(version);
        crc32.update(frameType);
        crc32.update(Convert.intToBytes(dataLength, ByteOrder.BIG_ENDIAN));
        crc32.update(body);
        return (short) crc32.getValue();
    }
}
