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
package io.github.lbkones.rpc.integrated;

import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.server.ServerMethodInvoke;

public class DefaultServerInstanceInit implements ServerInstanceInit {

    public static final DefaultServerInstanceInit INSTANCE = new DefaultServerInstanceInit();


    public DefaultServerInstanceInit() {
    }

    @Override
    public Object instance(RpcRequest request) {
        String classIdentify = request.getInterfaceIdentify();
        return ReflectUtil.newInstanceIfPossible(ServerMethodInvoke.getClassByClassIdentify(classIdentify));
    }
}