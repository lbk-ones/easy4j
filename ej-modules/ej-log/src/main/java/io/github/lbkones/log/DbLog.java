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


import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.text.StrUtil;
import com.alibaba.ttl.TransmittableThreadLocal;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.properties.EjLogProperties;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.pure.time.EStopWatch;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.Easy4jContextFactory;
import io.github.lbkones.context.api.dblog.Easy4jDbLog;
import io.github.lbkones.context.api.lock.DbLock;
import io.github.lbkones.context.api.seed.DefaultEasy4jSeed;
import io.github.lbkones.context.api.seed.Easy4jSeed;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.domain.SysLogRecord;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.FWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.IFWhereBuild;
import io.github.lbkones.pure.core.ExceptionUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;


/**
 * 记录当前线程的请求日志。日志入口为单例，写库时按所属应用获取非事务 ORM，
 * 避免容器重启后继续使用已关闭的连接池。
 *
 * @author bokun.li
 */
@Slf4j
public class DbLog implements Easy4jDbLog {

    public final static Map<String, EStopWatch> stopWatch = new HashMap<>();

    public static final String CONTEXT_THREAD_KEY = "easy4j-sys-log-record-context-key";

    public static final String DB_LOCK_ID = "delete-sys-log-record-lock";
    public static final String DB_LOCK_ID_INIT = "delete-sys-log-record-lock-init";

    /**
     * 仅在读写日志表时获取当前主库的访问对象，纯打印模式不依赖数据源。
     *
     * @return 当前应用的非事务日志访问对象
     */
    private static IDBAccess dbAccess() {
        return OrmInternal.getNoTransactionOrm();
    }

    private static final ThreadLocal<Deque<SysLogRecord>> threadLocalMap = new TransmittableThreadLocal<>();

    public static EStopWatch getWatch(String name) {
        return stopWatch.computeIfAbsent(name, EStopWatch::new);
    }

    public static void stopWatch(String name) {
        EStopWatch eStopWatch = stopWatch.get(name);
        if (null != eStopWatch) {
            stopWatch.remove(name);
        }
    }

    private DbLog() {
    }

    private static class DbLogHolder {
        private static final DbLog INSTANCE = new DbLog();
    }


    public static DbLog getDbLog() {
        return DbLogHolder.INSTANCE;
    }


    /**
     * 写入参数
     *
     * @param consumer
     */
    public synchronized static void set(Consumer<SysLogRecord> consumer) {
        Deque<SysLogRecord> logRecord = threadLocalMap.get();
        Optional.ofNullable(logRecord).map(Deque::peekLast).ifPresent(consumer);
    }

    public static void append(SysLogRecord sysLogRecord) {
        Deque<SysLogRecord> logRecord = threadLocalMap.get();
        if (Objects.isNull(logRecord)) {
            threadLocalMap.set(new ConcurrentLinkedDeque<>());
        }
        Deque<SysLogRecord> sysLogRecords = threadLocalMap.get();
        sysLogRecords.add(sysLogRecord);
    }

    /**
     * @param isPop 是否从最末尾弹出
     * @return
     */
    private synchronized static SysLogRecord getLast(boolean isPop) {
        Deque<SysLogRecord> logRecord = threadLocalMap.get();
        try {
            if (Objects.isNull(logRecord)) {
                return null;
            }
            return logRecord.peekLast();
        } finally {
            if (null != logRecord && isPop) {
                try {
                    logRecord.removeLast();
                } catch (Exception ignored) {
                }
            }
        }

    }

    private synchronized static boolean checkIsEmpty() {
        Deque<SysLogRecord> logRecord = threadLocalMap.get();

        if (null != logRecord) {
            return logRecord.isEmpty();
        }
        return false;
    }

