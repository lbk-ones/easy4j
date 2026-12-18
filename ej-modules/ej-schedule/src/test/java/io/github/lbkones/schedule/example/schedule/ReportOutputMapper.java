package io.github.lbkones.schedule.example.schedule;

import io.github.lbkones.dbaccess.orm.IDBAccessBase;

/**
 * 复用当前业务数据源写入报表结果，与计划表共用事务管理器。
 */
public interface ReportOutputMapper extends IDBAccessBase<ReportOutput> {
}
