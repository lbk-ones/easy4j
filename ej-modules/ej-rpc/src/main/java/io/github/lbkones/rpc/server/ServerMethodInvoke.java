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

import java.lang.reflect.InvocationTargetException;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.integrated.ServerInstanceInit;
import io.github.lbkones.rpc.serializable.SerializableFactory;
import java.util.List;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;


/**
 * 服务端方法调用
 *
 * @author bokun
 * @since 2.0.1
 */
@Slf4j
public class ServerMethodInvoke {
    private static final Map<String, Class<?>> cacheClass = new ConcurrentHashMap<>();
    private static final Map<List<Object>, Method> methodMap = new ConcurrentHashMap<>();
    private final Method exportedMethod;
    private final Object exportedInstance;
    private final boolean json;
    @Getter
    private final RpcRequest request;

    @Getter
    private final Transport transport;

    public ServerMethodInvoke(RpcRequest request, Transport transport_) {
        this(request, transport_, null, null, false);
    }

    public ServerMethodInvoke(RpcRequest request, Transport transport, Method method, Object instance, boolean json) {
        this.request = request;
        this.transport = transport;
        this.exportedMethod = method;
        this.exportedInstance = instance;
        this.json = json;
    }


    public RpcResponse invoke() {
        long msgId = transport.getMsgId();
        try {
            Method method = exportedMethod == null ? resolveMethod() : exportedMethod;
            Object instance = exportedInstance == null ? getClassInstance() : exportedInstance;
            if (instance == null) {
                return RpcResponse.error(msgId, RpcResponseStatus.INSTANCE_NOT_FOUND);
            }
            Object[] parameters = request.getParameters() == null ? new Object[0] : request.getParameters();
            if (parameters.length != method.getParameterCount()) {
                return RpcResponse.error(msgId, RpcResponseStatus.PARAM_MISSING);
            }
            if (json) {
                parameters = parameters.clone();
                var types = method.getGenericParameterTypes();
                for (int i = 0; i < types.length; i++) {
                    parameters[i] = SerializableFactory.convertJson(parameters[i], types[i]);
                }
            }
            Object invoke = ReflectUtil.invokeRaw(instance, method, parameters);
            return RpcResponse.success(msgId, invoke);
            // 下面这几个异常可以不用setUnknownException反正都是直接发送会客户端
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            return RpcResponse.error(msgId, RpcResponseStatus.RESOURCE_NOT_FOUND);
        } catch (InvocationTargetException exception) {
            return RpcResponse.error(msgId, RpcResponseStatus.INVOKE_EXCEPTION, exception.getCause());
        } catch (Throwable ex) {
            log.error("invoke error", ex);
            return RpcResponse.error(msgId, RpcResponseStatus.INVOKE_EXCEPTION, ex).setUnknownException(ex);
        }
    }

    public static Class<?> getClassByClassIdentify(String classIdentify) {
        if (StrUtil.isBlank(classIdentify)) return null;
        Class<?> re = null;
        switch (classIdentify) {
            case "int": {
                re = int.class;
                break;
            }
            case "byte": {
                re = byte.class;
                break;
            }
            case "short": {
                re = short.class;
                break;
            }
            case "double": {
                re = double.class;
                break;
            }
            case "float": {
                re = float.class;
                break;
            }
            case "boolean": {
                re = boolean.class;
                break;
            }
            case "long": {
                re = long.class;
                break;
            }
            case "char": {
                re = char.class;
                break;
            }
            case "void": {
                re = void.class;
                break;
            }
            default: {
                break;
            }
        }
        ;
        if (re != null) return re;
        return cacheClass.computeIfAbsent(classIdentify, e ->
                {
                    try {
                        return Class.forName(e);
                    } catch (ClassNotFoundException ex) {
                        return null;
                    }
                }
        );
    }

    private Method resolveMethod() throws ClassNotFoundException, NoSuchMethodException {
        Class<?> api = getClassByClassIdentify(request.getInterfaceIdentify());
        if (api == null) {
            throw new ClassNotFoundException();
        }
        String name = request.getMethodName();
        String[] types = request.getParameterTypes();
        if (types == null) {
            throw new NoSuchMethodException();
        }
        Class<?>[] parameters = Arrays.stream(types).map(ServerMethodInvoke::getClassByClassIdentify).toArray(Class<?>[]::new);
        if (Arrays.stream(parameters).anyMatch(Objects::isNull)) {
            throw new NoSuchMethodException();
        }
        List<Object> key = Arrays.asList(api, name, Arrays.asList(parameters));
        Method method = methodMap.computeIfAbsent(key, ignored -> {
            try {
                return api.getMethod(name, parameters);
            } catch (NoSuchMethodException e) {
                return null;
            }
        });
        if (method == null) {
            throw new NoSuchMethodException();
        }
        return method;
    }

    private Object getClassInstance() {
        ServerInstanceInit serverInstanceInit = IntegratedFactory.getServerInstanceInit();
        return serverInstanceInit.instance(request);
    }


}
