package com.example.easy4jatprobe;

import io.github.lbkones.common.header.EasyResult;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 使用实际的 OpenFeign 代理。业务参数只包含编号，XID 必须由事务组件传递。
 */
@FeignClient(name = "at-branch", url = "${PROBE_PEER}")
public interface BranchClient {

    /**
     * 在下游进程独立提交 AT 一阶段分支。
     *
     * @param id 本轮写入编号
     * @return 提供端获取的事务标识
     */
    @PostMapping("/branch/{id}")
    EasyResult<String> save(@PathVariable("id") Long id);
}