    public static <T> T getParams(Function<SysLogRecord, T> consumer, T defaultVa) {
        Deque<SysLogRecord> logRecord = threadLocalMap.get();
        if (Objects.nonNull(logRecord)) {
            SysLogRecord logRecord1 = logRecord.peekLast();
            if (null == logRecord1) {
                return defaultVa;
            }
            return consumer.apply(logRecord1);
        } else {
            return defaultVa;
        }
    }

    public static void putRemark(String remark) {
        String params = getParams(SysLogRecord::getRemark, "");
        String temP = StrUtil.blankToDefault(params, "") + (StrUtil.isNotBlank(params) ? "\n" : "") + remark;
        set(e -> e.setRemark(temP));
    }

    public static void putParams(String params2) {
        String params = getParams(SysLogRecord::getParams, "");
        String temP = StrUtil.blankToDefault(params, "") + (StrUtil.isNotBlank(params) ? "\n" : "") + params2;
        set(e -> e.setParams(temP));
    }

    public static void putTargetId(String targetId) {
        set(e -> e.setTargetId(targetId));
    }

    public static void putTargetId2(String targetId2) {
        set(e -> e.setTargetId2(targetId2));
    }


    /**
     * @param tag     主题
     * @param tagDesc 主题子标题
     * @param content 内容 一般参数
     */
    private synchronized static void beginLogWith(String tag, String tagDesc, String content) {
        try {
            SysLogRecord logRecord = new SysLogRecord();
            logRecord.setTag(tag);
            logRecord.setTagDesc(tagDesc);
            String traceId = Easy4jContextFactory.getContext().getThreadHashValue(SysConstant.TRACE_ID_NAME, SysConstant.TRACE_ID_NAME).map(Object::toString).orElse("");

            logRecord.setTraceId(traceId);
            logRecord.setParams(content);
            logRecord.setCreateDate(new Date());
            String id = insertDomain(logRecord);
            append(logRecord);
            logRecord.setId(id);
            SysLogRecord last = getLast(false);
            BeanUtil.copyProperties(logRecord, last);


        } catch (Throwable e) {
            log.error("日志写入失败", e);
        }
    }

    // -----------------------------------------------------------------------------
    @Override
    public void beginLogCtx(String tag, String tagDesc, String content) {
        beginLog(tag, tagDesc, content);
    }

    @Override
    public void endLogCtx(Throwable throwable) {
        endLog(throwable);
    }

    @Override
    public void endLogCtx() {
        endLog();
    }

    @Override
    public void setException(Throwable throwable) {
        set(e -> {
            e.setThrowable(throwable);
        });
    }

    public static void beginLog(String tag, String tagDesc, String content) {
        beginLogWith(tag, tagDesc, content);

    }

    public static Deque<SysLogRecord> getDeque() {

        return threadLocalMap.get();

    }

    public static void endLog(Throwable throwable) {
        endLogWith(null, null, throwable);
    }

    public static void endLog() {
        endLogWith(null, null, null);
    }

    public static void endLogId(String id) {
        endLogWith(id, null, null);
    }

    public static void endLogByStatus(String status) {

        endLogWith(null, status, null);
    }

    // -----------------------------------------------------------------------------------

