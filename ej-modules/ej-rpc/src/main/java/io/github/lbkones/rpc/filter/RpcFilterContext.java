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

import io.github.lbkones.rpc.domain.FilterAttributes;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.enums.ExecutorPhase;
import io.github.lbkones.rpc.enums.ExecutorSide;

import java.util.Map;

/**
 * RPC 过滤器上下文（封装全量上下文信息）
 * <p>
 * 客户端：
 * 拦截开始
 * 拦截返回
 * <p>
 * 服务端：
 * 拦截开始
 * 拦截返回
 */
public interface RpcFilterContext {


    /**
     * 获取请求对象（可修改）
     */
    RpcRequest getRpcRequest();

    /**
     * 响应结果（可修改）
     * 客户端：有了就代表客户端已经接受到服务端的信息，
     * 服务端：有了就代表服务端已经执行完逻辑并有了结果
     */
    RpcResponse getRpcResponse();


    void setRpcRequest(RpcRequest rpcRequest);

    void setRpcResponse(RpcResponse rpcResponse);

    /**
     * 附件（透传信息，如 Token、TraceID）
     *
     * @param key
     */
    String getAttachment(String key);

    Map<String, Object> getAttachment();

    Object getObjectAttachment(String key);

    void setObjectAttachment(String key, Object object);

    void setAttachment(String key, String value);

    // 异常信息
    Throwable getException();

    /**
     * 上下文的异常只能记录一次，且在onError回放一次
     */
    void setException(Throwable e);


    ExecutorSide getExecutorSide();

    void setExecutorSide(ExecutorSide executorSide);

    /**
     * 返回执行阶段，客户端，服务端
     */
    ExecutorPhase getExecutorPhase();

    void setExecutorPhase(ExecutorPhase executorPhase);

    String getCallerIp();

    void setCallerIp(String callerIp);


    /**
     * 是否被打断,如果被打断那么必须调用 setRpcResponse 设置返回值，如果没返回值那么打断不生效
     */
    boolean isInterrupted();

    /**
     * 打断
     */
    void interrupted();

    FilterAttributes getFilterAttributes();

    void setFilterAttributes(FilterAttributes filterAttributes);



}