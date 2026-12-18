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
package io.github.lbkones.rpc.exception;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;

/**
 * rpc 异常信息
 */
@Getter
public class RpcException extends RuntimeException {

    public long msgId;

    private boolean willRetry = false;

    public RpcException setMsgId(long msgId) {
        this.msgId = msgId;
        return this;
    }


    public RpcException setWillRetry(boolean willRetry) {
        this.willRetry = willRetry;
        return this;
    }

    public RpcException() {
    }

    public RpcException(String message) {
        super(message);
    }


    public RpcException(String message, Throwable throwable) {
        super(message, throwable);
    }

    public RpcException(Throwable cause) {
        super(cause);
    }

    public RpcException(String message, Throwable cause, boolean enableSuppression, boolean writableStackTrace) {
        super(message, cause, enableSuppression, writableStackTrace);
    }

}
