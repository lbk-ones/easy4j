package com.example.easy4jatprobe;

import lombok.RequiredArgsConstructor;
import org.apache.seata.spring.annotation.GlobalTransactional;
import org.springframework.stereotype.Service;

/**
 * 在事务发起端协调两个独立的本地事务，第二次请求在两个分支成功后触发回滚。
 */
@Service
@RequiredArgsConstructor
public class Transfer {
    private final BranchWriter writer;
    private final BranchClient client;

    /**
     * 等待两个本地事务提交并核对远端标识，确保回滚样本没有在写入前提前失败。
     *
     * @param id 业务编号
     * @param cancel 为真时在最后一步抛出指定的验证异常
     * @return 正常提交的全局事务标识
     * @throws IllegalStateException 下游未收到同一事务
     * @throws Cancel 两个分支完成后主动请求回滚
     */
    @GlobalTransactional(rollbackFor = Exception.class)
    public String submit(Long id, boolean cancel) {
        String xid = writer.write(id);
        var reply = client.save(id);
        if (!reply.isSuccess() || !xid.equals(reply.getData())) {
            throw new IllegalStateException("分支事务标识不匹配");
        }
        if (cancel) {
            throw new Cancel(xid);
        }
        return xid;
    }

    /**
     * 区分预期的人工回滚与真实的网络、数据库或事务处理异常。
     */
    static final class Cancel extends RuntimeException {
        /**
         * 保存已核对的标识供事务边界外断言。
         *
         * @param xid 本次事务标识
         */
        Cancel(String xid) {
            super(xid);
        }
    }
}
