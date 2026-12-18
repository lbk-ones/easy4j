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
package io.github.lbkones.context.api.idempotent;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.context.THConstant;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Objects;

/**
 * Easy4jIdempotentKeyGenerator
 *
 * @author bokun.li
 * @date 2025-05
 */
public interface Easy4jIdempotentKeyGenerator {
    String generate(HttpServletRequest request);

    default String getRpcId(HttpServletRequest request) {
        Object header = request.getAttribute(THConstant.EASY4J_RPC_TRACE);
        return Objects.nonNull(header) ? ":" + Convert.toStr(header) : "";
    }

    default String getUri(HttpServletRequest request) {
        return request.getRequestURI();
    }
}
