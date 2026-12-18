package io.github.lbkones.dubbo3starter.dns.provider;

import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.rpc.heart.NodeHeartbeatManager;
import io.github.lbkones.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 使用实际 Starter 启动提供端，标准输入关闭时退出并注销两种协议的服务。
 * 只扫描提供端包，防止误注入本地消费者。
 */
@Easy4JStarter
@EnableDubbo
@EnableEasy4jRpc
public class ProviderApplication {

    /**
     * 启动完成后将实际分配的 RPC 端口写入就绪文件，保持服务直至测试进程释放管道。
     *
     * @param args 由集成测试构造的启动配置
     * @throws Exception 启动或标准输入读取失败
     */
    public static void main(String[] args) throws Exception {
        try (var application = SpringApplication.run(ProviderApplication.class, args)) {
            verifyDatabase(application);
            /*
             * 先写完端口再重命名，避免消费端在文件刚创建时读取空值。
             */
            Path ready = Path.of(application.getEnvironment().getRequiredProperty("probe.ready"));
            Path pending = Files.writeString(ready.resolveSibling("pending"), Integer.toString(NodeHeartbeatManager.port));
            Files.move(pending, ready);
            System.in.read();
        }
    }

    /**
     * 提供者仅使用 Nacos 中的开关，消费者仅使用本地文件。
     * 检查空库不产生系统表，也没有尝试查询不存在的号段、锁或日志表。
     *
     * @param application 完成所有启动回调的当前应用
     * @throws AssertionError 检测到数据库初始化或系统表访问
     */
    public static void verifyDatabase(ApplicationContext application) {
        var jdbc = new JdbcTemplate(application.getBean(DataSource.class));
        var tables = jdbc.queryForList(
                "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA='PUBLIC'", String.class);
        var sql = jdbc.queryForList("""
                SELECT SQL_STATEMENT FROM INFORMATION_SCHEMA.QUERY_STATISTICS
                WHERE UPPER(SQL_STATEMENT) LIKE '%SYS_%' AND SQL_STATEMENT NOT LIKE '%INFORMATION_SCHEMA%'
                """, String.class);
        if (!tables.isEmpty() || !sql.isEmpty() || application.containsBean("requestLogCleanupScheduler")
                || !Easy4j.isDbAutoDdlDisabled(application.getEnvironment())) {
            throw new AssertionError("禁用建表后仍执行初始化，表 " + tables + "，SQL " + sql);
        }
    }
}
