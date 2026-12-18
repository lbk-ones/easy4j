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

import io.github.lbkones.pure.text.StrUtil;

public enum ViewEngine {
    THYMELEAF,
    FREEMARKER;
    public static ViewEngine of(String type) {

        ViewEngine[] values = ViewEngine.values();
        for (ViewEngine value : values) {
            if (StrUtil.equalsIgnoreCase(value.name(), StrUtil.trim(type))) {
                return value;
            }
        }
        throw new IllegalArgumentException("不支持的模板引擎 " + type);
    }
}
