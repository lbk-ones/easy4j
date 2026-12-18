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
package io.github.lbkones.dubbo3;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.pure.text.StrUtil;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcException;
import org.apache.dubbo.rpc.service.GenericService;
import org.springframework.context.i18n.LocaleContextHolder;

/**
 * 消费端传递调用语言，在 Dubbo 完成响应后识别 Easy4j 业务错误。
 * 实例无请求级状态，同步调用和异步调用共用同一个完成回调。
 * 完成回调逆序执行，须在 Dubbo 的 RpcExceptionFilter 返回后再标记业务异常，
 * 否则异常会在回调中重新抛出并被异步框架包装，丢失业务分类。
 */
@Activate(group = CommonConstants.CONSUMER, order = -1)
public class ConsumerExceptionFilter implements Filter, Filter.Listener {

    /**
     * 保留上游显式传入的语言，缺省时使用 Spring 当前请求语言。
     *
     * @param invoker 消费端后续调用链
     * @param invocation 当前请求，可能已有语言附件
     * @return 下游返回的原始响应
     */
    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
        if (StrUtil.isBlank(invocation.getAttachment("i18n"))) {
            invocation.setAttachment("i18n", LocaleContextHolder.getLocale().toString());
        }
        return invoker.invoke(invocation);
    }

    /**
     * 远程失败结果转为业务类 RPC 异常，避免集群将其当成网络故障重试。
     * 泛化、本地和已有异常的响应沿用 Dubbo 原语义。
     *
     * @param response 已完成的响应
     * @param invoker 消费端调用链
     * @param invocation 本次调用的方法及附件
     */
    @Override
    public void onResponse(Result response, Invoker<?> invoker, Invocation invocation) {
        if (response.hasException() || invoker.getInterface() == GenericService.class
                || "local".equals(invoker.getUrl().getParameter("scope"))
                || invoker.getUrl().getParameter("injvm", false)
                || "injvm".equals(invoker.getUrl().getProtocol())) {
            return;
        }
        Object value = response.getValue();
        /*
         * 保留旧客户端把结果序列化成字符串的兼容路径，仅识别带 RPC 标记的错误包。
         * 普通字符串或带 code 字段的业务 JSON 仍按契约返回。
         */
        if (value instanceof String text && text.startsWith("{") && text.contains("rpcMethod")) {
            try {
                EasyResult<?> decoded = JSON.parseObject(text, EasyResult.class);
                if (decoded != null && StrUtil.isNotBlank(decoded.getRpcMethod())) {
                    value = decoded;
                }
            } catch (JSONException ignored) {
                return;
            }
        }
        if (value instanceof EasyResult<?> result && !result.isSuccess()) {
            String method = StrUtil.blankToDefault(result.getRpcMethod(),
                    invoker.getInterface().getName() + ":" + invocation.getMethodName());
            response.setException(new RpcException(RpcException.BIZ_EXCEPTION,
                    method + "#" + result.getMessage() + "#" + result.getCode()));
        }
    }

    /**
     * 调用链异常由 Dubbo 传递，不重新包装。
     *
     * @param failure 原始调用异常
     * @param invoker 当前消费端调用链
     * @param invocation 当前请求
     */
    @Override
    public void onError(Throwable failure, Invoker<?> invoker, Invocation invocation) {
    }
}
