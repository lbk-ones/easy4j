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
package io.github.lbkones.dbaccess.helper;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.dbaccess.orm.AccessException;
import io.github.lbkones.pure.jdbc.DbType;

import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;

/**
 * 按主库类型包装 PostgreSQL 的 JSON 参数。首次使用时读取主库类型，
 * 兼容已有调用对 DB_TYPE 的设置，运行期间不应在并发请求间切换该全局值。
 *
 * @author bokun.li
 * @date 2025/7/30
 */
public class PGHelper {
    public static String DB_TYPE = Easy4j.getDbType();

    /**
     * 为 PostgreSQL 参数保留合法 JSON 文本或序列化对象，其他数据库直接使用原值。
     *
     * @param type PostgreSQL 类型名，例如 json 或 jsonb
     * @param value 待绑定的值，允许为空
     * @return PostgreSQL 专用参数，空值或非 PostgreSQL 主库返回原值
     * @throws AccessException 缺少 PostgreSQL 驱动或驱动不支持该操作
     * @throws RuntimeException 其他 JDBC 错误按原有规则转换为数据库异常
     */
    public static Object wrap(String type, Object value) {
        if (value == null || !DbType.POSTGRE_SQL.getDb().equals(DB_TYPE)) {
            return value;
        }
        /*
         * 已有 JSON 不能再次加引号。对象序列化失败时沿用原有的文本回退规则。
         */
        String text = value.toString();
        String json;
        try {
            json = JacksonUtil.isValidJson(text) ? text : JacksonUtil.toJson(value);
        } catch (RuntimeException ignored) {
            json = text;
        }
        try {
            return PgObjectSupport.create(type, json);
        } catch (SQLFeatureNotSupportedException e) {
            /*
             * 缺驱动时还没有执行 SQL，直接保留依赖提示，避免异常翻译再去查找数据源。
             */
            throw new AccessException(e.getMessage(), e);
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("saveListByBean", null, e);
        }
    }
}
