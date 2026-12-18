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
package io.github.lbkones.rpc.domain;

import io.github.lbkones.rpc.enums.FrameType;
import io.github.lbkones.rpc.utils.Sequence;
import io.github.lbkones.rpc.utils.SequenceUtils;
import lombok.Data;
import lombok.experimental.Accessors;

/**
 * frameType 和 body 是必填的
 */
@Data
@Accessors(chain = true)
public class Transport {

    /**
     * 魔术字
     */
    private int magic;
    /**
     * 版本
     */
    private byte version;
    /**
     * 消息类型
     */
    private byte frameType;
    /**
     * body的数据长度
     */
    private int dataLength;
    /**
     * 校验和2字节
     */
    private short checkSum;
    /**
     * 消息ID
     */
    private long msgId;

    /**
     * body体
     */
    private byte[] body = new byte[0];

    public static Transport of(FrameType frameType, byte[] body) {
        return new Transport()
                .setMsgId(SequenceUtils.gen())
                .setFrameType(frameType.getFrameType())
                .setBody(body);
    }

    public static Transport of(FrameType frameType) {
        return new Transport()
                .setMsgId(SequenceUtils.gen())
                .setFrameType(frameType.getFrameType());
    }

    @Override
    public String toString() {
        return "Transport{" +
                "msgId=" + msgId +
                ",magic=" + magic +
                ", version=" + version +
                ", frameType=" + frameType +
                ", dataLength=" + dataLength +
                ", checkSum=" + checkSum +
                '}';
    }
}
