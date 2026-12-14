package easy4j.module.seatadubbo3;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.naming.pojo.Instance;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.net.ConnectionString;
import org.apache.dubbo.config.annotation.DubboReference;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;
import org.apache.seata.core.context.RootContext;
import org.apache.seata.spring.annotation.GlobalTransactional;
import org.apache.seata.rm.tcc.api.BusinessActionContext;
import org.apache.seata.rm.tcc.api.LocalTCC;
import org.apache.seata.rm.tcc.api.TwoPhaseBusinessAction;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Import;

import java.net.ServerSocket;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 仅在显式指定本机测试协调器时启动，使用真实 Dubbo 网络协议和 Seata 全局事务。
 * 提供端使用独立工作线程，调用结束后在同一个线程上验证事务上下文已经释放。
 */
@EnabledIfSystemProperty(named = "dns.seata", matches = "127[.]0[.]0[.]1:[0-9]+")
public class SeataTransactionTest {

    /**
     * 通过实际事务切面分别执行提交与异常回滚，核对远端与发起端的事务标识。
     *
     * @throws Exception 测试端口分配、事务协调或应用生命周期失败
     */
    @Test
    void commitAndRollbackOverDubbo() throws Exception {
        int port;
        try (var reservation = new ServerSocket(0)) {
            port = reservation.getLocalPort();
        }
        var args = ListTs.mutableListOf(
                "--spring.main.web-application-type=none",
                "--spring.application.name=seata-dubbo-test",
                "--easy4j.seata-enable=true",
                "--easy4j.seata-tx-group=dns_test_tx",
                "--dubbo.registry.address=N/A",
                "--dubbo.application.qos-enable=false",
                "--dubbo.protocol.threads=1",
                "--dubbo.protocol.port=" + port,
                "--logging.level.root=WARN");
        String address = System.getProperty("dns.seata");
        String nacos = System.getProperty("dns.nacos");
        if (nacos == null) {
            args.add("--easy4j.seata-registry-type=file");
            args.add("--seata.service.grouplist.default=" + address);
            verifyTransactions(args.toArray(String[]::new));
            return;
        }
        /*
         * 使用独立分组临时登记已运行的本地协调器，验证客户端真实查询指定的集群，
         * 结束后只撤销本次登记，不接触已有服务。
         */
        assertTrue(nacos.matches("127[.]0[.]0[.]1:[0-9]+"));
        String group = "TX_" + UUID.randomUUID().toString().replace("-", "");
        var naming = NacosFactory.createNamingService(nacos);
        Instance tc = new Instance();
        tc.setIp("127.0.0.1");
        tc.setPort(ConnectionString.parse(address).port(-1));
        tc.setClusterName("dns-cluster");
        try {
            naming.registerInstance("seata-server", group, tc);
            args.add("--easy4j.seata-nacos-url=" + nacos);
            args.add("--easy4j.seata-nacos-cluster=dns-cluster");
            args.add("--easy4j.seata-nacos-group=" + group);
            verifyTransactions(args.toArray(String[]::new));
        } finally {
            try {
                naming.deregisterInstance("seata-server", group, tc);
            } finally {
                naming.shutDown();
            }
        }
    }

    /**
     * 两种协调器发现方式复用同一组事务断言，退出时关闭 Dubbo 和 Seata 客户端。
     *
     * @param args 本轮启动的端口与连接配置
     */
    private void verifyTransactions(String[] args) {
        try (var application = SpringApplication.run(Application.class, args)) {
            var client = application.getBean(Client.class);
            var branch = application.getBean(BranchResult.class);
            client.run(false);
            await().untilAsserted(() -> assertEquals("commit", branch.result.get()));
            assertNull(RootContext.getXID());
            assertNull(client.read());
            branch.result.set(null);
            var failure = assertThrows(IllegalStateException.class, () -> client.run(true));
            assertEquals("rollback-probe", failure.getMessage());
            await().untilAsserted(() -> assertEquals("rollback", branch.result.get()));
            assertNull(RootContext.getXID());
            assertNull(client.read());
        }
    }

    /**
     * 仅扫描测试服务和客户端，使用模块实际的 Spring Boot 自动配置与 Dubbo SPI。
     */
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableDubbo(scanBasePackageClasses = Provider.class)
    @Import({Client.class, BranchResult.class, Reservation.class})
    public static class Application {
    }

    /**
     * 返回调用线程当前的全局事务标识，缺少事务时返回空值。
     */
    public interface Probe {

        /**
         * 读取提供者工作线程的事务标识。
         *
         * @return 当前事务标识，非事务调用返回 null
         */
        String read();
    }

    /**
     * 分支回调运行于 Seata 工作线程，使用原子引用跨线程记录终态。
     */
    public static class BranchResult {
        private final AtomicReference<String> result = new AtomicReference<>();
    }

    /**
     * 提供方本地 TCC 资源。确认与撤销由真实 TC 驱动，无需业务数据库或防悬挂表。
     */
    @LocalTCC
    public static class Reservation {

        @Autowired
        private BranchResult branch;

        /**
         * 为远程收到的事务登记一个分支。
         *
         * @param action Seata 切面为本次调用提供的事务上下文
         * @return 当前分支所属的全局事务标识
         */
        @TwoPhaseBusinessAction(name = "dnsReservation", commitMethod = "confirm", rollbackMethod = "cancel")
        public String prepare(BusinessActionContext action) {
            return action.getXid();
        }

        /**
         * 处理协调器的二阶段提交，重复确认保持相同状态。
         *
         * @param action 已提交的分支上下文
         * @return 已确认时为真
         */
        public boolean confirm(BusinessActionContext action) {
            branch.result.set("commit");
            return true;
        }

        /**
         * 处理协调器的二阶段回滚，重复撤销保持相同状态。
         *
         * @param action 需回滚的分支上下文
         * @return 已撤销时为真
         */
        public boolean cancel(BusinessActionContext action) {
            branch.result.set("rollback");
            return true;
        }
    }

    /**
     * 提供端只在已有事务时登记分支，接口参数不携带任何事务信息。
     */
    @DubboService
    public static class Provider implements Probe {

        @Autowired
        private Reservation reservation;

        /**
         * 读取过滤器绑定到当前线程的事务标识。
         *
         * @return 全局事务标识，无事务时为 null
         */
        @Override
        public String read() {
            return RootContext.inGlobalTransaction() ? reservation.prepare(null) : null;
        }
    }

    /**
     * 通过真实代理发起同步调用，强制使用网络传输，排除同线程本地调用的干扰。
     */
    public static class Client {

        @DubboReference(url = "dubbo://127.0.0.1:${dubbo.protocol.port}", scope = "remote", retries = 0)
        private Probe probe;

        /**
         * 在事务外访问相同的提供者，排查上下文残留。
         *
         * @return 工作线程的事务标识，正常情况下为 null
         */
        public String read() {
            return probe.read();
        }

        /**
         * 在事务内访问远端，核对提供方登记的分支和本地事务一致。
         *
         * @param fail 是否在调用完成后触发业务异常
         * @throws IllegalStateException 测试主动触发回滚
         */
        @GlobalTransactional
        public void run(boolean fail) {
            assertNotNull(RootContext.getXID());
            assertEquals(RootContext.getXID(), probe.read());
            if (fail) {
                throw new IllegalStateException("rollback-probe");
            }
        }
    }
}