    /**
     * 结束这一轮的日志统计 从队列里面拿最后一个
     *
     * @param _id
     * @param status
     * @param throwable
     */
    private static void endLogWith(String _id, String status, Throwable throwable) {
        try {
            SysLogRecord last = getLast(true);
            String s = StrUtil.isBlank(_id) ? last != null ? last.getId() : "" : _id;
            if (StrUtil.isBlank(s) && StrUtil.isNotBlank(_id)) {
                SysLogRecord logRecord1 = new SysLogRecord();
                logRecord1.setId(_id);
                last = dbAccess().queryById(logRecord1, SysLogRecord.class);
            }
            if (Objects.isNull(last) || StrUtil.isBlank(last.getId())) {
                return;
            }

            Date createDate = last.getCreateDate();
            Date newDate = new Date();
            SysLogRecord logRecord = last.toNewLogRecord();
            if (Objects.nonNull(createDate)) {
                long l = newDate.getTime() - createDate.getTime();
                logRecord.setProcessTime(String.valueOf(l));
            } else {
                logRecord.setProcessTime("-1");
            }
            logRecord.setId(s);
            String _status = StrUtil.blankToDefault(status, "1");
            // fix: compatibility global exception
            if (null == throwable) {
                throwable = logRecord.getThrowable();
            }
            if (Objects.nonNull(throwable)) {
                _status = "0";
                logRecord.setStatus(_status);
                if (throwable instanceof EasyException) {
                    String message1 = EasyResult.toI18n(throwable).getMessage();
                    logRecord.setErrorInfo(message1);
                } else {
                    logRecord.setErrorInfo(ExceptionUtil.exceptionChainToString(throwable));
                }
            } else {
                logRecord.setStatus(_status);
            }
            dbAccess().updateById(logRecord, true, SysLogRecord.class);
        } catch (Throwable e) {
            log.error("日志完成写入失败", e);
        } finally {
            removeThread();
        }
    }

    public static void removeThread() {
        if (checkIsEmpty()) {
            threadLocalMap.remove();
        }
    }


    private static String nextLogId() {
        Easy4jContext context = Easy4j.getContext();
        Easy4jSeed easy4jSeed = null;
        try {
            easy4jSeed = context.get(Easy4jSeed.class);
        } catch (Exception e) {
            // for unit test
            easy4jSeed = new DefaultEasy4jSeed();
        }

        return easy4jSeed.nextIdStr();
    }

    private static String insertDomain(SysLogRecord logRecord) {
        logRecord.setId(nextLogId());
        try {
            dbAccess().save(logRecord, SysLogRecord.class);
        } catch (DuplicateKeyException exception) {
            logRecord.setId(nextLogId());
            dbAccess().save(logRecord, SysLogRecord.class);
        }
        return logRecord.getId();
    }

    /**
     * 异步模式提前分配主键，使请求期间仍可读取日志 ID。
     */
    public static void assignRequestId(SysLogRecord record) {
        record.setId(nextLogId());
    }

    static void insertRequestBatch(List<SysLogRecord> records) {
        dbAccess().batchSave(records, SysLogRecord.class, records.size());
    }

    static void insertRequestIfMissing(SysLogRecord record) {
        try {
            dbAccess().save(record, SysLogRecord.class);
        } catch (DuplicateKeyException ignored) {
            // 批次可能部分成功，重试时保留已经插入的记录。
        }
    }

    /**
     * 创建请求上下文，供业务代码继续补充备注和目标对象。
     */
    public static SysLogRecord beginRequest(String tag, String tagDesc, boolean writeToDb) {
        SysLogRecord record = new SysLogRecord();
        record.setTag(tag);
        record.setTagDesc(tagDesc);
        record.setCreateDate(new Date());
        record.setTraceId(Easy4jContextFactory.getContext()
                .getThreadHashValue(SysConstant.TRACE_ID_NAME, SysConstant.TRACE_ID_NAME)
                .map(Object::toString).orElse(""));
        if (writeToDb) {
            try {
                insertDomain(record);
            } catch (Exception e) {
                log.error("请求日志开始写入失败", e);
                return null;
            }
        }
        append(record);
        return record;
    }

    /**
     * 在请求线程冻结记录，异步任务不再读取线程本地变量。
     */
    public static SysLogRecord finishRequest(SysLogRecord record, Throwable throwable, long durationMillis) {
        detachRequest(record);
        SysLogRecord snapshot = record.toNewLogRecord();
        snapshot.setProcessTime(Long.toString(durationMillis));
        Throwable failure = throwable != null ? throwable : snapshot.getThrowable();
        snapshot.setStatus(failure == null ? "1" : "0");
        if (failure != null) {
            snapshot.setErrorInfo(failure instanceof EasyException
                    ? EasyResult.toI18n(failure).getMessage()
                    : ExceptionUtil.exceptionChainToString(failure));
        }
        snapshot.setThrowable(null);
        return snapshot;
    }

