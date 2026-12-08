package easy4j.infra.console;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.servletmvc.*;
import easy4j.infra.dbaccess.OrmInternal;
import easy4j.infra.dbaccess.Page;
import easy4j.infra.dbaccess.domain.OperationLogs;
import easy4j.infra.dbaccess.domain.PageRes;
import easy4j.infra.dbaccess.domain.SysLogRecord;
import easy4j.infra.dbaccess.orm.conditions.FWhereBuild;
import easy4j.infra.dbaccess.orm.conditions.IFWhereBuild;

import java.time.Instant;
import java.util.Date;

import static easy4j.infra.dbaccess.orm.conditions.IFWhereBuild.columns;

/**
 * 提供日志摘要和详情，列表只读取展示需要的字段。
 */
public class LogController {
    @UMapping(url = "/api/logs/requests", method = MethodType.GET)
    public PageRes requests(@UParam String from, @UParam String to, @UParam String status,
                            @UParam String traceId, @UParam String tag, @UParam Integer page) {
        return requests(new RequestLogQuery(from, to, status, traceId, tag, page));
    }

    @UMapping(url = "/api/logs/requests", method = MethodType.POST)
    public PageRes requests(@UBody RequestLogQuery query) {
        RequestLogQuery filter = query == null ? RequestLogQuery.EMPTY : query;
        Date[] range = timeRange(filter.from(), filter.to());
        IFWhereBuild<SysLogRecord> where = FWhereBuild.get(SysLogRecord.class)
                .select(SysLogRecord::getId, SysLogRecord::getCreateDate, SysLogRecord::getTag,
                        SysLogRecord::getStatus, SysLogRecord::getProcessTime, SysLogRecord::getTraceId)
                .gte(SysLogRecord::getCreateDate, range[0])
                .lte(SysLogRecord::getCreateDate, range[1])
                .eq(hasText(filter.status()), SysLogRecord::getStatus, filter.status())
                .eq(hasText(filter.traceId()), SysLogRecord::getTraceId, filter.traceId())
                .eq(hasText(filter.tag()), SysLogRecord::getTag, filter.tag())
                .desc(columns(SysLogRecord::getCreateDate, SysLogRecord::getId));
        return OrmInternal.getNoTransactionOrm().queryPage(where, page(filter.page()), SysLogRecord.class);
    }

    @UMapping(url = "/api/logs/operations", method = MethodType.GET)
    public PageRes operations(@UParam String from, @UParam String to, @UParam String status,
                              @UParam String module, @UParam String action, @UParam String operator,
                              @UParam String businessId, @UParam Integer page) {
        return operations(new OperationLogQuery(from, to, status, module, action, operator, businessId, page));
    }

    @UMapping(url = "/api/logs/operations", method = MethodType.POST)
    public PageRes operations(@UBody OperationLogQuery query) {
        OperationLogQuery filter = query == null ? OperationLogQuery.EMPTY : query;
        Date[] range = timeRange(filter.from(), filter.to());
        IFWhereBuild<OperationLogs> where = FWhereBuild.get(OperationLogs.class)
                .select(OperationLogs::getId, OperationLogs::getCreatedAt, OperationLogs::getModule,
                        OperationLogs::getAction, OperationLogs::getSuccess, OperationLogs::getCostTime,
                        OperationLogs::getOperatorName)
                .gte(OperationLogs::getCreatedAt, range[0])
                .lte(OperationLogs::getCreatedAt, range[1])
                .eq(hasText(filter.status()), OperationLogs::getSuccess, filter.status())
                .eq(hasText(filter.module()), OperationLogs::getModule, filter.module())
                .eq(hasText(filter.action()), OperationLogs::getAction, filter.action())
                .eq(hasText(filter.operator()), OperationLogs::getOperatorName, filter.operator())
                .eq(hasText(filter.businessId()), OperationLogs::getBusinessId, filter.businessId())
                .desc(columns(OperationLogs::getCreatedAt, OperationLogs::getId));
        return OrmInternal.getNoTransactionOrm().queryPage(where, page(filter.page()), OperationLogs.class);
    }

    @UMapping(url = "/api/logs/request-detail", method = MethodType.GET)
    public SysLogRecord requestDetail(@UParam String id) {
        // 按传入的主键查询，避免无条件查询返回第一条记录。
        return OrmInternal.getNoTransactionOrm().queryByPrimaryKey(id, SysLogRecord.class);
    }

    @UMapping(url = "/api/logs/operation-detail", method = MethodType.GET)
    public OperationLogs operationDetail(@UParam long id) {
        return OrmInternal.getNoTransactionOrm().queryByPrimaryKey(id, OperationLogs.class);
    }

    private <T> Page<T> page(Integer page) {
        int maxSize = Math.max(1, Easy4j.getEjSysProperties().getConsole().getMaxPageSize());
        int pageNo = page == null ? 1 : Math.max(1, page);
        return new Page<>(pageNo, Math.min(50, maxSize));
    }

    /**
     * 接受 ISO 8601 时间，未指定时查询最近 24 小时。
     */
    private Date[] timeRange(String from, String to) {
        Instant now = Instant.now();
        Instant start = hasText(from) ? Instant.parse(from) : now.minusSeconds(86400);
        Instant end = hasText(to) ? Instant.parse(to) : now;
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("开始时间不能晚于结束时间");
        }
        return new Date[]{Date.from(start), Date.from(end)};
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record RequestLogQuery(String from, String to, String status, String traceId, String tag, Integer page) {
        private static final RequestLogQuery EMPTY = new RequestLogQuery(null, null, null, null, null, null);
    }

    public record OperationLogQuery(String from, String to, String status, String module, String action,
                                    String operator, String businessId, Integer page) {
        private static final OperationLogQuery EMPTY =
                new OperationLogQuery(null, null, null, null, null, null, null, null);
    }
}
