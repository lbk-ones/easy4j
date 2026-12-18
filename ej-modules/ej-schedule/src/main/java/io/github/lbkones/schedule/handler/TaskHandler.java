package io.github.lbkones.schedule.handler;

/**
 * 类级任务处理器的执行契约。实例由容器管理，调用期间只使用当前任务的上下文。
 */
@FunctionalInterface
public interface TaskHandler {

    /**
     * 执行一次分发，正常返回视为成功，抛出异常后由框架记录失败。
     *
     * @param context 当前流水和业务参数，非空
     * @throws Exception 业务处理失败
     */
    void execute(TaskContext context) throws Exception;
}
