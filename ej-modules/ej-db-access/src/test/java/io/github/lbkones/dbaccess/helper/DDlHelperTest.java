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

import com.zaxxer.hikari.HikariDataSource;
import io.github.lbkones.pure.collection.ListTs;
import org.h2.Driver;
import org.junit.jupiter.api.Test;

import java.sql.Connection;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用独立 H2 连接池验证 DDL 脚本执行和连接释放，不依赖应用启动配置。
 */
class DDlHelperTest {

    /**
     * 同一连接依次执行建表、读取和清理，只有最后一条语句可以归还连接。
     *
     * @throws Exception 连接获取或脚本执行失败
     */
    @Test
    void execDDL() throws Exception {

        try (HikariDataSource dataSource = new HikariDataSource()) {
            dataSource.setJdbcUrl("jdbc:h2:mem:test");
            dataSource.setUsername("easy4j");
            dataSource.setPassword("easy4j");
            dataSource.setDriverClassName(Driver.class.getName());
            Connection connection = dataSource.getConnection();
            DDlHelper.execDDL(connection, "create table TEMP(NAME VARCHAR(100) COMMENT 'NAME')", ListTs.asList(), false);
            assertFalse(connection.isClosed());
            DDlHelper.execDDL(connection, "select * from TEMP;", ListTs.asList(), false);
            DDlHelper.execDDL(connection, "drop table TEMP;", ListTs.asList(), true);
            assertTrue(connection.isClosed());
        }
    }
}