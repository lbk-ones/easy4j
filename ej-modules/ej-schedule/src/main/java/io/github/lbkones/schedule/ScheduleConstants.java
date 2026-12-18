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
package io.github.lbkones.schedule;

/**
 * 统一 Quartz 任务声明、调度配置和工作节点上报协议中的固定值。
 * 保留键由调度器读写，向业务处理器分发参数时排除这些内部配置。
 */
public class ScheduleConstants {
    /*
     * 这些字段随 JobDataMap 持久化，重启后用于还原分发规则。
     */
    public static final String DISPATCH = "easy4jScheduleDispatch";
    public static final String WORKER_ONLY = "easy4jScheduleWorkerOnly";
    public static final String WAIT_SINCE = "easy4jScheduleWaitSince";
    public static final String HANDLER = "easy4jScheduleHandler";
    public static final String DELAY = "easy4jScheduleDelay";
    public static final String SHARD_COUNT = "easy4jScheduleShardCount";

    /*
     * 单片补跑只在本次触发器上记录编号和提交时的分片总数。
     * 等待调度期间若总数变化，不能继续按旧编号处理已变化的数据范围。
     */
    public static final String SHARD_INDEX = "easy4jScheduleShardIndex";
    public static final String EXPECTED_SHARD_COUNT = "easy4jScheduleExpectedShardCount";

    /*
     * 单批最多覆盖六位十六进制前缀，对应 16 的六次方个逻辑分片。
     * 分片总数描述数据范围，实际同时执行的任务量仍受调度器和节点容量限制。
     */
    public static final int MAX_SHARD_COUNT = 16_777_216;

    public static final String PRINT_LOG = "printLog";
    public static final String METRIC_COUNT_NAME = "metricCountName";
    public static final String METRIC_TIME_NAME = "metricTimeName";
    public static final String METRIC_COUNT_DESC = "metricCountDesc";
    public static final String METRIC_TIME_DESC = "metricTimeDesc";
    public static final String JOB_CLASS = "scheduleJobClassName";
    public static final String JOB_CLASS_METHOD = "scheduleJobClassMethodName";
    public static final String DEFAULT_METRIC_COUNT_NAME = "easy4j.schedule.job.exe.count";
    public static final String DEFAULT_METRIC_TIME_NAME = "easy4j.schedule.job.exe.time";
    public static final String DEFAULT_METRIC_EXCEPTION_COUNT_NAME = "easy4j.schedule.job.exe.error.count";

    public static final String DEFAULT_METRIC_COUNT_DESC = "任务执行次数";
    public static final String DEFAULT_METRIC_TIME_DESC = "任务执行耗时";
    static final String DEFAULT_METRIC_ERROR_DESC = "任务执行失败次数";
    public static final String DEFAULT_TIME_ZONE = "Asia/Shanghai";
    public static final long UNSET_MILLIS = -1L;

    /*
     * 节点元数据在注册心跳、中心选址和控制台展示之间共享，重启后依靠会话标识区分实例。
     */
    public static final String META_CAPACITY = "capacity";
    public static final String META_ACTIVE = "active";
    public static final String META_COMPLETED = "completed";
    public static final String META_FAILED = "failed";
    public static final String META_SESSION = "session";
    public static final String META_SHARDING = "sharding";

    /*
     * 注册和动态更新的长度限制应与执行明细字段保持一致。
     */
    public static final int MAX_NODE_ID_LENGTH = 256;
    public static final int MAX_HANDLER_LENGTH = 256;

    static final String ROLE_PROPERTY = "easy4j.schedule.role";
    public static final String CENTER_ROLE = "CENTER";
    static final String WORKER_ROLE = "WORKER";
    static final String JOB_STORE_TYPE = "spring.quartz.job-store-type";
    public static final String JDBC = "jdbc";

}
