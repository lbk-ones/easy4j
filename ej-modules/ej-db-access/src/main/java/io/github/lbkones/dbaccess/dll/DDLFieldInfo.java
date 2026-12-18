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
package io.github.lbkones.dbaccess.dll;

import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.dbaccess.dll.op.impl.sc.AbstractOpSqlCommands;
import io.github.lbkones.dbaccess.dll.op.impl.sc.CopyDbConfig;
import lombok.Data;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
public class DDLFieldInfo {
    @Desc("表名")
    private String tableName;

    @Desc("schema名")
    private String schema;

    @Desc("数据库类型")
    private String dbType;

    @Desc("数据库版本")
    private String dbVersion;

    @Desc("字段的类型")
    private Class<?> fieldClass;

    @Desc("字段名称，默认属性名称转下划线")
    private String name;

    @Desc("是否是主键")
    private boolean isPrimary;

    @Desc("是否递增,pg数据库自动关联序列")
    private boolean isAutoIncrement;

    @Desc("从哪个数开始递增")
    private int startWith;

    @Desc("每次递增多少，默认1")
    private int increment = 1;

    @Desc("字段类型")
    private String dataType;

    @Desc("长度")
    private int dataLength;

    @Desc("精度")
    private int dataDecimal;

    @Desc("数据类型元素通常会被解析为('xxx','xxx')")
    private String[] dataTypeAttr;

    @Desc("默认值")
    private String def;

    @Desc("整形默认值")
    private int defNum = -1;

    @Desc("时间是否是默认时间")
    private boolean defTime;

    @Desc("是否为空")
    private boolean isNotNull;

    @Desc("是否唯一")
    private boolean isUnique;

    @Desc("unique null是否也不能重复，默认是允许重复的")
    private boolean isUniqueNotNullDistinct;

    @Desc("generated always as (expr) 语法")
    private String generatedAlwaysAs;

    @Desc("generated always as (expr) 模式 virtual 、store等，mysql两个都支持 pg只支持store")
    private String generatedAlwaysAsModel;

    @Desc("generated always as (expr) 不允许返回null值")
    private boolean generatedAlwaysAsNotNull;

    @Desc("check约束，直接传入check括号里面的约束")
    private String check;

    @Desc("是否是单字段索引")
    private boolean isIndex;

    @Desc("自定义约束 比如 unique、not null、default")
    private String[] constraint;

    @Desc("字段注释")
    private String comment;

    @Desc("是否长文本")
    private boolean isLob = false;

    @Desc("是否是json类型字段")
    private boolean isJson = false;

    @Desc("生成字段列的约束")
    private boolean genConstraint;

    @Desc("内部使用字段,改字段所在索引名称")
    private String indexName;

    /**
     * 内部使用字段,字段信息解析自哪里 0 是默认 1是解析自数据库Meta信息
     * @see AbstractOpSqlCommands#copyDataSourceDDL(String[], String[], CopyDbConfig)
     */
    @Desc("内部使用字段,字段信息解析自哪里 0 是默认 1是解析自数据库Meta信息")
    private String source = "0";

    @Desc("内部使用字段 临时字符串，使用之后销毁")
    private String temp;

    @Desc("索引所在位置")
    private short indexSort;


}
