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
package io.github.lbkones.mybatisplus.codegen.servlet.ast;

import lombok.Data;

@Data
public class ClassApi {

    // 前缀
    private String prefix;

    // 路径
    private String path;

    // 全路径
    private String url;

    // 简单介绍
    private String summary;

    // 描述
    private String description;

    @Override
    public String toString() {
        return "ClassApi{" +
                "prefix='" + prefix + '\'' +
                ", path='" + path + '\'' +
                ", url='" + url + '\'' +
                ", summary='" + summary + '\'' +
                ", description='" + description + '\'' +
                '}';
    }
}
