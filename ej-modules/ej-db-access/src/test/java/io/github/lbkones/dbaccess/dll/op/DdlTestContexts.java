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
package io.github.lbkones.dbaccess.dll.op;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dialect.DialectFactory;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 通过模拟 JDBC 元数据建立方言上下文，让 SQL 渲染测试可以独立于数据库服务运行。
 */
public final class DdlTestContexts {
    /**
     * 限制测试工具类被实例化。
     */
    private DdlTestContexts() {
    }

    /**
     * 准备支持指定产品名的模拟 JDBC 连接，并为方言测试设置版本和默认选项。
     *
     * @param type 测试要使用的数据库类型
     * @param product 模拟 JDBC 驱动返回的产品名称
     * @return 可直接选择方言渲染器的测试上下文
     */
    public static OpContext forDialect(DbType type, String product) {
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        try {
            when(connection.getMetaData()).thenReturn(metadata);
            when(metadata.getDatabaseProductName()).thenReturn(product);
        } catch (SQLException e) {
            throw new AssertionError(e);
        }
        String version = switch (type) {
            case ORACLE -> "19.0.0";
            case POSTGRE_SQL -> "15.0.0";
            default -> "8.0.0";
        };
        return new OpContext().setDbType(type.getDb()).setDbVersion(version).setOpConfig(new OpConfig())
                .setConnection(connection).setDialect(DialectFactory.get(connection));
    }
}
