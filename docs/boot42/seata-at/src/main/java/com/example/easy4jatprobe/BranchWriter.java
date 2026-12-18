package com.example.easy4jatprobe;

import io.github.lbkones.dbaccess.orm.IDBAccess;
import lombok.RequiredArgsConstructor;
import org.apache.seata.core.context.RootContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 在当前节点使用 Easy4j ORM 与 Spring 本地事务登记一条 AT 写入。
 */
@Service
@RequiredArgsConstructor
public class BranchWriter {
    private final IDBAccess database;

    /**
     * 在业务线程读取 XID 并存入当前节点自己的数据库。
     *
     * @param id 独立的业务主键
     * @return 一阶段写入的事务标识
     * @throws IllegalStateException 当前线程没有加入全局事务
     */
    @Transactional
    public String write(Long id) {
        String xid = RootContext.getXID();
        if (xid == null) {
            throw new IllegalStateException("未收到全局事务标识");
        }
        var entry = new Entry();
        entry.setId(id);
        entry.setXid(xid);
        database.save(entry, Entry.class);
        return xid;
    }
}
