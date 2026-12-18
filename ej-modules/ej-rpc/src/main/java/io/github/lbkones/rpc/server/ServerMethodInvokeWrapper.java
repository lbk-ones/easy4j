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
package io.github.lbkones.rpc.server;

import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.utils.SpiUtils;

import java.util.Comparator;
import java.util.List;

public class ServerMethodInvokeWrapper {

    final ServerMethodInvoke serverMethodInvoke;
    private final boolean handlerRequest;
    List<ServerHandler> serverHandlerList;

    public ServerMethodInvokeWrapper(ServerMethodInvoke serverMethodInvoke) {
        this(serverMethodInvoke, serverMethodInvoke.getRequest().mayBeHandler());
    }

    ServerMethodInvokeWrapper(ServerMethodInvoke serverMethodInvoke, boolean handlerRequest) {
        this.serverMethodInvoke = serverMethodInvoke;
        this.handlerRequest = handlerRequest;
        serverHandlerList = SpiUtils.load(ServerHandler.class);
        serverHandlerList.sort(Comparator.comparing(ServerHandler::getPriority));
    }

    public RpcResponse invoke() {
        RpcResponse invoke = null;
        RpcRequest request = serverMethodInvoke.getRequest();
        Transport transport = serverMethodInvoke.getTransport();
        if (handlerRequest) {
            String msgError = "";
            for (ServerHandler serverHandler : serverHandlerList) {
                if (serverHandler.support(request, transport)) {
                    try {
                        invoke = serverHandler.handler(request, transport);
                    } catch (Throwable e2) {
                        msgError = e2.getMessage();
                    }
                    break;
                }
            }
            if (invoke == null) {
                invoke = RpcResponse.error(transport.getMsgId(), RpcResponseStatus.SERVER_HANDLER_NOT_FOUND_ERROR, msgError);
            }
        } else {
            invoke = serverMethodInvoke.invoke();
        }
        return invoke;
    }
}
