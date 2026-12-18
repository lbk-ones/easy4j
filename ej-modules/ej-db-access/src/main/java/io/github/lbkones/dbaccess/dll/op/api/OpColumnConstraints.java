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
package io.github.lbkones.dbaccess.dll.op.api;

import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.op.OpContext;

import java.util.Objects;

/**
 * 约定各数据库方言如何将字段模型转换成列名、类型、默认值、约束和列定义。
 *
 * @author bokun.li
 */
public interface OpColumnConstraints extends IOpContext, IOpMatch {

    /**
     * 判断实现是否支持给定上下文的数据库方言。
     *
     * @param opContext 提供数据库类型和版本的操作上下文
     * @return 实现支持该数据库时返回 {@code true}
     */
    @Override
    boolean match(OpContext opContext);

    /**
     * 生成字段的数据类型之后使用的约束及方言属性。
     *
     * @param ddlFieldInfo 包含默认值、非空要求和约束的字段模型
     * @return 可以附加到列定义中的约束片段
     */
    String getColumnConstraints(DDLFieldInfo ddlFieldInfo);

    /**
     * 按方言和命名选项生成列的 SQL 标识符。
     *
     * @param ddlFieldInfo 提供原始名称的字段模型
     * @return 转义后的列名
     */
    String getFieldName(DDLFieldInfo ddlFieldInfo);

    /**
     * 根据字段属性生成 SQL 数据类型。
     *
     * @param ddlFieldInfo 提供 Java 类型、数据库类型及长度等属性的字段模型
     * @return 当前数据库使用的列类型文本
     */
    String getDataType(DDLFieldInfo ddlFieldInfo);

    /**
     * 比较经过公共类型和长度规范化的列类型。方言可以补充驱动对类型别名的特有映射，
     * 预览结果仍保留数据库报告的实际类型及模型声明的目标类型。
     *
     * @param actual JDBC 返回的类型，驱动未提供时可为空
     * @param desired 模型推导的类型，未指定时可为空
     * @return 两种类型对当前数据库等价时返回真
     */
    default boolean sameDataType(String actual, String desired) {
        return Objects.equals(actual, desired);
    }

    /**
     * 生成紧随类型、位于列约束之前的方言属性。
     *
     * @param ddlFieldInfo 待生成列定义的字段模型
     * @return 额外类型属性，未提供时为空
     */
    String getDataTypeExtra(DDLFieldInfo ddlFieldInfo);

    /**
     * 取得用于结构预览的默认值表达式。接口默认返回模型定义，方言可以覆盖此行为。
     *
     * @param field 待获取默认值的字段定义
     * @return 不含默认值关键字的表达式，未设置时为空
     */
    default String getDefaultExpression(DDLFieldInfo field) {
        return field.getDef();
    }

    /**
     * 将列名、数据类型、额外属性及约束合并为完整列定义。
     *
     * @param ddlFieldInfo 待生成的字段模型
     * @return 可用于建表或加列的列定义
     */
    String getCreateColumnSql(DDLFieldInfo ddlFieldInfo);


}
