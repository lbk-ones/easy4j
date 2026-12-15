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

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.jdbc.JdbcUrlUtil;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.common.enums.DbType;

import java.util.*;

/**
 * 判断数据库类型 公共类 包括驱动名称和sql校验语句
 *
 * @author bokun.li
 * @date 2023/11/18
 */
public final class SqlType {
    public static String datatype1 = DbType.MYSQL.getDb();
    public static String datatype2 = DbType.ORACLE.getDb();
    public static String datatype3 = DbType.SQL_SERVER.getDb();
    public static String datatype4 = DbType.H2.getDb();
    public static String datatype5 = DbType.POSTGRE_SQL.getDb();
    public static String datatype6 = DbType.DB2.getDb();
    private static final Map<String, String> DATASOURCECLASS = new HashMap<>();
    private static final Map<String, String> VALIDATIONQUERY = new HashMap<>();

    static {
        DATASOURCECLASS.put(datatype1, "com.mysql.cj.jdbc.Driver");
        DATASOURCECLASS.put(datatype2, "oracle.jdbc.driver.OracleDriver");
        DATASOURCECLASS.put(datatype3, "com.microsoft.sqlserver.jdbc.SQLServerDriver");
        DATASOURCECLASS.put(datatype4, "org.h2.Driver");
        DATASOURCECLASS.put(datatype5, "org.postgresql.Driver");
        DATASOURCECLASS.put(datatype6, "com.ibm.db2.jcc.DB2Driver");

        /*
         * 新增产品共用 ej-pure 的 JDBC 驱动识别规则，按名称和按地址创建连接保持一致。
         */
        for (DbType product : List.of(DbType.MARIADB, DbType.SQLITE)) {
            String name = product.getDb();
            DATASOURCECLASS.put(name, JdbcUrlUtil.identifyDriver("jdbc:" + name + ":"));
            VALIDATIONQUERY.put(name, "select 1");
        }

        VALIDATIONQUERY.put(datatype1, "select 'x'");
        VALIDATIONQUERY.put(datatype2, "select 'x' from dual");
        VALIDATIONQUERY.put(datatype3, "select 1");
        VALIDATIONQUERY.put(datatype4, "select 1");
        VALIDATIONQUERY.put(datatype5, "select 1");
        VALIDATIONQUERY.put(datatype6, "SELECT 1 FROM SYSIBM.SYSDUMMY1");

    }

    /**
     * 识别 JDBC 地址或数据库名称，优先使用完整的协议前缀。
     *
     * @param url JDBC 地址或产品名，可为空
     * @return 数据库标识，无法识别时返回 null
     *
     * @author bokun.li
     * @date 2022/2/23
     */
    public static String getDataTypeByUrl(String url) {
        if (StrUtil.isBlank(url)) {
            return null;
        }
        String s = url.toLowerCase(Locale.ROOT);
        /*
         * SQLite 文件路径或 MariaDB 库名可能含有其他产品名。先匹配协议，
         * 再对旧版连接简写沿用原来的包含判断。
         */
        if (DATASOURCECLASS.containsKey(s)) {
            return s;
        }
        if (s.startsWith("jdbc:")) {
            int end = s.indexOf(':', "jdbc:".length());
            if (end > 0) {
                String protocol = s.substring("jdbc:".length(), end);
                if (DATASOURCECLASS.containsKey(protocol)) {
                    return protocol;
                }
            }
        }
        if (StrUtil.containsAnyIgnoreCase(s, datatype1)) {
            return datatype1;
        }
        if (StrUtil.containsAnyIgnoreCase(s, datatype2)) {
            return datatype2;
        }
        if (StrUtil.containsAnyIgnoreCase(s, datatype3)) {
            return datatype3;
        }
        if (StrUtil.containsAnyIgnoreCase(s, datatype4)) {
            return datatype4;
        }
        if (StrUtil.containsAnyIgnoreCase(s, datatype5)) {
            return datatype5;
        }
        if (StrUtil.containsAnyIgnoreCase(s, datatype6)) {
            return datatype6;
        }
        return null;
    }

    /**
     * 获取数据源连接校验语句。
     *
     * @param url JDBC 地址，可为空
     * @return 对应产品的校验语句，无法识别时返回 null
     */
    public static String getValidateSqlByUrl(String url) {
        return VALIDATIONQUERY.get(getDataTypeByUrl(url));
    }

    /**
     * 供临时数据源及 ORM 连接池从 JDBC 地址确定驱动。
     *
     * @param url JDBC 地址，可为空
     * @return 驱动类全名，无法识别时返回 null
     */
    public static String getDriverClassNameByUrl(String url) {
        return DATASOURCECLASS.get(getDataTypeByUrl(url));
    }

    /**
     * 根据配置中的数据库名称选择与 JDBC 地址入口一致的校验语句。
     *
     * @param name 允许包含产品名的数据库标识
     * @return 连接校验 SQL，未知产品返回 null
     */
    public static String getValidateSql(String name) {
        return getValidateSqlByUrl(name);
    }

    /**
     * 根据配置中的数据库名称取得对应的 JDBC 驱动类名。
     *
     * @param name 允许包含产品名的数据库标识
     * @return 驱动类全名，未知产品返回 null
     */
    public static String getDriverClassName(String name) {
        return getDriverClassNameByUrl(name);
    }

    public static Set<String> getIgnoreStateMent() {
        Collection<String> values = VALIDATIONQUERY.values();
        return new HashSet<>(ListTs.newArrayList(values.iterator()));
    }


}
