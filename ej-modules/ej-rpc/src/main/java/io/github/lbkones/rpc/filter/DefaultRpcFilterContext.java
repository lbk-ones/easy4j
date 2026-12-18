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
package io.github.lbkones.rpc.filter;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.rpc.domain.FilterAttributes;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.enums.ExecutorPhase;
import io.github.lbkones.rpc.enums.ExecutorSide;
import lombok.Getter;
import lombok.Setter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 调用上下文默认实现
 *
 * @author bokun
 * @since 2.0.1
 */
public class DefaultRpcFilterContext implements RpcFilterContext {

    boolean interrupted = false;
    RpcRequest rpcRequest;
    RpcResponse rpcResponse;
    Map<String, Object> attachment = new ConcurrentHashMap<>();
    Throwable exception;
    ExecutorSide executorSide;
    ExecutorPhase executorPhase;

    @Setter
    @Getter
    FilterAttributes filterAttributes;

    String callerIp;

    @Override
    public RpcRequest getRpcRequest() {
        return rpcRequest;
    }

    @Override
    public RpcResponse getRpcResponse() {
        return rpcResponse;
    }

    @Override
    public void setRpcRequest(RpcRequest rpcRequest) {
        this.rpcRequest = rpcRequest;
    }

    @Override
    public void setRpcResponse(RpcResponse rpcResponse) {
        this.rpcResponse = rpcResponse;
    }

    @Override
    public String getAttachment(String key) {
        return Convert.toStr(attachment.get(key));
    }

    @Override
    public Map<String, Object> getAttachment() {
        return attachment;
    }

    @Override
    public void setAttachment(String key, String value) {
        attachment.put(key, value);
    }

    @Override
    public Object getObjectAttachment(String key) {
        return attachment.get(key);
    }

    @Override
    public void setObjectAttachment(String key, Object object) {
        attachment.put(key, object);
    }

    @Override
    public Throwable getException() {
        return exception;
    }

    @Override
    public void setException(Throwable e) {
        exception = e;
    }

    @Override
    public ExecutorSide getExecutorSide() {
        return executorSide;
    }

    @Override
    public void setExecutorSide(ExecutorSide executorSide) {
        this.executorSide = executorSide;
    }

    @Override
    public ExecutorPhase getExecutorPhase() {
        return this.executorPhase;
    }

    @Override
    public void setExecutorPhase(ExecutorPhase executorPhase) {
        this.executorPhase = executorPhase;
    }

    @Override
    public String getCallerIp() {
        return callerIp;
    }

    @Override
    public void setCallerIp(String callerIp) {
        this.callerIp = callerIp;
    }

    @Override
    public boolean isInterrupted() {
        return interrupted;
    }

    @Override
    public void interrupted() {
        interrupted = true;
    }

}
