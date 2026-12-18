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
package io.github.lbkones.sauth.filter;

import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.context.api.user.UserContext;
import io.github.lbkones.pure.text.StrUtil;
import jakarta.servlet.http.HttpServletRequest;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static io.github.lbkones.sauth.filter.Easy4jSecurityFilterInterceptor.bindUserContext;

/**
 * 网关用户信息提取工具
 *
 * @author bokun.li
 */
public class GateWayFilterUtils {

    /**
     * 给网关过来的用户信息单独处理,取header中的信息重新组装成 UserContext 并放到上下文和请求属性去
     *
     * @param supplier
     * @see io.github.lbkones.scopenfeign.PublicHeaders#initHeader(Object)
     */
    public static void bindUserCtxFromGateway(Supplier<UserContext> supplier,String userContextKey,HttpServletRequest request) {
        if (supplier == null || request == null) return;
        // 如果是从网关过来之后，再调了其他服务，如果通过网关掉的，那么未作header头限制的规则则会自动转发，不通过网关调用的，也会直接携带过去
        // 只在网关哪里获取一次用户信息之后，用户信息则放到请求头一直转递
        UserContext userContext = fromRequest(request);
        if (userContext == null) {
            userContext = supplier.get();
        }
        if (userContext != null) {
            bindUserContext(userContext);
            request.setAttribute(StrUtil.blankToDefault(userContextKey, SysConstant.SESSION_USER), userContext);
        }
    }


    public static UserContext fromRequest(HttpServletRequest request) {
        UserContext userContext = new UserContext();
        AtomicBoolean has = new AtomicBoolean(false);
        userContext.keysVisitor((s, s2) -> {
            String header = request.getHeader(s);
            if (StrUtil.isNotBlank(header)) {
                if(!has.get()){
                    has.set(true);
                }
                userContext.set(s, header);
            }
        });
        return has.get() ? userContext : null;
    }


}
