package io.github.lbkones.schedule.console;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/**
 * 控制台单次节点分发设置。请求缺少状态时拒绝执行，避免将缺省状态解释为暂停。
 */
@Getter
@Setter
@Schema(description = "工作节点分发设置")
public class WorkerDispatchRequest {
    @Schema(description = "注册中心中的节点唯一标识")
    private String nodeId;

    @Schema(description = "是否允许继续向此节点分发任务")
    private Boolean enabled;
}
