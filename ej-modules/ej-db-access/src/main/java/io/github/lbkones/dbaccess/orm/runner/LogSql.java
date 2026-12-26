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

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.orm.AccessConfig;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.SpringOrmProperties;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.InvocationHandler;
import java.util.Date;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 在当前调用线程记录 JDBC 执行耗时，并按实例配置和 Spring 动态开关输出语句。
 * 每次操作的计时与日志内容保存在运行上下文。仅在 Mapper 同步调用期间绑定接口日志，
 * 调用退出时恢复原日志类别，不持有参数或数据库资源。
 */
@Slf4j
public class LogSql {
    private static final ThreadLocal<Logger> MAPPER_LOGGER = new ThreadLocal<>();
    private static final Pattern LINE_BREAKS_AND_SPACES = Pattern.compile("[\\r\\n ]{2,}|[\\r\\n]");

    /**
     * 为 Mapper 的方法分派绑定业务接口日志。每个代理只解析一次日志类别，
     * 执行时在调用线程内切换，原样传递业务返回值和异常。
     *
     * @param mapper 扫描注册的具体业务接口
     * @param target 执行业务方法的分派器
     * @return 可由同一代理并发复用的调用处理器
     */
    public static InvocationHandler forMapper(Class<?> mapper, InvocationHandler target) {
        Logger logger = LoggerFactory.getLogger(mapper.getName());
        return (proxy, method, args) -> {
            Logger previous = MAPPER_LOGGER.get();
            MAPPER_LOGGER.set(logger);
            try {
                return target.invoke(proxy, method, args);
            } finally {
                /*
                 * 默认方法可嵌套调用其他 Mapper。异常退出也要恢复外层，最外层结束后清理线程绑定。
                 */
                if (previous == null) {
                    MAPPER_LOGGER.remove();
                } else {
                    MAPPER_LOGGER.set(previous);
                }
            }
        };
    }

    /**
     * 选择当前语句使用的日志，普通查询和批处理遵循相同的日志级别配置。
     *
     * @return 当前 Mapper 的接口日志，直接调用 ORM 时返回本类日志
     */
    private static Logger currentLogger() {
        Logger logger = MAPPER_LOGGER.get();
        return logger == null ? log : logger;
    }

    /**
     * 使用已测得的连接和参数准备耗时初始化日志，替换本次操作之前的日志结果。
     *
     * @param runtimeContext 本次访问上下文
     * @param time 开始获取连接的毫秒时间戳
     * @param getConnectionTime 获取连接耗时，单位毫秒
     * @param paramHandlerTime 参数准备耗时，单位毫秒
     */
    public static void init(RuntimeContext<?> runtimeContext, Long time, Long getConnectionTime,
                            Long paramHandlerTime) {
        LogResult logResult = new LogResult();
        logResult.setBeginTime(time);
        logResult.setGetConnectionTime(getConnectionTime);
        logResult.setParamHandlerTime(paramHandlerTime);
        runtimeContext.setLogResult(logResult);
    }

    /**
     * 独立初始化日志，未测量的连接和参数准备耗时保留为零。
     *
     * @param runtimeContext 本次访问上下文
     */
    public static void init(RuntimeContext<?> runtimeContext) {
        LogResult logResult = new LogResult();
        logResult.setBeginTime(SystemClock.now());
        runtimeContext.setLogResult(logResult);
    }

    /**
     * 为当前语句或批次重新记录 JDBC 执行开始时刻。
     *
     * @param runtimeContext 已经初始化日志的上下文
     */
    public static void exeBegin(RuntimeContext<?> runtimeContext) {
        runtimeContext.getLogResult().setExeBeginTime(new Date());
    }

    /**
     * 更新当前语句或批次的 JDBC 毫秒耗时，没有开始时刻时保留原值。
     *
     * @param runtimeContext 已经初始化日志的上下文
     */
    public static void exeEnd(RuntimeContext<?> runtimeContext) {
        LogResult logResult = runtimeContext.getLogResult();
        Date exeBeginTime = logResult.getExeBeginTime();
        if (exeBeginTime != null) {
            logResult.setExeTime(SystemClock.now() - exeBeginTime.getTime());
        }
    }

