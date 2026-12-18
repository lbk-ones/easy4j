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
package io.github.lbkones.sauth.rbac;

import io.github.lbkones.dbaccess.orm.handler.DefaultTypeHandler;

import java.nio.charset.StandardCharsets;
import java.sql.JDBCType;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;

/**
 * 将已校验的扩展对象按方言写入 JSON 列，避免 H2 把对象二次编码成字符串。
 * 处理器由 ORM 缓存复用，无请求状态，语句和连接均由 ORM 关闭。
 */
public final class RbacJsonHandler extends DefaultTypeHandler {
    /**
     * H2 接受 UTF-8 JSON 字节，PostgreSQL 由目标列推断类型，其他方言使用文本绑定。
     *
     * @param ps ORM 创建的预编译语句
     * @param i 从 1 开始的参数编号
     * @param parameter 非空 JSON 文本
     * @param jdbcType 字段声明的 JDBC 类型，可为空
     * @throws SQLException 数据库元信息读取或绑定失败时抛出
     */
    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, Object parameter, JDBCType jdbcType)
            throws SQLException {
        String json = parameter.toString();
        switch (ps.getConnection().getMetaData().getDatabaseProductName()) {
            case "H2" -> ps.setBytes(i, json.getBytes(StandardCharsets.UTF_8));
            case "PostgreSQL" -> ps.setObject(i, json, Types.OTHER);
            default -> ps.setString(i, json);
        }
    }
}
