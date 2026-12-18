package com.example.easy4jatprobe;

import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.log.RequestLog;
import io.github.lbkones.idempotent.WebIdempotent;
import lombok.RequiredArgsConstructor;
import org.apache.seata.core.context.RootContext;
import org.springframework.web.bind.annotation.*;

/**
 * 仅供本机隔离验证的两个进程调用。单工作线程便于复查下一个请求的上下文。
 */
@RestController
@RequiredArgsConstructor
public class ProbeController {
    private final Transfer transfer;
    private final BranchWriter writer;

    /**
     * 从全局事务外部发起提交或回滚，仅捕获预期的人工回滚。
     *
     * @param id 业务主键
     * @param cancel 是否在两个分支都完成后回滚
     * @return 实际完成的动作和已验证的一致 XID
     */
    @PostMapping("/transfer/{id}")
    @RequestLog
    @WebIdempotent
    public EasyResult<String> submit(@PathVariable Long id, @RequestParam boolean cancel) {
        try {
            return EasyResult.ok("commit/" + transfer.submit(id, cancel));
        } catch (Transfer.Cancel rollback) {
            return EasyResult.ok("rollback/" + rollback.getMessage());
        }
    }

    /**
     * 由上游通过 OpenFeign 发起，使用当前线程绑定的事务。
     *
     * @param id 业务主键
     * @return 本地分支提交后返回的 XID
     */
    @PostMapping("/branch/{id}")
    @RequestLog
    @WebIdempotent
    public EasyResult<String> save(@PathVariable Long id) {
        return EasyResult.ok(writer.write(id));
    }

    /**
     * 在不携带 XID 的新请求中检查前一个请求是否污染工作线程。
     *
     * @return 当前线程无事务时为真
     */
    @GetMapping("/idle")
    public EasyResult<Boolean> idle() {
        return EasyResult.ok(RootContext.getXID() == null);
    }
}
