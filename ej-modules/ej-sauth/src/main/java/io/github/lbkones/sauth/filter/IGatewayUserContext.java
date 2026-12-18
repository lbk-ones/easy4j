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
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;

/**
 * 当关闭sauth模块之后，从网关获取用户信息
 *
 * @author bokun.li
 */
public interface IGatewayUserContext {

    UserContext handlerFilter(HttpServletRequest request, HttpServletResponse response, HandlerMethod handler);

    default String getUserContextName(){
        return SysConstant.SESSION_USER;
    }

}
