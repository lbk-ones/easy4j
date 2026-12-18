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
package io.github.lbkones.dbaccess.orm;

import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import lombok.Data;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import io.github.lbkones.pure.time.SystemClock;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 手工运行的批量写入对照。使用相同的内存表和行宽，排除建表、准备数据和清理成本。
 * 耗时仅用于同机比较，不把机器性能作为构建门槛。
 */
@EnabledIfSystemProperty(named = "orm.benchmark", matches = "true")
class OrmBatchPerformanceTest {
    /**
     * 每轮复用同一份业务记录，使用显式主键，避免发号服务干扰写入开销。
     */
    @Data
    @JdbcTable(name = "orm_perf")
    public static class Item {
        @JdbcColumn(isPrimaryKey = true)
        private Integer id;
        private String label;
    }

    /**
     * 预热四轮，记录九轮写入的中位耗时和当前线程分配的字节。
     *
     * @throws Exception 创建或清空测试表失败
     */
    @Test
    void measureBatch() throws Exception {
        var source = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
        var orm = OrmFactory.getInternal(source, c -> c.setPrintSqlIs(false));
        var items = IntStream.range(0, 3000).mapToObj(id -> {
            var value = new Item();
            value.setId(id);
            value.setLabel("row-" + id);
            return value;
        }).toList();
        var stats = ManagementFactory.getPlatformMXBean(com.sun.management.ThreadMXBean.class);
        long[] times = new long[9];
        long[] bytes = new long[9];
        try (var connection = source.getConnection(); var sql = connection.createStatement()) {
            sql.execute("create table orm_perf(id int primary key, label varchar(60))");
            for (int round = -4; round < times.length; round++) {
                sql.execute("truncate table orm_perf");
                long allocated = stats.getCurrentThreadAllocatedBytes();
                long start = SystemClock.nanoTime();
                assertEquals(items.size(), orm.batchSave(items, Item.class, 200));
                if (round >= 0) {
                    times[round] = SystemClock.nanoTime() - start;
                    bytes[round] = stats.getCurrentThreadAllocatedBytes() - allocated;
                }
            }
            Arrays.sort(times);
            Arrays.sort(bytes);
            System.out.printf("ORM_BATCH median %.3f ms, %d bytes%n", times[4] / 1e6, bytes[4]);
        } finally {
            source.shutdown();
        }
    }
}
