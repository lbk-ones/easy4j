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
package easy4j.infra.dbaccess;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.dbaccess.orm.IDBAccess;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrmInternalTest {

    @Test
    void initializesBuiltInTablesUsingOneConnection() throws Exception {
        var dataSource = new TempDataSource("org.h2.Driver", "jdbc:h2:mem:orm-internal-startup", "sa", "");
        IDBAccess dbAccess = mock(IDBAccess.class);
        List<Connection> opened = new ArrayList<>();
        when(dbAccess.getConnection()).thenAnswer(invocation -> {
            Connection connection = dataSource.getConnection();
            opened.add(connection);
            return connection;
        });

        synchronized (OrmInternal.INIT_DB_FILE_PATH) {
            var originalScripts = Set.copyOf(OrmInternal.INIT_DB_FILE_PATH);
            var originalInitialized = Set.copyOf(OrmInternal.INITED_FILE_PATH);
            try (var scope = Easy4j.useEnvironment(new MockEnvironment());
                 var keeper = dataSource.getConnection();
                 var statement = keeper.createStatement()) {
                OrmInternal.INIT_DB_FILE_PATH.clear();
                OrmInternal.INIT_DB_FILE_PATH.addAll(Set.of(SqlFileEnums.DB_LOG, SqlFileEnums.DB_SIMPLE_LOCK));
                OrmInternal.INITED_FILE_PATH.clear();

                OrmInternal.init(dbAccess);
                OrmInternal.init(dbAccess);

                assertEquals(1, opened.size());
                assertTrue(opened.get(0).isClosed());
                try (var tables = statement.executeQuery("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_NAME IN ('SYS_LOG_RECORD', 'SYS_LOCK')")) {
                    assertTrue(tables.next());
                    assertEquals(2, tables.getInt(1));
                }
            } finally {
                OrmInternal.INIT_DB_FILE_PATH.clear();
                OrmInternal.INIT_DB_FILE_PATH.addAll(originalScripts);
                OrmInternal.INITED_FILE_PATH.clear();
                OrmInternal.INITED_FILE_PATH.addAll(originalInitialized);
            }
        }
    }
}
