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
package easy4j.infra.common.utils;

import easy4j.infra.common.enums.DbType;

import java.util.Set;

/**
 * 保留早期应用引用的包名、静态字段和方法，识别规则统一由 ej-pure 的 JDBC 工具负责。
 * 旧字段仍可读写以维持二进制兼容，修改它们不会改变共享的识别规则。
 *
 * @see io.github.lbkones.pure.jdbc.SqlType
 */
public final class SqlType {
    public static String datatype1 = DbType.MYSQL.getDb();
    public static String datatype2 = DbType.ORACLE.getDb();
    public static String datatype3 = DbType.SQL_SERVER.getDb();
    public static String datatype4 = DbType.H2.getDb();
    public static String datatype5 = DbType.POSTGRE_SQL.getDb();
    public static String datatype6 = DbType.DB2.getDb();

    /**
     * 保留原来的公开无参构造器，本类不持有连接或实例状态。
     */
    public SqlType() {
    }

    /**
     * 兼容旧版按地址或名称获取产品标识的调用。
     *
     * @param url 地址或名称，可为空
     * @return 规范产品标识，未识别时为 null
     */
    public static String getDataTypeByUrl(String url) {
        return io.github.lbkones.pure.jdbc.SqlType.getDataTypeByUrl(url);
    }

    /**
     * 获取原有连接池使用的校验语句。
     *
     * @param url 地址或名称，可为空
     * @return 校验语句，未识别时为 null
     */
    public static String getValidateSqlByUrl(String url) {
        return io.github.lbkones.pure.jdbc.SqlType.getValidateSqlByUrl(url);
    }

    /**
     * 保留旧入口向 Oracle 应用返回的驱动类名，包装协议仍采用外层驱动。
     *
     * @param url 地址或名称，可为空
     * @return 驱动类全名，未识别时为 null
     */
    public static String getDriverClassNameByUrl(String url) {
        String driver = io.github.lbkones.pure.jdbc.SqlType.getDriverClassNameByUrl(url);
        return "oracle.jdbc.OracleDriver".equals(driver) ? "oracle.jdbc.driver.OracleDriver" : driver;
    }

    /**
     * 按旧版名称获取校验语句。
     *
     * @param name 数据库名称，可为空
     * @return 校验语句，未识别时为 null
     */
    public static String getValidateSql(String name) {
        return getValidateSqlByUrl(name);
    }

    /**
     * 按旧版名称获取驱动类名。
     *
     * @param name 数据库名称，可为空
     * @return 驱动类全名，未识别时为 null
     */
    public static String getDriverClassName(String name) {
        return getDriverClassNameByUrl(name);
    }

    /**
     * 返回旧版日志过滤接口使用的连接校验语句。
     *
     * @return 每次调用独立的可修改集合
     */
    public static Set<String> getIgnoreStateMent() {
        return io.github.lbkones.pure.jdbc.SqlType.getIgnoreStateMent();
    }
}
