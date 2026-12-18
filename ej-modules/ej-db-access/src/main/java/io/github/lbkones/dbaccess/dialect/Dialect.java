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
package io.github.lbkones.dbaccess.dialect;

/**
 * ORM 和 DDL 共用的数据库方言。元数据操作由当前连接承载，
 * 仅构造分页查询时可通过 {@link PageDialect} 使用独立的分页规则。
 */
public interface Dialect extends SchemaMetaDialect, PageDialect {

    /**
     * 声明当前数据库是否允许通过 JDBC 请求并回填生成键。
     *
     * @return 默认沿用 JDBC 生成键行为，不能可靠返回自增值的方言可关闭
     */
    default boolean supportsGeneratedKeys() {
        return true;
    }

    /**
     * 转义
     * @param name
     */
    String escape(String name);

    /**
     * 拆分转义
     * @param name
     * @param comma
     * @return
     */
    String splitEscape(String name,String comma);

    /**
     * 强制转义
     * @param name
     * @return
     */
    String forceEscape(String name);

    /**
     * 解转义
     * @param name
     */
    String unescape(String name);

    /**
     * 拆分解转义
     * @param name
     */
    String splitUnescape(String name,String comma);



    /**
     * 获取当前传入连接的数据库名称
     * @return
     */
    String getConnectionCatalog();

    /**
     * 获取当前传入连接的schema名称
     * @return
     */
    String getConnectionSchema();


    /**
     * 通过不同数据库来判断当前字段类型是否是 lob(大文本)类型
     *
     * @param typeName
     * @return
     */
    boolean isLob(String typeName);


    /**
     * 按当前产品的字段声明和列宽规则反向推断 Java 类型。
     *
     * @param typeName JDBC 类型名，可附带井号分隔的列宽，例如 BIT#1
     * @return 列对应的 Java 类型，无法识别时返回 null
     */
    Class<?> getJavaClassByTypeNameAndDbType(String typeName);


    /**
     * 通过不同数据库来判断当前字段类型是否是 json类型
     *
     * @param typeName
     * @return
     */
    boolean isJson(String typeName);


    /**
     * 字符串时间转为带函数的字符串
     * @param str
     * @return
     */
    String strConvertToDate(String str);

    /**
     * 获取默认时间 yyyy-MM-dd Hh24:mi:ss这种
     * @return
     */
    String getDefaultDateTime();

}
