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
import java.util.List;

/**
 * 类解析结果封装
 */
@Data
public class ClassParseResult {
    private String className;
    /**
     * 表名（@Table注解的name属性）
     */
    private String tableName;
    /**
     * Schema中文描述（@Schema注解的description属性）
     */
    private String schemaDesc;
    /**
     * 主键字段名（@TableId标注的字段）
     */
    private String tableIdFieldName;
    /**
     * 所有字段信息
     */
    private List<ClassField> fields;
    /**
     * 所有Controller的api
     */
    private List<String> allApiUrl;
}

