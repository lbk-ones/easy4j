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

/**
 * 服务发现和本地筛选后没有可用节点，保留既有 RPC 异常和重试标记语义。
 */
public class RpcNoProviderException extends RpcException {
    /**
     * 创建无候选节点的调用异常。
     *
     * @param message 包含本次服务、协议和版本的诊断信息
     */
    public RpcNoProviderException(String message) {
        super(message);
        setWillRetry(true);
    }
}
