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
package io.github.lbkones.rpc.client;

import io.github.lbkones.rpc.server.RpcServer;
import io.github.lbkones.rpc.integrated.IntegratedFactory;

/**
 * 管理默认 RPC 客户端。首次调用时按当前集成配置创建客户端，关闭后可在下一次调用时重新创建。
 */
public class RpcClientFactory {
    /**
     * 按需创建的共享远程调用客户端。
     */
    private static RpcClient client;

    /**
     * 当前 Spring 应用导出的本地服务，供 URL 工具调用。
     */
    private static volatile RpcServer localServer;

    /**
     * 在服务导出完成及销毁时发布本地分发入口。
     */
    public static void setLocalServer(RpcServer server) {
        localServer = server;
    }

    /**
     * 返回已就绪的本地 RPC 服务端。
     */
    public static RpcServer getLocalServer() {
        return localServer;
    }

    /**
     * 取得当前可用客户端，旧实例关闭后按配置重建。
     */
    public static synchronized RpcClient getClient() {
        if (client == null || client.isClosed()) {
            client = new RpcClient(IntegratedFactory.getConfig());
        }
        return client;
    }

    /**
     * 关闭当前客户端并清空缓存。
     */
    public static synchronized void close() {
        if (client != null) {
            client.close();
            client = null;
        }
    }
}
