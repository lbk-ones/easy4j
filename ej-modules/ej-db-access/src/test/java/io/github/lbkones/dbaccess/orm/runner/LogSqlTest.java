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
package io.github.lbkones.dbaccess.orm.runner;

import io.github.lbkones.dbaccess.orm.AccessConfig;
import io.github.lbkones.dbaccess.orm.AccessUtils;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证普通 SQL 和批量 SQL 的日志输出，捕获控制台输出并检查单条日志的物理行数。
 */
@ExtendWith(OutputCaptureExtension.class)
class LogSqlTest {

    /**
     * SQL 和绑定参数都包含换行时，只将日志输出中的回车换行替换为空格并压缩，保留原始 SQL 及日志结果。
     *
     * @param output 测试扩展捕获的控制台输出
     */
    @Test
    void normalSqlReplacesLineBreaksInSqlAndParameters(CapturedOutput output) {
        String sql = "SELECT    ?\r\n  FROM sample\rWHERE id = 1\n";
        RuntimeContext<Object> context = newContext();
        context.setSql(sql);
        context.setTempPrintSqlArgs(List.of("first  value\nsecond\rthird\\n"));

        LogSql.print(context);

        assertSingleSqlLine(output, "SELECT 'first value second third\\n' FROM sample WHERE id = 1 ");
        assertEquals(sql, context.getSql());
        assertEquals("SELECT    'first  value\nsecond\rthird\\n'\r\n  FROM sample\rWHERE id = 1\n",
                context.getLogResult().getSql());
    }

    /**
     * 批处理直接记录原始 SQL，也要将连续换行和末尾回车替换为空格，并保留上下文中的原值。
     *
     * @param output 测试扩展捕获的控制台输出
     */
    @Test
    void batchSqlReplacesLineBreaks(CapturedOutput output) {
        String sql = "INSERT\n\nINTO   sample\r\nVALUES (?)\r";
        RuntimeContext<Object> context = newContext();

        LogSql.printBath(context, sql, 2);

        assertSingleSqlLine(output, "batch 2 rows => ...INSERT INTO sample VALUES (?) ");
        assertEquals(sql, context.getLogResult().getSql());
    }

    /**
     * 单行 SQL 的输出内容保持不变。
     *
     * @param output 测试扩展捕获的控制台输出
     */
    @Test
    void singleLineSqlRemainsUnchanged(CapturedOutput output) {
        RuntimeContext<Object> context = newContext();
        context.setSql("SELECT 1");

        LogSql.print(context);

        assertSingleSqlLine(output, "0 rows => SELECT 1");
    }

    /**
     * 关闭 SQL 输出或未达到慢查询阈值时，两种日志都不生成替换后的文本。
     * 恰好达到阈值后应恢复输出，验证开关与阈值判断没有被缓存。
     *
     * @param output 测试扩展捕获的控制台输出
     */
    @Test
    void skipsLogPreparationUntilThresholdIsReached(CapturedOutput output) {
        var context = newContext().setSql("SELECT 1");
        var config = context.getConfig().setPrintSqlIs(false);
        LogSql.print(context);
        LogSql.printBath(context, context.getSql(), 1);
        config.setPrintSqlIs(true).setOnlyPrintSlowSql(true).setSlowSqlTime(5);
        context.getLogResult().setExeTime(4);
        LogSql.print(context);
        LogSql.printBath(context, context.getSql(), 1);
        assertNull(context.getLogResult().getSql());
        assertTrue(output.getAll().isEmpty());
        context.getLogResult().setExeTime(5);
        LogSql.print(context);
        assertSingleSqlLine(output, "0 rows => SELECT 1");
    }

    /**
     * 创建允许立即打印 SQL 的运行上下文，无须连接数据库。
     *
     * @return 已初始化计时信息的上下文
     */
    private RuntimeContext<Object> newContext() {
        AccessConfig config = new AccessConfig().setOnlyPrintSlowSql(false);
        RuntimeContext<Object> context = new RuntimeContext<>();
        context.setAccessUtils(new AccessUtils(config));
        LogSql.init(context);
        return context;
    }

    /**
     * 检查预期内容位于一条物理日志行中，同时确认没有额外输出行。
     *
     * @param output 捕获的控制台输出
     * @param expectedContent 预期出现在 SQL 日志中的文本
     */
    private void assertSingleSqlLine(CapturedOutput output, String expectedContent) {
        List<String> lines = output.getAll().lines().toList();
        assertEquals(1, lines.size(), output.getAll());
        assertTrue(lines.get(0).contains("[SQL]"), output.getAll());
        assertTrue(lines.get(0).contains(expectedContent), output.getAll());
    }
}
