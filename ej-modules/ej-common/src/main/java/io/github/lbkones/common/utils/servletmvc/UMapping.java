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
package io.github.lbkones.common.utils.servletmvc;
import io.github.lbkones.pure.io.MimeType;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(value = {ElementType.METHOD,ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface UMapping {


    /**
     * 路径按段匹配，可用 {name} 捕获单个路径段。
     */
    String url() default "";

    /**
     * 匹配请求方法。省略时匹配 MethodType 声明的所有 HTTP 方法。
     */
    MethodType method() default MethodType.ANY;

    /**
     * 返回content-type 默认 json
     */
    MimeType returnContentType() default MimeType.APPLICATION_JSON;



}
