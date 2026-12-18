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
package io.github.lbkones.jaeger.spring.starter;

import com.alibaba.ttl.TransmittableThreadLocal;
import io.opentracing.Scope;
import io.opentracing.ScopeManager;
import io.opentracing.Span;

/**
 * TtlScopeManager
 *
 * @author bokun.li
 * @date 2025-05
 */
public class TtlScopeManager implements ScopeManager {
    final ThreadLocal<TtlScope> tlsScope = new TransmittableThreadLocal<>();


    public Scope activate(Span span) {
        return new TtlScope(this, span);
    }

    public Span activeSpan() {
        TtlScope scope = this.tlsScope.get();
        return scope == null ? null : scope.span();
    }
}
