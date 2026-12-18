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

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.impl.DB2Dialect;
import io.github.lbkones.dbaccess.dialect.impl.OracleDialect;
import io.github.lbkones.dbaccess.dialect.impl.SQLServerDialect;
import io.github.lbkones.dbaccess.jdbc.SqlTokens;
import io.github.lbkones.pure.core.Assert;

import java.util.Locale;

/**
 * 已知产品类型时直接生成分页 SQL，无需为构造查询借用 JDBC 连接。
 * 内置分页规则不持有连接、查询文本或分页参数，可以跨线程复用。
 * 运行中的 ORM 仍使用当前 {@link Dialect}，以保留会话模式和版本兼容规则。
 */
@FunctionalInterface
public interface PageDialect {

    /**
     * MySQL 和 MariaDB 采用偏移量在前的逗号分页，两项参数均来自整数页码。
     */
    PageDialect LIMIT_COMMA = (sql, page) -> prepareQuery(sql, page) + " limit "
            + (page.getPageNo() - 1L) * page.getPageSize() + "," + page.getPageSize();

    /**
     * PostgreSQL、SQLite 等产品共用的 LIMIT 语法，行偏移量按长整型计算。
     */
    PageDialect LIMIT_OFFSET = (sql, page) -> prepareQuery(sql, page) + " limit " + page.getPageSize()
            + " offset " + (page.getPageNo() - 1L) * page.getPageSize();

    /**
     * H2 未知兼容模式及 Oracle 12c 可用的标准分页语法。
     */
    PageDialect OFFSET_FETCH = (sql, page) -> prepareQuery(sql, page) + " offset "
            + (page.getPageNo() - 1L) * page.getPageSize()
            + " rows fetch next " + page.getPageSize() + " rows only";

    /**
     * 使用当前产品的语法截取查询结果。分页不增加绑定参数。
     *
     * @param sql 已组装完成的查询，不含分页和结尾分号，跨页排序由调用方指定
     * @param page 页码从一开始，每页条数应大于零
     * @return 交给 JDBC 执行的完整分页查询
     * @throws IllegalArgumentException 内置方言收到空查询、空分页或非正的每页条数
     */
    String getPageSql(String sql, Page<?> page);

    /**
     * 在方言追加分页或包裹子查询前统一校验输入，防止负数被部分数据库解释为无限制查询。
     * 末尾的行注释必须在后续语法之前结束，避免分页被注释掉。
     *
     * @param sql 未附加分页的非空查询
     * @param page 分页条件，每页条数必须大于零
     * @return 可直接拼接分页子句或右括号的查询
     * @throws IllegalArgumentException 查询或分页为空，或每页条数小于一
     */
    static String prepareQuery(String sql, Page<?> page) {
        Assert.notBlank(sql, "分页查询不能为空");
        Assert.notNull(page, "分页参数不能为空");
        Assert.isTrue(page.getPageSize() > 0, "分页大小必须大于零");
        return SqlTokens.terminateLineComment(sql);
    }

    /**
     * 从数据库配置标识选择分页规则。框架枚举以外的变种可通过 SPI 定制分页。
     *
     * @param dbType 数据库标识，不区分大小写，如 mysql 或 opengauss
     * @return 无需连接即可生成分页语句的实现
     * @throws IllegalArgumentException 标识为空或没有可用的分页方言
     */
    static PageDialect of(String dbType) {
        Assert.notBlank(dbType, "分页数据库标识不能为空");
        String name = dbType.trim().toLowerCase(Locale.ROOT);
        DatabaseVariant variant = DatabaseVariants.get(name);
        return variant == null ? of(DbType.getDbType(name)) : variant.pageDialect();
    }

    /**
     * 按数据库类型选择内置分页规则。离线生成时 H2 采用标准语法，
     * Db2 按 11 及以上版本处理，需要识别实际会话能力时使用当前查询方言。
     *
     * @param type 已知的产品类型
     * @return 可复用的分页规则
     * @throws IllegalArgumentException 数据库类型为空或不受支持
     */
    static PageDialect of(DbType type) {
        Assert.notNull(type, "分页数据库类型不能为空");
        return switch (type) {
            case MYSQL, MARIADB -> LIMIT_COMMA;
            case POSTGRE_SQL, OPEN_GAUSS, SQLITE, DORIS, STARROCKS -> LIMIT_OFFSET;
            case H2, ORACLE_12C -> OFFSET_FETCH;
            case DB2 -> DB2Dialect.PAGING;
            case ORACLE -> OracleDialect.PAGING;
            case SQL_SERVER, SQL_SERVER2005 -> SQLServerDialect.PAGING;
            default -> throw new IllegalArgumentException("未找到分页方言 " + type);
        };
    }
}
