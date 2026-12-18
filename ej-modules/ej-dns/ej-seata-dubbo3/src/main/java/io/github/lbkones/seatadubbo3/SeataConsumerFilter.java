package io.github.lbkones.seatadubbo3;

import io.github.lbkones.pure.text.StrUtil;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcException;
import org.apache.seata.core.context.RootContext;
import org.apache.seata.core.model.BranchType;

/**
 * 由启用 Seata 的消费端显式装入 Dubbo 过滤器链。
 * 只写本次调用的附件，避免复用调用线程时携带上一笔事务。
 */
public class SeataConsumerFilter implements Filter {

    /**
     * 从发起方线程获取事务标识。TCC 分支需要额外传播分支类型，
     * 其他模式由提供端的数据源代理选择本地分支类型。
     *
     * @param invoker 当前调用的下一节点
     * @param invocation 单次调用的参数及附件
     * @return 下一节点的原始结果，异步调用无需等待完成
     * @throws RpcException 下游调用异常原样传递
     */
    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        String xid = RootContext.getXID();
        if (StrUtil.isNotBlank(xid)) {
            invocation.setAttachment(RootContext.KEY_XID, xid);
            if (RootContext.inTccBranch()) {
                invocation.setAttachment(RootContext.KEY_BRANCH_TYPE, BranchType.TCC.name());
            }
        }
        return invoker.invoke(invocation);
    }
}
