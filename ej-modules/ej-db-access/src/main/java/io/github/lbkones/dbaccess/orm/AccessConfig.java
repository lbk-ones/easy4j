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
package io.github.lbkones.dbaccess.orm;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.dbaccess.dialect.DialectFactory;

import io.github.lbkones.dbaccess.orm.plugin.IObtainTenantId;
import io.github.lbkones.dbaccess.orm.plugin.IPlugin;
import lombok.Data;
import lombok.experimental.Accessors;

import javax.sql.DataSource;


import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Data
@Accessors(chain = true)
public class AccessConfig {


    // 数据源
    private DataSource dataSource;

    // 是否加入当前事务
    private boolean inTransaction = false;

    // 是否打印sql 默认打印
    private boolean printSqlIs = true;

    // 默认只打印慢sql
    private boolean onlyPrintSlowSql = true;

    // 多慢的sql算慢
    private long slowSqlTime = 1000L;

    // 字段名称是否转下划线
    private boolean fieldNameToUnderline = true;

    // oracle的字段是否自动大写 默认自动大写
    private boolean oracleAutoUpperCase = true;

    // db2的字段是否自动大写 默认自动大写
    private boolean db2AutoUpperCase = true;

    // postgresql的字段是否自动小写 默认自动小写
    private boolean pgAutoLowerCase = true;

    // h2的字段是否自动大写 默认自动小写
    private boolean h2AutoUpperCase = true;

    // oracle 写入策略 默认第一种
    // 1: 循环单条写入（带主键回写）
    // 2: insert into value () select x1,x2 from dual union all select x1,x2 from dual 这种写法不带回写
    private int oracleWriteStrategy = 1;

    // 手动添加的plugin 这个不用启用 直接可用
    private List<IPlugin> pluginList = new CopyOnWriteArrayList<>();

    // 租户ID获取方式
    private IObtainTenantId iObtainTenantId;

    // 忽略tenant的表名
    private List<String> ignoreTenantIdTables;

    // 忽略tenant的表前缀
    private List<String> ignoreTenantIdTablePrefix;

    // 全局tenant字段的名称
    private String globalTenantIdName;

    // 是否开启忽略字段转义，默认不开启
    private boolean ignoreEscape = false;


    public void addPlugin(IPlugin iPlugin) {
        if (iPlugin != null) {
            String name = iPlugin.getName();
            if (StrUtil.isNotBlank(name)) {
                if(!pluginList.contains(iPlugin)){
                    pluginList.add(iPlugin);
                }
            }
        }
    }



    public DataSource getDataSource() {
        DataSource dataSource1 = ContextHolder.getDataSource();
        if (dataSource1 != null) return dataSource1;
        return dataSource;
    }

    /**
     * 向驱动申请的每次结果集拉取行数，未指定时采用驱动默认值。
     */
    private Integer fetchSize;

    /**
     * 开启 pageLimitPlugin 后单次分页允许的最大行数，超限直接拒绝。
     */
    private int maxPageSize = 1000;

    /**
     * 开启 queryTimeoutPlugin 后使用的 JDBC 语句超时，单位秒。
     */
    private int queryTimeoutSeconds = 30;

    /**
     * SQL 构建期间复用当前操作已经识别的方言。独立读取时才借用连接，
     * 以免容量为一的连接池在持有事务连接时再次等待，或路由数据源沿用上一库的命名规则。
     *
     * @return 当前数据库类型，无数据源时返回空字符串
     * @throws AccessException 无法读取 JDBC 元数据
     */
    public String getDbType() {
        var route = ContextHolder.current();
        if (route != null && route.owner() == this) return route.dbType();
        var source = getDataSource();
        if (source == null) return "";
        var connection = org.springframework.jdbc.datasource.DataSourceUtils.getConnection(source);
        try {
            return DialectFactory.get(connection).getDbType();
        } finally {
            org.springframework.jdbc.datasource.DataSourceUtils.releaseConnection(connection, source);
        }
    }
}
