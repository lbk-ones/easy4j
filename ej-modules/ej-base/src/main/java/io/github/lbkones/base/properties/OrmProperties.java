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
package io.github.lbkones.base.properties;

import lombok.Data;

import java.util.List;

/**
 * ORM 全局覆盖项。空值由数据库访问模块使用操作自身的默认设置。
 */
@Data
public class OrmProperties {
    public static final String PREFIX = "easy4j.orm";

    /**
     * 是否加入spring当前事务,默认 true
     */
    private Boolean inTransaction;

    /**
     * 是否打印sql 默认true
     */
    private Boolean printSqlIs;

    /**
     * 默认只打印慢sql,如果需要打印全部sql，请改为false 默认true
     */
    private Boolean onlyPrintSlowSql;

    /**
     * 慢sql的定义时间
     */
    private Long slowSqlTime;

    /**
     * 字段名称是否转下划线
     */
    private Boolean fieldNameToUnderline;

    /**
     *  oracle的字段是否自动大写 默认自动大写
     */
    private Boolean oracleAutoUpperCase;

    /**
     * db2的字段是否自动大写 默认自动大写
     */
    private Boolean db2AutoUpperCase;

    /**
     * postgresql的字段是否自动小写 默认自动小写
     */
    private Boolean pgAutoLowerCase;

    /**
     * h2的字段是否自动大写 默认自动小写
     */
    private Boolean h2AutoUpperCase;

    /**
     * Oracle 写入策略，1 为逐条写入并回写主键，2 为批量写入且省略主键回写。
     */
    private Integer oracleWriteStrategy;

    /**
     * 要启动的plugin名称集合
     */
    private List<String> plugins;

    /**
     * 忽略tenant插件的的表名集合
     */
    private List<String> ignoreTenantIdTables;

    /**
     * 忽略tenant插件的的表前缀集合
     */
    private List<String> ignoreTenantIdTablePrefix;

    /**
     * 全局tenant字段的名称
     */
    private String globalTenantIdName;

    /**
     * 是否开启忽略字段转义，默认不开启
     */
    private Boolean ignoreEscape;

    /**
     * 开启 pageLimitPlugin 后单次分页允许的最大行数，超限直接拒绝。
     */
    private int maxPageSize = 1000;

    /**
     * 开启 queryTimeoutPlugin 后使用的 JDBC 语句超时，单位秒。
     */
    private int queryTimeoutSeconds = 30;
}
