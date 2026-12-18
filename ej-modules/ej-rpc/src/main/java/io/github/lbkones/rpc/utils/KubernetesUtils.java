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
package io.github.lbkones.rpc.utils;

import io.github.lbkones.pure.text.StrUtil;

/**
 * 依据容器启动时注入的服务主机和端口判断是否启用 Kubernetes 主机名解析。
 */
public class KubernetesUtils {
    /**
     * Kubernetes 在容器中注入的服务主机环境变量。
     */
    static final String SERVICE_HOST_ENV = "KUBERNETES_SERVICE_HOST";
    /**
     * Kubernetes 在容器中注入的服务端口环境变量。
     */
    private static final String SERVICE_PORT_ENV = "KUBERNETES_SERVICE_PORT";


    public static final Boolean KUBERNETES_MODE = !StrUtil.isEmpty(System.getenv(SERVICE_HOST_ENV))
            && !StrUtil.isEmpty(System.getenv(SERVICE_PORT_ENV));

    /**
     * 读取当前进程启动后首次检测到的 Kubernetes 标志。
     *
     * @return 主机和端口均非空时返回真
     */
    public static boolean isKubernetesMode() {
        return KUBERNETES_MODE;
    }

}
