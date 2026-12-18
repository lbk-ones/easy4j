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
package io.github.lbkones.log;

import io.github.lbkones.dbaccess.domain.SysLogRecord;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Date;
import static org.junit.jupiter.api.Assertions.*;

class RequestLogBatchWriterTest {
    @Test
    void writesCompletedRecordsToH2InBatches() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:request_log_batch;DB_CLOSE_DELAY=-1");
        try (Connection connection = dataSource.getConnection();
             InputStreamReader schema = new InputStreamReader(
                     getClass().getResourceAsStream("/db/log/h2.sql"), StandardCharsets.UTF_8)) {
            RunScript.execute(connection, schema);
        }
        IDBAccess access = OrmFactory.getInternal(dataSource, config -> {
            config.setInTransaction(false);
            config.setPrintSqlIs(false);
        });
        RequestLogBatchWriter writer = new RequestLogBatchWriter(20, 10, 10,
                records -> access.batchSave(records, SysLogRecord.class, records.size()),
                record -> access.save(record, SysLogRecord.class));
        for (int i = 0; i < 10; i++) {
            SysLogRecord record = new SysLogRecord();
            record.setId("h2-" + i);
            record.setCreateDate(new Date());
            record.setStatus("1");
            assertTrue(writer.submit(record));
        }
        writer.close();
        assertEquals(10L, writer.metrics().get("written"));
        try (Connection connection = dataSource.getConnection();
             var statement = connection.createStatement();
             var rows = statement.executeQuery("select count(*) from sys_log_record")) {
            assertTrue(rows.next());
            assertEquals(10, rows.getInt(1));
        }
    }

    @Test
    void failedBatchRetriesEveryRecordAndDrainsOnClose() {
        List<String> saved = Collections.synchronizedList(new ArrayList<>());
        RequestLogBatchWriter writer = new RequestLogBatchWriter(20, 10, 10,
                records -> { throw new IllegalStateException("模拟批量失败"); },
                record -> saved.add(record.getId()));
        for (int i = 0; i < 10; i++) {
            SysLogRecord record = new SysLogRecord();
            record.setId(Integer.toString(i));
            assertTrue(writer.submit(record));
        }
        writer.close();
        assertEquals(10, saved.size());
        assertEquals(10L, writer.metrics().get("written"));
        assertFalse(writer.submit(new SysLogRecord()));
        assertEquals(1L, writer.metrics().get("rejected"));
    }

    @Test
    void fullQueueRejectsWithoutBlockingCaller() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        RequestLogBatchWriter writer = new RequestLogBatchWriter(1, 1, 10, records -> {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, record -> { });
        try {
            assertTrue(writer.submit(new SysLogRecord()));
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertTrue(writer.submit(new SysLogRecord()));
            assertFalse(writer.submit(new SysLogRecord()));
        } finally {
            release.countDown();
            writer.close();
        }
        assertEquals(2L, writer.metrics().get("written"));
        assertEquals(1L, writer.metrics().get("rejected"));
    }
}
