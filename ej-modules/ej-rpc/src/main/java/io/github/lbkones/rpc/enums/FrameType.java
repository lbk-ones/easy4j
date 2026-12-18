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
package io.github.lbkones.rpc.enums;

import io.github.lbkones.rpc.codec.RpcDecoder;
import io.github.lbkones.rpc.exception.DecodeRpcException;
import lombok.Getter;

/**
 * 消息类型
 *
 * @author bokun
 * @since 2.0.1
 */
@Getter
public enum FrameType {
    /**
     * 空闲连接存活探测。
     */
    REQUEST_HEART((byte) 2, "心跳请求"),
    /**
     * 空闲连接探测应答。
     */
    RESPONSE_HEART((byte) 4, "心跳回复"),
    /**
     * V1 带调用元数据的请求。
     */
    CALL_REQUEST((byte) 5, "调用请求"),
    /**
     * V1 带序列化器标识的正常响应。
     */
    CALL_RESPONSE((byte) 6, "调用响应"),
    /**
     * V1 使用固定 JSON 编码的框架错误。
     */
    CALL_ERROR((byte) 7, "调用错误");
    private final byte frameType;
    private final String frameTypeDesc;

    FrameType(byte frameType, String frameTypeDesc) {
        this.frameType = frameType;
        this.frameTypeDesc = frameTypeDesc;
    }

    public static FrameType getByFrameType(byte frameType){
        for (FrameType value : FrameType.values()) {
            byte frameType1 = value.getFrameType();
            if(frameType == frameType1){
                return value;
            }
        }
        return null;
    }

}
