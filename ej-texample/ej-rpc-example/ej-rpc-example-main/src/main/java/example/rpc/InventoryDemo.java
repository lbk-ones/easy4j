package example.rpc;

import easy4j.infra.rpc.integrated.spring.annotations.RpcService;

/**
 * 库存查询示例，通过周期性延迟展示客户端响应超时和服务端处理成功。
 */
@RpcService(serviceName = "inventory-demo")
public class InventoryDemo implements InventoryDemoApi {
    /**
     * 返回演示库存。每十二次查询有一次延迟超过演示客户端的响应预算。
     *
     * @param sequence 流量发生器发来的递增序号
     * @return 固定演示库存
     * @throws InterruptedException 应用关闭或请求处理线程中断
     */
    @Override
    public int available(int sequence) throws InterruptedException {
        Thread.sleep(sequence % 12 == 0 ? 450 : 28);
        return 42;
    }
}

/**
 * 库存演示的 RPC 契约。
 */
interface InventoryDemoApi {
    /**
     * 查询演示库存数量。
     *
     * @param sequence 当前调用序号
     * @return 当前库存
     * @throws InterruptedException 服务端处理线程中断
     */
    int available(int sequence) throws InterruptedException;
}
