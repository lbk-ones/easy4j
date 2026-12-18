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
package io.github.lbkones.rpc.monitor;

import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.exception.RpcNoProviderException;
import io.github.lbkones.rpc.exception.RpcNotSentException;
import io.github.lbkones.rpc.exception.RpcOutcomeUnknownException;
import io.github.lbkones.rpc.exception.RpcTimeoutException;
import io.github.lbkones.rpc.heart.NodeHeartbeatInfo;

import java.util.Map;
import java.util.function.Supplier;

/**
 * RPC 的本地观测入口。实现可由 Spring 注入，也可随独立 RPC 配置传入。
 * 调用线程仅提交结果和耗时，采集器负责并发聚合及后台持久化。
 */
public interface RpcObserver {
    RpcObserver NONE = new RpcObserver() {};

    /**
     * 描述采集位置和完成语义，便于分别查询业务处理、发送尝试和本地调用。
     */
    enum Kind { SERVER, CLIENT, LOCAL_SERVER, LOCAL_CLIENT, ATTEMPT, RETRY, FAILOVER, SEND, TRANSPORT }

    /**
     * 描述有限的 RPC 结果类别，用于控制统计维度和区分失败原因。
     */
    enum Result { SUCCESS, FAILURE, TIMEOUT, NOT_SENT, UNKNOWN, NO_PROVIDER, REJECTED, DECODE, WRITE_FAILURE }

    /**
     * 记录一次完成事件。可并发调用，具体实现应避免在此方法内执行 I/O。
     *
     * @param service 提供方服务名，无法解析时可为空
     * @param instance 提供方监听实例标识，消费侧为空并由采集器补全
     * @param kind 观测位置及事件类型
     * @param result RPC 结果分类
     * @param nanos 本次耗时，单位纳秒，无耗时的事件使用负数
     */
    default void record(String service, String instance, Kind kind, Result result, long nanos) {
    }

    /**
     * 登记监听实例的心跳快照读取方式。服务关闭时执行返回的注销动作。
     *
     * @param instance 包含地址和启动标识的监听实例身份
     * @param snapshot 在后台调用的读取函数，按服务名返回当前心跳
     * @return 可执行一次的注销动作
     */
    default Runnable register(String instance, Supplier<Map<String, NodeHeartbeatInfo>> snapshot) {
        return () -> {};
    }

    /**
     * 在业务请求结束时记录结果，探活和内部处理器调用从业务统计中排除。
     *
     * @param observer 当前应用的观测器
     * @param request 原始 RPC 请求，允许为空
     * @param service 已解析的提供方服务名
     * @param instance 当前提供方实例标识，消费侧为空
     * @param kind 当前调用口径
     * @param invocation 原有的同步调用逻辑
     * @return 原调用返回的响应
     * @throws RuntimeException 原调用产生的异常
     */
    static RpcResponse measure(RpcObserver observer, RpcRequest request, String service, String instance,
                               Kind kind, Supplier<RpcResponse> invocation) {
        if (observer == NONE || request == null || request.mayBeHandler()) {
            return invocation.get();
        }
        long start = System.nanoTime();
        RpcResponse response = null;
        Throwable failure = null;
        try {
            response = invocation.get();
            return response;
        } catch (RuntimeException | Error e) {
            failure = e;
            throw e;
        } finally {
            publish(observer, service, instance, kind, classify(response, failure), System.nanoTime() - start);
        }
    }

    /**
     * 分发指标并隔离采集器故障，保证观测不改变原调用结果。
     *
     * @param observer 当前应用的观测器
     * @param service 提供方服务名，无法解析时可为空
     * @param instance 提供方实例标识，消费侧为空
     * @param kind 观测位置及事件类型
     * @param result RPC 结果分类
     * @param nanos 耗时纳秒数，无耗时时使用负数
     */
    static void publish(RpcObserver observer, String service, String instance, Kind kind, Result result, long nanos) {
        try {
            observer.record(service, instance, kind, result, nanos);
        } catch (RuntimeException ignored) {
            /*
             * 采集器自行报告健康状态，此处保留业务线程上的返回值或原始异常。
             */
        }
    }

    /**
     * 使用现有传输异常或 RPC 响应码识别调用结果。
     *
     * @param response RPC 响应，未得到响应时为空
     * @param failure 调用抛出的异常，正常返回时为空
     * @return 用于窗口统计的有限结果分类
     */
    static Result classify(RpcResponse response, Throwable failure) {
        if (failure instanceof RpcTimeoutException) return Result.TIMEOUT;
        if (failure instanceof RpcNotSentException) return Result.NOT_SENT;
        if (failure instanceof RpcOutcomeUnknownException) return Result.UNKNOWN;
        if (failure instanceof RpcNoProviderException) return Result.NO_PROVIDER;
        if (response == null || failure != null) return Result.FAILURE;
        if (response.getCode() == RpcResponseStatus.RESOURCE_EXHAUSTED.getCode()) return Result.REJECTED;
        if (response.getCode() == RpcResponseStatus.DECODE_ERROR.getCode()) return Result.DECODE;
        if (response.getCode() == RpcResponseStatus.INSTANCE_NOT_FOUND.getCode()) return Result.NO_PROVIDER;
        return RpcResponseStatus.isSuccess(response.getCode()) ? Result.SUCCESS : Result.FAILURE;
    }
}
