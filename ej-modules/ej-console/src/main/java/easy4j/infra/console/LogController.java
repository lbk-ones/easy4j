package easy4j.infra.console;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.servletmvc.MethodType;
import easy4j.infra.common.utils.servletmvc.ServletHandler;
import easy4j.infra.common.utils.servletmvc.UrlMap;
import easy4j.infra.dbaccess.OrmInternal;
import easy4j.infra.dbaccess.Page;
import easy4j.infra.dbaccess.domain.OperationLogs;
import easy4j.infra.dbaccess.domain.SysLogRecord;
import easy4j.infra.dbaccess.orm.conditions.FWhereBuild;
import easy4j.infra.dbaccess.orm.conditions.IFWhereBuild;

import java.util.Date;
import java.time.Instant;

/** 提供日志摘要和详情，列表只读取展示需要的字段。 */
public class LogController {
    @UrlMap(url = "/api/logs/requests", method = MethodType.GET)
    public void requests(ServletHandler handler) {
        Date[] range = timeRange(handler);
        String status = handler.getRequest().getParameter("status");
        String traceId = handler.getRequest().getParameter("traceId");
        String tag = handler.getRequest().getParameter("tag");
        IFWhereBuild<SysLogRecord> where = FWhereBuild.get(SysLogRecord.class)
                .select(SysLogRecord::getId, SysLogRecord::getCreateDate, SysLogRecord::getTag,
                        SysLogRecord::getStatus, SysLogRecord::getProcessTime, SysLogRecord::getTraceId)
                .gte(SysLogRecord::getCreateDate, range[0])
                .lte(SysLogRecord::getCreateDate, range[1])
                .eq(status != null && !status.isBlank(), SysLogRecord::getStatus, status)
                .eq(traceId != null && !traceId.isBlank(), SysLogRecord::getTraceId, traceId)
                .eq(tag != null && !tag.isBlank(), SysLogRecord::getTag, tag)
                .desc(SysLogRecord::getCreateDate, SysLogRecord::getId);
        handler.responseJson(OrmInternal.getNoTransactionOrm().queryPage(where, page(handler), SysLogRecord.class));
    }

    @UrlMap(url = "/api/logs/operations", method = MethodType.GET)
    public void operations(ServletHandler handler) {
        Date[] range = timeRange(handler);
        String status = handler.getRequest().getParameter("status");
        String module = handler.getRequest().getParameter("module");
        String action = handler.getRequest().getParameter("action");
        String operator = handler.getRequest().getParameter("operator");
        String businessId = handler.getRequest().getParameter("businessId");
        IFWhereBuild<OperationLogs> where = FWhereBuild.get(OperationLogs.class)
                .select(OperationLogs::getId, OperationLogs::getCreatedAt, OperationLogs::getModule,
                        OperationLogs::getAction, OperationLogs::getSuccess, OperationLogs::getCostTime,
                        OperationLogs::getOperatorName)
                .gte(OperationLogs::getCreatedAt, range[0])
                .lte(OperationLogs::getCreatedAt, range[1])
                .eq(status != null && !status.isBlank(), OperationLogs::getSuccess, status)
                .eq(module != null && !module.isBlank(), OperationLogs::getModule, module)
                .eq(action != null && !action.isBlank(), OperationLogs::getAction, action)
                .eq(operator != null && !operator.isBlank(), OperationLogs::getOperatorName, operator)
                .eq(businessId != null && !businessId.isBlank(), OperationLogs::getBusinessId, businessId)
                .desc(OperationLogs::getCreatedAt, OperationLogs::getId);
        handler.responseJson(OrmInternal.getNoTransactionOrm().queryPage(where, page(handler), OperationLogs.class));
    }

    @UrlMap(url = "/api/logs/request-detail", method = MethodType.GET)
    public void requestDetail(ServletHandler handler) {
        SysLogRecord key = new SysLogRecord();
        key.setId(handler.getRequest().getParameter("id"));
        handler.responseJson(OrmInternal.getNoTransactionOrm().queryById(key, SysLogRecord.class));
    }

    @UrlMap(url = "/api/logs/operation-detail", method = MethodType.GET)
    public void operationDetail(ServletHandler handler) {
        OperationLogs key = new OperationLogs();
        key.setId(Long.valueOf(handler.getRequest().getParameter("id")));
        handler.responseJson(OrmInternal.getNoTransactionOrm().queryById(key, OperationLogs.class));
    }

    private <T> Page<T> page(ServletHandler handler) {
        int maxSize = Math.max(1, Easy4j.getEjSysProperties().getConsole().getMaxPageSize());
        String value = handler.getRequest().getParameter("page");
        int pageNo = value == null ? 1 : Math.max(1, Integer.parseInt(value));
        return new Page<>(pageNo, Math.min(50, maxSize));
    }

    /** 接受 ISO 8601 时间，未指定时查询最近 24 小时。 */
    private Date[] timeRange(ServletHandler handler) {
        Instant now = Instant.now();
        String from = handler.getRequest().getParameter("from");
        String to = handler.getRequest().getParameter("to");
        Instant start = from == null || from.isBlank() ? now.minusSeconds(86400) : Instant.parse(from);
        Instant end = to == null || to.isBlank() ? now : Instant.parse(to);
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("开始时间不能晚于结束时间");
        }
        return new Date[]{Date.from(start), Date.from(end)};
    }
}
