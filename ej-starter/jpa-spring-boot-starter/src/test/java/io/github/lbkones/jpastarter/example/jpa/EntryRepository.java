package io.github.lbkones.jpastarter.example.jpa;

import io.github.lbkones.datasource.dynamic.DataSource;
import io.github.lbkones.jpastarter.example.jpa.SharedTransactionTest.Entry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 由 JPA Starter 自动扫描的测试仓库，复用混合持久层测试的实体。
 * 写入时立即刷新到实际连接，提交、回滚和实体管理器的释放由 Spring 负责。
 */
public interface EntryRepository extends JpaRepository<Entry, Long> {

    /**
     * 在仓库接口上指定报表库，借助派生查询验证代理在开启只读事务前完成路由。
     *
     * @return 按主键升序排列的报表库记录，单库模式下返回主库记录
     */
    @DataSource("report")
    @Transactional(readOnly = true)
    List<Entry> findAllByOrderByIdAsc();
}
