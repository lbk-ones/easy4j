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
package easy4j.infra.dbaccess.orm.runner;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.dialect.Dialect;
import easy4j.infra.dbaccess.orm.AccessConfig;
import easy4j.infra.dbaccess.orm.RuntimeContext;
import easy4j.infra.dbaccess.orm.SpringOrmProperties;
import lombok.extern.slf4j.Slf4j;

import java.util.Date;
import java.util.List;

@Slf4j
public class LogSql {

    public static void init(RuntimeContext<?> runtimeContext, Long time, Long getConnectionTime, Long paramHandlerTime) {
        LogResult logResult = new LogResult();
        logResult.setBeginTime(time);
        logResult.setGetConnectionTime(getConnectionTime);
        logResult.setParamHandlerTime(paramHandlerTime);
        runtimeContext.setLogResult(logResult);
    }

    public static void init(RuntimeContext<?> runtimeContext) {
        LogResult logResult = new LogResult();
        logResult.setBeginTime(System.currentTimeMillis());
        runtimeContext.setLogResult(logResult);
    }

    public static void exeBegin(RuntimeContext<?> runtimeContext) {
        LogResult logResult = runtimeContext.getLogResult();

        logResult.setExeBeginTime(new Date());
        runtimeContext.setLogResult(logResult);
    }

    public static void exeEnd(RuntimeContext<?> runtimeContext) {
        LogResult logResult = runtimeContext.getLogResult();
        Date exeBeginTime = logResult.getExeBeginTime();
        if (exeBeginTime != null) {
            long time = exeBeginTime.getTime();
            long l = System.currentTimeMillis() - time;
            logResult.setExeTime(l);
        }
        runtimeContext.setLogResult(logResult);
    }

    /**
     * batch模式打印
     *
     * @param runtimeContext
     * @param sql
     * @param effectRows
     */
    public static void printBath(RuntimeContext<?> runtimeContext, String sql, Integer effectRows) {
        AccessConfig config = runtimeContext.getConfig();
        boolean onlyPrintSlowSql = config.isOnlyPrintSlowSql();
        long slowSqlTime = config.getSlowSqlTime();
        boolean printSqlIs = config.isPrintSqlIs();
        if (!printSqlIs) {
            return;
        }
        // 实时判断到底该不该打印sql
        try {
            Boolean property = SpringUtil.getProperty(SpringOrmProperties.ORM_PREFIX + SP.DOT + "print-sql-is", Boolean.class, true);
            if (property != null && !property) {
                return;
            }
        } catch (Exception ignored) {

        }
        LogResult logResult = runtimeContext.getLogResult();
        if (logResult == null) return;
        long exeTime = logResult.getExeTime();
        if (onlyPrintSlowSql && exeTime < slowSqlTime) {
            return;
        }
        logResult.setSql(sql);
        logResult.setCostTime(System.currentTimeMillis() - logResult.getBeginTime());
        if (log.isInfoEnabled()) {
            // #1、从最开始解析到执行完成一共的耗时时间
            // #2、获取连接的耗时
            // #3、sql真正执行的时间
            // 如果 #3 - #1 时间很大 代表前面处理sql参数获取连接等逻辑耗时过长
            // #4 这一批次执行了多少条数据
            // #5 sql 这里不打印参数拼接之后的sql
            log.info("[SQL] [{},{},{}]ms batch {} rows => ...{}",
                    logResult.getCostTime(), logResult.getGetConnectionTime(), exeTime, effectRows,
                    formatSqlForLog(logResult.getSql()));
        }

    }

    public static void print(RuntimeContext<?> runtimeContext) {
        if (runtimeContext.isTempSkipPrintSql()) return;
        AccessConfig config = runtimeContext.getConfig();
        boolean onlyPrintSlowSql = config.isOnlyPrintSlowSql();
        long slowSqlTime = config.getSlowSqlTime();
        boolean printSqlIs = config.isPrintSqlIs();
        // 实时判断到底该不该打印sql
        try {
            Boolean property = SpringUtil.getProperty(SpringOrmProperties.ORM_PREFIX + SP.DOT + "print-sql-is", Boolean.class, true);
            if (property != null && !property) {
                return;
            }
        } catch (Exception ignored) {

        }
        if (printSqlIs) {
            try {
                LogResult logResult = runtimeContext.getLogResult();
                if (logResult == null) return;
                long exeTime = logResult.getExeTime();
                if (onlyPrintSlowSql && exeTime < slowSqlTime) {
                    return;
                }
                String sql = runtimeContext.getSql();
                List<Object> tempPrintSqlArgs = runtimeContext.getTempPrintSqlArgs();
                if (ListTs.isEmpty(tempPrintSqlArgs)) {
                    tempPrintSqlArgs = runtimeContext.getArgs();
                }
                Dialect dialect = runtimeContext.getDialect();
                String s = SqlReplacer.replacePlaceholders(sql, tempPrintSqlArgs, dialect);

                int effectRows = runtimeContext.getEffectRows();
                if (runtimeContext.getTempEffectRows() != null) {
                    effectRows = runtimeContext.getTempEffectRows();
                }

                logResult.setSql(s);
                logResult.setCostTime(System.currentTimeMillis() - logResult.getBeginTime());
                logResult.setEffectRows(effectRows);
                if (log.isInfoEnabled()) {
                    // #1、从最开始解析到执行完成一共的耗时时间
                    // #2、获取连接的耗时
                    // #3、sql真正执行的时间
                    // 如果 #3 - #1 时间很大 代表前面处理sql参数获取连接等逻辑耗时过长
                    // #4、这里打印参数拼接之后的sql
                    log.info("[SQL] [{},{},{}]ms {} rows => {}",
                            logResult.getCostTime(), logResult.getGetConnectionTime(), exeTime, effectRows,
                            formatSqlForLog(logResult.getSql()));
                }
            } catch (Exception e) {
                log.error(e.getMessage());
            }
        }
    }

    /**
     * 将日志中的回车和换行替换为空格，再将连续空格合并为一个。
     * 仅处理输出文本，不改变执行用 SQL、参数或上下文保存的日志结果。
     *
     * @param sql 待输出的 SQL，允许为空
     * @return 格式化后的日志文本；输入为空时返回空值
     */
    private static String formatSqlForLog(String sql) {
        return sql == null ? null : sql.replace("\r", " ").replace("\n", " ")
                .replaceAll(" {2,}", " ");
    }
}
