package easy4j.infra.rpc.monitor.query;

import static easy4j.infra.rpc.monitor.query.RpcMonitorResponses.*;

/**
 * 监控界面的只读查询契约。数据来源由当前应用配置，
 * 查询实现负责实例快照和按时间窗汇总的调用指标。
 */
public interface RpcMonitorQuery {
    /**
     * 获取当前环境的实例和可用于过滤的服务列表。
     *
     * @return 可供控制台渲染的实例快照、采样周期及查询时间
     * @throws Exception 数据源连接或查询失败
     */
    Instances instances() throws Exception;

    /**
     * 查询所选区间的统计窗口。缺报窗口可以省略，交由图表展示缺口。
     *
     * @param minutes 查询范围的分钟数，可为空
     * @param service 精确服务名，为空时包含所有服务
     * @param instance 精确实例身份，为空时合并多个实例
     * @param kind 统计口径，为空时使用服务端调用
     * @return 可供控制台渲染的窗口范围、步长和统计点
     * @throws Exception 数据源连接或查询失败
     */
    Trend trend(Integer minutes, String service, String instance, String kind) throws Exception;
}