    /**
     * 使用当前日志类别按批次打印未替换占位符的原始语句。每批独立判定慢查询阈值，
     * 忽略仅用于抑制普通日志重复输出的临时标记。
     *
     * @param runtimeContext 保存当前批次计时信息的上下文
     * @param sql 批处理使用的 SQL 模板
     * @param effectRows 该批次的影响行数
     */
    public static void printBath(RuntimeContext<?> runtimeContext, String sql, Integer effectRows) {
        LogResult result = runtimeContext.getLogResult();
        if (!shouldPrint(runtimeContext.getConfig(), result)) return;
        result.setSql(sql);
        result.setCostTime(SystemClock.now() - result.getBeginTime());
        Logger logger = currentLogger();
        if (logger.isInfoEnabled()) {
            logger.info("[SQL] [{},{},{}]ms batch {} rows => ...{}",
                    result.getCostTime(), result.getGetConnectionTime(), result.getExeTime(), effectRows,
                    formatSqlForLog(sql));
        }
    }

    /**
     * 使用当前日志类别输出普通语句并保留替换参数后的日志结果，日志格式化失败不影响已完成的数据库操作。
     *
     * @param runtimeContext 含语句、参数和计时信息的上下文，临时关闭日志时直接跳过
     */
    public static void print(RuntimeContext<?> runtimeContext) {
        if (runtimeContext.isTempSkipPrintSql()) return;
        LogResult result = runtimeContext.getLogResult();
        if (!shouldPrint(runtimeContext.getConfig(), result)) return;
        Logger logger = currentLogger();
        try {
            /*
             * 只有确实需要生成日志时才收集并排序绑定参数，避免在普通查询路径重复处理。
             */
            List<Object> args = runtimeContext.getTempPrintSqlArgs();
            if (ListTs.isEmpty(args)) {
                args = runtimeContext.getArgs();
            }
            Dialect dialect = runtimeContext.getDialect();
            String sql = SqlReplacer.replacePlaceholders(runtimeContext.getSql(), args, dialect);
            int rows = runtimeContext.getTempEffectRows() == null
                    ? runtimeContext.getEffectRows() : runtimeContext.getTempEffectRows();
            result.setSql(sql);
            result.setCostTime(SystemClock.now() - result.getBeginTime());
            result.setEffectRows(rows);
            if (logger.isInfoEnabled()) {
                logger.info("[SQL] [{},{},{}]ms {} rows => {}",
                        result.getCostTime(), result.getGetConnectionTime(), result.getExeTime(), rows,
                        formatSqlForLog(sql));
            }
        } catch (Exception failure) {
            logger.error(failure.getMessage());
        }
    }

    /**
     * 优先判断实例开关和慢查询阈值，只有需要输出的语句才实时读取 Spring 属性。
     *
     * @param config 当前 ORM 的有效配置
     * @param result 当前语句的日志计时信息，缺失时不打印
     * @return 允许生成日志时为真，动态属性读取失败时沿用实例配置
     */
    private static boolean shouldPrint(AccessConfig config, LogResult result) {
        if (!config.isPrintSqlIs() || result == null) return false;
        if (config.isOnlyPrintSlowSql() && result.getExeTime() < config.getSlowSqlTime()) return false;
        try {
            return !Boolean.FALSE.equals(SpringUtil.getProperty(
                    SpringOrmProperties.ORM_PREFIX + SP.DOT + "print-sql-is", Boolean.class, true));
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    /**
     * 将回车、换行及连续空格压缩成一个空格，不改变执行用 SQL 和上下文中的原始日志。
     *
     * @param sql 待输出的 SQL，允许为空
     * @return 单行日志文本，输入为空时返回空值
     */
    private static String formatSqlForLog(String sql) {
        return sql == null ? null : LINE_BREAKS_AND_SPACES.matcher(sql).replaceAll(SP.SPACE);
    }
}
