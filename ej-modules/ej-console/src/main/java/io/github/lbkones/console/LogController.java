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
package io.github.lbkones.console;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.servletmvc.*;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.domain.OperationLogs;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.domain.SysLogRecord;
import io.github.lbkones.dbaccess.orm.conditions.FWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.IFWhereBuild;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Date;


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
        Date[] range = timeRange(filter.getFrom(), filter.getTo());
        IFWhereBuild<SysLogRecord> where = FWhereBuild.get(SysLogRecord.class)
                .select(SysLogRecord::getId, SysLogRecord::getCreateDate, SysLogRecord::getTag,
                        SysLogRecord::getStatus, SysLogRecord::getProcessTime, SysLogRecord::getTraceId)
                .gte(SysLogRecord::getCreateDate, range[0])
                .lte(SysLogRecord::getCreateDate, range[1])
                .eq(hasText(filter.getStatus()), SysLogRecord::getStatus, filter.getStatus())
                .eq(hasText(filter.getTraceId()), SysLogRecord::getTraceId, filter.getTraceId())
                .eq(hasText(filter.getTag()), SysLogRecord::getTag, filter.getTag())
                .desc(SysLogRecord::getCreateDate, SysLogRecord::getId);
        return OrmInternal.getNoTransactionOrm().queryPage(where, page(filter.getPage()), SysLogRecord.class);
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
        Date[] range = timeRange(filter.getFrom(), filter.getTo());
        IFWhereBuild<OperationLogs> where = FWhereBuild.get(OperationLogs.class)
                .select(OperationLogs::getId, OperationLogs::getCreatedAt, OperationLogs::getModule,
                        OperationLogs::getAction, OperationLogs::getSuccess, OperationLogs::getCostTime,
                        OperationLogs::getOperatorName)
                .gte(OperationLogs::getCreatedAt, range[0])
                .lte(OperationLogs::getCreatedAt, range[1])
                .eq(hasText(filter.getStatus()), OperationLogs::getSuccess, filter.getStatus())
                .eq(hasText(filter.getModule()), OperationLogs::getModule, filter.getModule())
                .eq(hasText(filter.getAction()), OperationLogs::getAction, filter.getAction())
                .eq(hasText(filter.getOperator()), OperationLogs::getOperatorName, filter.getOperator())
                .eq(hasText(filter.getBusinessId()), OperationLogs::getBusinessId, filter.getBusinessId())
                .desc(OperationLogs::getCreatedAt, OperationLogs::getId);
        return OrmInternal.getNoTransactionOrm().queryPage(where, page(filter.getPage()), OperationLogs.class);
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

    /**
     * 按当前控制台配置构造日志分页，每页最多展示 50 条。
     *
     * @param page 从 1 开始的页码，空值或非正数按首页处理
     * @param <T> 日志记录类型
     * @return 本次查询的分页条件
     */
    private <T> Page<T> page(Integer page) {
        int maxSize = Math.max(1, Easy4j.getConsoleProperties().getMaxPageSize());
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

    /**
     * 请求日志列表的筛选条件，日期接受 ISO 8601 格式。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static final class RequestLogQuery {
        private static final RequestLogQuery EMPTY = new RequestLogQuery();
        private String from;
        private String to;
        private String status;
        private String traceId;
        private String tag;
        private Integer page;
    }

    /**
     * 操作日志列表的筛选条件，日期接受 ISO 8601 格式。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static final class OperationLogQuery {
        private static final OperationLogQuery EMPTY = new OperationLogQuery();
        private String from;
        private String to;
        private String status;
        private String module;
        private String action;
        private String operator;
        private String businessId;
        private Integer page;
    }
}
