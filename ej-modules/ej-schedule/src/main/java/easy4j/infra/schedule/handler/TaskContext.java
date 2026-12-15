package easy4j.infra.schedule.handler;

import easy4j.infra.common.utils.json.JacksonUtil;
import easy4j.infra.schedule.history.JobExecutionDetail;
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
    private final Map<String, Object> parameters;

    /**
     * 从分发事件创建独立的只读参数视图。嵌套对象只属于这次调用。
     *
     * @param detail 含业务参数 JSON 对象的非空执行流水，时间单位毫秒
     */
    public TaskContext(JobExecutionDetail detail) {
        executionId = detail.getExecutionId();
        jobId = detail.getJobId();
        handler = detail.getHandler();
        startedAt = detail.getStartedAt();
        parameters = Collections.unmodifiableMap(JacksonUtil.toMap(detail.getParameters(), String.class, Object.class));
    }
}
