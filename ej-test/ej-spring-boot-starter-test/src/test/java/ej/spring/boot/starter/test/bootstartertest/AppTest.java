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
package ej.spring.boot.starter.test.bootstartertest;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.domain.SysLogRecord;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.FWhereBuild;
import io.github.lbkones.log.DbLog;
import io.github.lbkones.seed.CommonKey;
import ej.spring.boot.starter.test.bootstartertest.StartTest;
import ej.spring.boot.starter.test.bootstartertest.mapper.SysLogRecordMapper;
import io.github.lbkones.pure.time.DateUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;

import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 在普通 Starter 实际入口中验证日志的 ORM 读写与 MyBatis 映射。
 * 测试仅使用独立的 H2 内存库，连接池和表随应用上下文释放。
 *
 * @author bokun.li
 * @date 2025-05
 */
@SpringBootTest(classes = StartTest.class)
public class AppTest {
    @Autowired
    private IDBAccess database;

    @Autowired
    private SysLogRecordMapper mapper;

    /**
     * 为每次写入分配独立的日志编号和链路标识，不依赖测试执行顺序。
     *
     * @param tag 本轮查询使用的日志分类
     * @return 尚未提交到数据库的记录
     */
    private SysLogRecord record(String tag) {
        var log = new SysLogRecord();
        log.setId(CommonKey.gennerString());
        log.setTraceId(CommonKey.gennerString());
        log.setTag(tag);
        log.setTagDesc("测试日志");
        log.setStatus("1");
        log.setCreateDate(new Date());
        log.setErrorInfo("模拟错误");
        return log;
    }

    /**
     * 按原有主键写入后，从 MyBatis XML 中的自定义查询核对实体和字段映射。
     */
    @Test
    void readsInsertedLogThroughMapper() {
        var log = record("单条写入");
        database.save(log, SysLogRecord.class);
        assertThat(mapper.selectByTag(log.getTag())).extracting(SysLogRecord::getId).containsExactly(log.getId());
    }

    /**
     * 单主键查询应返回原始链路标识，未知主键查询应返回空值。
     */
    @Test
    void readsByPrimaryKey() {
        var log = record("主键查询");
        database.save(log, SysLogRecord.class);
        assertThat(database.queryByPrimaryKey(log.getId(), SysLogRecord.class).getTraceId()).isEqualTo(log.getTraceId());
        assertThat(database.queryByPrimaryKey("absent", SysLogRecord.class)).isNull();
    }

    /**
     * 局部更新只覆盖非空字段，验证沿用旧版按主键选择性更新的语义。
     */
    @Test
    void updatesSelectedFields() {
        var log = record("局部更新");
        database.save(log, SysLogRecord.class);
        var changes = new SysLogRecord();
        changes.setId(log.getId());
        changes.setProcessTime("8988");
        assertThat(database.updateById(changes, true, SysLogRecord.class)).isOne();
        var stored = database.queryById(changes, SysLogRecord.class);
        assertThat(stored.getProcessTime()).isEqualTo("8988");
        assertThat(stored.getTraceId()).isEqualTo(log.getTraceId());
    }

    /**
     * 按主键全量批量更新可以清空错误信息，同时保留记录数。
     */
    @Test
    void updatesMultipleLogsIncludingNulls() {
        var logs = List.of(record("批量"), record("批量"), record("批量"));
        database.save(logs, SysLogRecord.class);
        for (var log : logs) {
            log.setErrorInfo(null);
        }
        /*
         * 全量更新必须显式允许空值，按本轮业务主键限定复查范围。
         */
        assertThat(database.updateByIds(logs, false, SysLogRecord.class)).isEqualTo(logs.size());
        var ids = logs.stream().map(SysLogRecord::getId).toList();
        var condition = FWhereBuild.get(SysLogRecord.class).in(SysLogRecord::getId, ids);
        assertThat(database.query(condition, SysLogRecord.class)).hasSize(3)
                .allSatisfy(stored -> assertThat(stored.getErrorInfo()).isNull());
    }

    /**
     * 使用明确的非空条件和标签过滤，避免将旧 API 的特殊字符串当作普通参数。
     */
    @Test
    void countsMatchingRecords() {
        var first = record("计数");
        var second = record("计数");
        second.setErrorInfo(null);
        database.save(List.of(first, second), SysLogRecord.class);
        var condition = FWhereBuild.get(SysLogRecord.class).eq(SysLogRecord::getTag, "计数");
        assertThat(database.count(condition, SysLogRecord.class)).isEqualTo(2);
        assertThat(database.count(condition.isNotNull(SysLogRecord::getErrorInfo), SysLogRecord.class)).isOne();
    }

    /**
     * 重复写入必须保留 Spring 的唯一键异常类型，供调用方判断是否重试。
     */
    @Test
    void rejectsDuplicateId() {
        var log = record("重复记录");
        database.save(log, SysLogRecord.class);
        assertThatThrownBy(() -> database.save(log, SysLogRecord.class)).isInstanceOf(DuplicateKeyException.class);
    }

    /**
     * 通过真实的日志清理入口验证过期边界，不清理本轮新建的记录。
     */
    @Test
    void clearsExpiredLogs() {
        var recent = record("近期记录");
        var expired = record("过期记录");
        expired.setCreateDate(DateUtil.offsetDay(new Date(), -10));
        database.save(List.of(recent, expired), SysLogRecord.class);
        Easy4j.getContext().get(DbLog.class).clearLog(DateUtil.offsetDay(new Date(), -7));
        assertThat(database.queryById(expired, SysLogRecord.class)).isNull();
        assertThat(database.queryById(recent, SysLogRecord.class)).isNotNull();
    }

    /**
     * 内层日志完成后恢复外层记录，最后一次结束后移除当前线程上的队列。
     */
    @Test
    void restoresOuterLog() {
        String outer;
        DbLog.beginLog("外层", "外层描述", "请求");
        try {
            outer = DbLog.getParams(SysLogRecord::getId, "");
            assertThat(outer).isNotBlank();
            DbLog.putRemark("外层日志");
            /*
             * 两层均在 finally 中清理，避免断言失败污染复用的测试线程。
             */
            DbLog.beginLog("内层", "内层描述", "请求");
            try {
                assertThat(DbLog.getParams(SysLogRecord::getId, "")).isNotBlank().isNotEqualTo(outer);
            } finally {
                DbLog.endLog();
            }
            assertThat(DbLog.getParams(SysLogRecord::getId, "")).isEqualTo(outer);
        } finally {
            DbLog.endLog();
        }
        assertThat(DbLog.getDeque()).isNull();
        assertThat(database.queryByPrimaryKey(outer, SysLogRecord.class).getRemark()).contains("外层日志");
    }
}
