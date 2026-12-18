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

import io.github.lbkones.pure.text.StrUtil;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * RPC 响应对象
 * 如果rpc提供方出现异常
 */
@Data
@Accessors(chain = true)
public class RpcResponse implements Serializable {

    public static final long ERROR_MSG_ID = -1;

    /**
     * 对应的请求ID
     */
    private long msgId;

    /**
     * 响应状态CODE
     *
     * @see RpcResponseStatus
     */
    private int code;

    /**
     * 对应结果
     */
    private Object result;

    /**
     *
     */
    private String message;

    /**
     * 响应时间戳
     */
    private long timestamp;

    /**
     * 响应时间戳
     */
    private long cost;

    /**
     * 调用的时候出现未知异常，不会被序列化到客户端
     */
    @JsonIgnore
    private transient Throwable unknownException;

    @JsonIgnore
    private transient boolean jsonResult;

    public static RpcResponse of(long msgId, RpcResponseStatus status, Object result) {
        RpcResponse rpcResponse = new RpcResponse();
        rpcResponse.setCode(status.getCode());
        rpcResponse.setResult(result);
        rpcResponse.setMsgId(msgId);
        rpcResponse.setMessage(status.getMsg());
        rpcResponse.setTimestamp(LocalDateTime.now().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        return rpcResponse;
    }

    public static RpcResponse success(long msgId) {
        RpcResponse rpcResponse = new RpcResponse();
        rpcResponse.setCode(RpcResponseStatus.SUCCESS.getCode());
        rpcResponse.setResult(null);
        rpcResponse.setMsgId(msgId);
        rpcResponse.setMessage(RpcResponseStatus.SUCCESS.getMsg());
        rpcResponse.setTimestamp(LocalDateTime.now().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        return rpcResponse;
    }

    public static RpcResponse success(long msgId, Object result) {
        RpcResponse rpcResponse = new RpcResponse();
        rpcResponse.setCode(RpcResponseStatus.SUCCESS.getCode());
        rpcResponse.setResult(result);
        rpcResponse.setMsgId(msgId);
        rpcResponse.setMessage(RpcResponseStatus.SUCCESS.getMsg());
        rpcResponse.setTimestamp(LocalDateTime.now().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        return rpcResponse;
    }

    public static RpcResponse error(long msgId, RpcResponseStatus status) {
        RpcResponse rpcResponse = new RpcResponse();
        rpcResponse.setCode(status.getCode());
        rpcResponse.setResult(null);
        rpcResponse.setMsgId(msgId);
        rpcResponse.setMessage(status.getMsg());
        rpcResponse.setTimestamp(LocalDateTime.now().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        return rpcResponse;
    }

    public static RpcResponse error(long msgId, RpcResponseStatus status, String message) {
        RpcResponse rpcResponse = new RpcResponse();
        rpcResponse.setCode(status.getCode());
        rpcResponse.setResult(null);
        rpcResponse.setMsgId(msgId);
        if (StrUtil.isNotBlank(message)) {
            rpcResponse.setMessage(message);
        } else {
            rpcResponse.setMessage(status.getMsg());
        }
        rpcResponse.setTimestamp(LocalDateTime.now().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        return rpcResponse;
    }

    public static RpcResponse error(long msgId, RpcResponseStatus status, Throwable throwable) {
        RpcResponse rpcResponse = new RpcResponse();
        rpcResponse.setCode(status.getCode());
        rpcResponse.setResult(null);
        rpcResponse.setMsgId(msgId);
        if (throwable != null) {
            rpcResponse.setMessage(throwable.getMessage());
        }
        rpcResponse.setTimestamp(LocalDateTime.now().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        return rpcResponse;
    }


}
