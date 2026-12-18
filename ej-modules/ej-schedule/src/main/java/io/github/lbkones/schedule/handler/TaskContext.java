package io.github.lbkones.schedule.handler;

import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.schedule.ShardInfo;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import lombok.Getter;

import java.util.Collections;
import java.util.Map;

/**
 * 交给处理器的单次任务快照。远程和本地处理器使用同一 JSON 约定，
 * 不传递 Quartz 调度器、Bean、类名或回调地址。
 */
@Getter
public final class TaskContext {

    private final String executionId;
    private final String jobId;
    private final String handler;
    private final long startedAt;
    private final ShardInfo shardInfo;
    private final Map<String, Object> parameters;

    /**
     * 从分发事件创建独立的只读参数视图。嵌套对象只属于这次调用。
     *
     * @param detail 含业务参数 JSON 对象的非空执行流水，时间单位毫秒
     * @throws IllegalArgumentException 分片范围或批次标识无效
     */
    public TaskContext(JobExecutionDetail detail) {
        executionId = detail.getExecutionId();
        jobId = detail.getJobId();
        handler = detail.getHandler();
        startedAt = detail.getStartedAt();
        shardInfo = detail.getShardCount() == null ? ShardInfo.SINGLE
                : new ShardInfo(detail.getBatchId(), detail.getShardIndex(), detail.getShardCount());
        parameters = Collections.unmodifiableMap(JacksonUtil.toMap(detail.getParameters(), String.class, Object.class));
    }

    /**
     * 读取本次触发共用的批次号，单片补跑会生成独立批次。
     *
     * @return 分片批次号，普通任务返回空
     */
    public String getBatchId() {
        return shardInfo.batchId();
    }

    /**
     * 读取当前处理器负责的逻辑分片。
     *
     * @return 从 0 开始的编号，普通任务返回 0
     */
    public int getShardIndex() {
        return shardInfo.shardIndex();
    }

    /**
     * 读取分配业务数据使用的总片数，单片补跑时仍保留原总数。
     *
     * @return 当前定义快照的总片数，普通任务返回 1
     */
    public int getShardCount() {
        return shardInfo.shardCount();
    }
}