    /**
     * 异步请求释放原请求线程的引用，日志对象仍保存在请求属性中。
     */
    public static void detachRequest(SysLogRecord record) {
        Deque<SysLogRecord> records = threadLocalMap.get();
        if (records != null) {
            records.removeLastOccurrence(record);
            if (records.isEmpty()) {
                threadLocalMap.remove();
            }
        }
    }

    public static void updateRequest(SysLogRecord record) {
        try {
            dbAccess().updateById(record, true, SysLogRecord.class);
        } catch (Exception e) {
            log.error("请求日志完成写入失败，id={}", record.getId(), e);
        }
    }

    /**
     * 按链路和时间范围分页查询，调用方应控制查询接口的访问权限。
     */
    public static PageRes queryByTraceId(
            String traceId, Date from, Date to, int pageNo, int pageSize) {
        if (StrUtil.isBlank(traceId) || from == null || to == null || from.after(to)) {
            throw new IllegalArgumentException("链路 ID 和有效的时间范围不能为空");
        }
        int size = Math.min(200, Math.max(1, pageSize));

        IFWhereBuild<SysLogRecord> where = FWhereBuild.get(SysLogRecord.class)
                .eq(SysLogRecord::getTraceId, traceId)
                .gte(SysLogRecord::getCreateDate, from)
                .lte(SysLogRecord::getCreateDate, to)
                .asc(SysLogRecord::getCreateDate, SysLogRecord::getId);
        return dbAccess().queryPage(where,
                new Page<SysLogRecord>(Math.max(1, pageNo), size), SysLogRecord.class);
    }

    /**
     * 单轮限制批次，剩余过期数据由下一轮继续清理。
     */
    public void clearLog(Date cutoff) {
        EjLogProperties.Cleanup cleanup = EjLogProperties.current().getCleanup();
        int batchSize = Math.max(1, cleanup.getBatchSize());
        int maxBatches = Math.max(1, cleanup.getMaxBatches());
        DbLock lock;
        try {
            lock = Easy4jContextFactory.sysLock();
            lock.lock(DB_LOCK_ID, 5, "to delete log record");
        } catch (Exception e) {
            log.debug("未获取日志清理锁，本轮跳过", e);
            return;
        }
        long started = System.nanoTime();
        int deleted = 0;
        try {
            for (int i = 0; i < maxBatches; i++) {
                // 锁租期为五分钟，提前停止后续批次。
                if (System.nanoTime() - started >= TimeUnit.MINUTES.toNanos(4)) {
                    break;
                }


                IFWhereBuild<SysLogRecord> asc = FWhereBuild.get(SysLogRecord.class)
                        .select(SysLogRecord::getId)
                        .lte(SysLogRecord::getCreateDate, cutoff)
                        .asc(SysLogRecord::getCreateDate, SysLogRecord::getId);
                List<SysLogRecord> records = dbAccess().queryPage(asc,
                                new Page<SysLogRecord>(1, batchSize), SysLogRecord.class)
                        .getRecords(SysLogRecord.class);
                if (records.isEmpty()) {
                    break;
                }
                List<String> ids = records.stream().map(SysLogRecord::getId).toList();
                // 删除时再次检查截止时间，避免并发更新后误删。
                IFWhereBuild<SysLogRecord> deleteWhere = FWhereBuild.get(SysLogRecord.class)
                        .in(SysLogRecord::getId, ids).lte(SysLogRecord::getCreateDate, cutoff);
                deleted += dbAccess().delete(deleteWhere, SysLogRecord.class);
                if (records.size() < batchSize) {
                    break;
                }
            }
            log.info("日志清理完成，删除 {} 条，耗时 {} 毫秒", deleted,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        } catch (Exception e) {
            log.error("日志清理失败，已删除 {} 条", deleted, e);
        } finally {
            lock.unLock(DB_LOCK_ID);
        }
    }
}
