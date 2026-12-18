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

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.pure.text.StrUtil;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.service.GenericService;
import org.apache.dubbo.rpc.support.RpcUtils;
import org.springframework.context.i18n.LocaleContextHolder;

import java.lang.reflect.Type;
import java.util.Locale;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/**
 * 在服务端将 EasyResult 契约中的业务异常翻译为调用方语言。
 * 过滤器由 Dubbo 并发复用，语言取自当前调用附件，不依赖完成回调线程的状态。
 */
@Activate(group = CommonConstants.PROVIDER, order = 10)
public class ProviderExceptionFilter implements Filter, Filter.Listener {

    /**
     * 交给 Dubbo 执行实际调用，保留原来的异步结果及附件。
     *
     * @param invoker 服务端后续调用链
     * @param invocation 当前请求
     * @return Dubbo 原始响应
     */
    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
        return invoker.invoke(invocation);
    }

    /**
     * 仅当契约允许返回 EasyResult 时转换已完成的业务异常。
     * 泛化调用、非业务异常及其他返回类型继续由 Dubbo 处理。
     *
     * @param response 已完成的业务响应
     * @param invoker 服务端调用链
     * @param invocation 包含调用语言的请求
     */
    @Override
    public void onResponse(Result response, Invoker<?> invoker, Invocation invocation) {
        if (!response.hasException() || invoker.getInterface() == GenericService.class) {
            return;
        }
        Throwable failure = response.getException();
        while ((failure instanceof CompletionException || failure instanceof ExecutionException)
                && failure.getCause() != null) {
            failure = failure.getCause();
        }
        if (!(failure instanceof EasyException)) {
            return;
        }
        Type[] types = RpcUtils.getReturnTypes(invocation);
        if (types == null || types.length == 0 || types[0] != EasyResult.class) {
            return;
        }

        /*
         * 兼容历史的 zh_CN、语言短码和 BCP 47 标签，非法输入退回本地语言。
         * 仅发送可公开的业务提示，不将服务器堆栈或内部原因附在响应中。
         */
        String tag = invocation.getAttachment("i18n");
        Locale locale = StrUtil.isBlank(tag) ? Locale.ROOT : Locale.forLanguageTag(tag.replace('_', '-'));
        EasyResult<Object> error = EasyResult.toI18n(failure,
                locale.getLanguage().isEmpty() ? LocaleContextHolder.getLocale() : locale);
        error.setRpcMethod(invoker.getInterface().getName() + ":" + invocation.getMethodName());
        response.setException(null);
        response.setValue(error);
    }

    /**
     * 调用链本身失败时保留 Dubbo 原异常，避免干扰超时、限流和重试判断。
     *
     * @param failure 调用链异常
     * @param invoker 服务端调用链
     * @param invocation 当前请求
     */
    @Override
    public void onError(Throwable failure, Invoker<?> invoker, Invocation invocation) {
    }
}
