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

import java.util.List;

/**
 * 约定方言如何生成建表、索引和注释语句，并提供注释原文供结构预览使用。
 *
 * @author bokun.li
 */
public interface OpDdlCreateTable  extends IOpContext,IOpMatch  {
    /**
     * 按当前表模型生成建表 SQL。
     *
     * @return 建表语句
     */
    String getCreateTableDDL();

    /**
     * 取得需要在建表完成后单独执行的注释语句。
     *
     * @return 表及字段注释语句列表，部分方言在建表语句中内联注释
     */
    List<String> getCreateTableComments();

    /**
     * 获取单条表注释语句。接口默认返回空字符串，由支持独立注释的方言实现覆盖。
     *
     * @return 表注释 SQL，没有独立注释语句时为空字符串
     */
    default String getTableComment() {
        return "";
    }

    /**
     * 读取表注释原文，供跨方言结构比对使用。
     *
     * @return 表注释原文，接口默认返回 {@code null}
     */
    default String getTableComments() {
        return null;
    }

    /**
     * 读取字段注释原文，供跨方言结构比对使用。
     *
     * @param field 提供注释的字段模型
     * @return 字段注释原文
     */
    default String getFieldComments(DDLFieldInfo field) {
        return field.getComment();
    }

    /**
     * 生成指定字段可以独立执行的注释语句。
     *
     * @param ddlFieldInfo 提供字段位置和注释原文的定义
     * @return 字段注释 SQL，无法独立生成时为空
     */
    String getFieldComment(DDLFieldInfo ddlFieldInfo);

    /**
     * 收集表模型中声明的索引语句。
     *
     * @return 按模型顺序生成的索引 SQL 列表
     */
    List<String> getIndexList();

    /**
     * 提供默认的方言匹配规则，具体实现可以覆盖。
     *
     * @param opContext 提供数据库类型的操作上下文
     * @return 默认实现返回 {@code false}，由具体方言声明是否支持
     */
    @Override
    default boolean match(OpContext opContext) {
        return false;
    }
}
