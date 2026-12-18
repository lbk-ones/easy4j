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

import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.enums.FrameType;
import io.github.lbkones.rpc.exception.DecodeRpcException;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ReplayingDecoder;
import lombok.extern.slf4j.Slf4j;

import java.io.ByteArrayInputStream;
import java.io.ObjectInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.CRC32;

/**
 * rpc解码器
 *
 * @author bokun
 * @since 2.0.1
 */
@Slf4j
public class RpcDecoder extends ReplayingDecoder<RpcDecoder.State> {

    public RpcDecoder() {
        super(State.MSGID);
    }

    enum State {
        MSGID,
        MAGIC,
        VERSION,
        MSGTYPE,
        DATALENGTH,
        CHECKSUM,
        BODY
    }

    int magic;
    int dataLength;
    short checkSum;
    byte version;
    byte frameType;
    long msgId;
    byte[] body;

    /**
     * 解析一个包 这个decode 会被多次调用 多次回放
     *
     * @param ctx
     * @param in
     * @param out
     * @throws Exception
     */
    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) throws Exception {
        switch (state()) {
            case MSGID:
                msgId = in.readLong();
                checkpoint(State.MAGIC);
                break;
            case MAGIC:
                magic = in.readInt();
                if (Codec.MAGIC_NUMBER != magic) {
                    throw new DecodeRpcException("illegal packet [magic] " + magic).setMsgId(msgId);
                }
                checkpoint(State.VERSION);
                break;
            case VERSION:
                version = in.readByte();
                if (Codec.VERSION != version) {
                    throw new DecodeRpcException("illegal packet [version] " + version).setMsgId(msgId);
                }
                checkpoint(State.MSGTYPE);
                break;
            case MSGTYPE:
                frameType = in.readByte();
                FrameType byFrameType = FrameType.getByFrameType(frameType);
                if (null == byFrameType) {
                    throw new DecodeRpcException("illegal packet [frameType] " + frameType).setMsgId(msgId);
                }
                checkpoint(State.DATALENGTH);
                break;
            case DATALENGTH:
                dataLength = in.readInt();
                if (dataLength < 0 || dataLength > Codec.MAX_BODY_LENGTH) {
                    throw new DecodeRpcException("illegal packet [dataLength] " + dataLength).setMsgId(msgId);
                }
                checkpoint(State.CHECKSUM);
                break;
            case CHECKSUM:
                checkSum = in.readShort();
                checkpoint(State.BODY);
                break;
            case BODY:
                body = new byte[dataLength];
                if (dataLength > 0) {
                    in.readBytes(body);
                }
                short b = Codec.getCheckSum(msgId, magic, version, frameType, body.length, body);
                if (checkSum != b) {
                    throw new DecodeRpcException("illegal packet [checksum]" + checkSum).setMsgId(msgId);
                }
                Transport build = new Transport()
                        .setMagic(magic)
                        .setVersion(version)
                        .setMsgId(msgId)
                        .setFrameType(frameType)
                        .setDataLength(dataLength)
                        .setCheckSum(checkSum)
                        .setBody(body);
                // fireChannelRead
                out.add(build);
                checkpoint(State.MSGID);
                break;
            default:
                break;
        }
    }
}