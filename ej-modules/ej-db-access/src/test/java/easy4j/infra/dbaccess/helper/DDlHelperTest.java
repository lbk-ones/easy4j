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
package easy4j.infra.dbaccess.helper;

import com.zaxxer.hikari.HikariDataSource;
import io.github.lbkones.pure.collection.ListTs;
import org.h2.Driver;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.sql.Connection;

@SpringBootTest
class DDlHelperTest {

    @Test
    void execDDL() throws Exception {

        try (HikariDataSource dataSource = new HikariDataSource()) {
            dataSource.setJdbcUrl("jdbc:h2:mem:test");
            dataSource.setUsername("easy4j");
            dataSource.setPassword("easy4j");
            dataSource.setDriverClassName(Driver.class.getName());
            Connection connection = dataSource.getConnection();
            DDlHelper.execDDL(connection, "create table TEMP(NAME VARCHAR(100) COMMENT 'NAME')", ListTs.asList(), false);
            DDlHelper.execDDL(connection, "select * from TEMP;", ListTs.asList(), false);
            DDlHelper.execDDL(connection, "drop table TEMP;", ListTs.asList(), true);
//            DDlHelper.execDDL(connection, "drop table XXX;", ListTs.asList(), false);
//            DDlHelper.execDDL(connection, "drop table XXX;", ListTs.asList(), false);
//            DDlHelper.execDDL(connection, "drop table XXX;", ListTs.asList(), true);
        }
    }
}