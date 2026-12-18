package io.github.lbkones.seatadubbo3;

import io.github.lbkones.pure.text.StrUtil;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcException;
import org.apache.seata.core.context.RootContext;
import org.apache.seata.core.model.BranchType;

import java.util.Locale;

/**
 * 在当前 Dubbo 提供端执行线程的调用范围内绑定 Seata 上下文。
 * 支持本地嵌套调用，线程原有的事务标识和分支类型在返回或异常时恢复。
 */
public class SeataProviderFilter implements Filter {

    /**
     * 同时读取 Dubbo 协议附件和 Triple 规范化的小写键。
     * 只在调用线程持有临时事务，不能在异步回调线程清理调用线程的上下文。
     *
     * @param invoker 下一节点，通常为业务服务
     * @param invocation 包含消费者传播的事务附件
     * @return 下游原始结果
     * @throws RpcException 下游异常，恢复上下文后原样抛出
     */
    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        String xid = attachment(invocation, RootContext.KEY_XID);
        if (StrUtil.isBlank(xid)) {
            return invoker.invoke(invocation);
        }
        String branch = attachment(invocation, RootContext.KEY_BRANCH_TYPE);
        String previous = RootContext.getXID();
        BranchType previousBranch = RootContext.unbindBranchType();
        try {
            RootContext.bind(xid);
            if (BranchType.TCC.name().equalsIgnoreCase(branch)) {
                RootContext.bindBranchType(BranchType.TCC);
            }
            return invoker.invoke(invocation);
        } finally {
            RootContext.unbindBranchType();
            RootContext.unbind();
            if (previous != null) {
                RootContext.bind(previous);
            }
            if (previousBranch != null) {
                RootContext.bindBranchType(previousBranch);
            }
        }
    }

    /**
     * 保留 Seata 官方附件名优先级，并兼容小写的 HTTP 元数据。
     *
     * @param invocation 当前调用
     * @param key Seata 标准附件名
     * @return 非空附件值，未传播时为 null
     */
    private String attachment(Invocation invocation, String key) {
        return StrUtil.firstNonBlank(invocation.getAttachment(key),
                invocation.getAttachment(key.toLowerCase(Locale.ROOT)));
    }
}
