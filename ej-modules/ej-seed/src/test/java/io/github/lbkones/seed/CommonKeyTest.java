package io.github.lbkones.seed;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.seed.CommonKey.SYS_WORK_IP;
import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.net.NetUtil;
import io.github.lbkones.pure.system.SystemUtil;
import io.github.lbkones.pure.system.SysConstant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;

import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 验证节点号的来源及降级边界。直接执行节点选择流程，避免改变进程共享生成器的编号。
 */
class CommonKeyTest {

    /**
     * 用带符号字节检查 MAC 的高低位顺序，覆盖无网卡、无硬件地址和地址过短的情况。
     *
     * @throws SocketException 模拟网卡读取失败
     */
    @Test
    void extractsFiveBitsFromTheMacSuffix() throws SocketException {
        NetworkInterface network = mock(NetworkInterface.class);
        assertEquals(1, CommonKey.machineId(null));
        assertEquals(0, CommonKey.machineId(network));
        when(network.getHardwareAddress()).thenReturn(new byte[]{1});
        assertEquals(0, CommonKey.machineId(network));
        when(network.getHardwareAddress()).thenReturn(new byte[]{0, 1, 2, 3, (byte) 0xc0, (byte) 0x85});
        assertEquals(23, CommonKey.machineId(network));
    }

    /**
     * 模拟禁止读取网卡的容器。禁用建表时不获取 ORM，正常进程号直接参与散列，
     * 小进程号替换后使用相同算法，显式指定的零号节点仍然有效。
     */
    @Test
    void usesProcessIdentityWithoutDatabaseAccess() {
        var env = new MockEnvironment().withProperty(SysConstant.DISABLED_DB_AUTO_DDL, "true");
        try (var ignored = Easy4j.useEnvironment(env);
             var database = mockStatic(OrmInternal.class);
             var network = mockStatic(NetUtil.class);
             var system = mockStatic(SystemUtil.class);
             var random = mockStatic(RandomUtil.class)) {
            network.when(NetUtil::getLocalhost).thenThrow(new SecurityException("禁止读取网卡"));
            system.when(SystemUtil::getCurrentPID).thenReturn(12345L, 1L);
            random.when(() -> RandomUtil.randomInt(10, 4_194_304)).thenReturn(45678);
            assertEquals("012345".hashCode() & 31, CommonKey.getWorkerId());
            assertEquals("045678".hashCode() & 31, CommonKey.getWorkerId());
            random.verify(() -> RandomUtil.randomInt(10, 4_194_304));
            env.setProperty("easy4j.seed-worker-id", "0");
            assertEquals(0, CommonKey.getWorkerId());
            database.verifyNoInteractions();
        }
    }

    /**
     * 多个地址无法确定主网卡时不访问数据库，获取 ORM 失败时回退到相同的本地算法。
     */
    @Test
    void fallsBackForAmbiguousAddressesAndUnavailableDatabase() {
        try (var ignored = Easy4j.useEnvironment(new MockEnvironment());
             var database = mockStatic(OrmInternal.class);
             var network = mockStatic(NetUtil.class);
             var system = mockStatic(SystemUtil.class)) {
            network.when(NetUtil::localIpv4s).thenReturn(Set.of("10.0.0.1", "10.0.0.2"), Set.of("10.0.0.1"));
            network.when(NetUtil::getLocalhost).thenThrow(new SecurityException("禁止读取网卡"));
            system.when(SystemUtil::getCurrentPID).thenReturn(1000L);
            assertEquals("01000".hashCode() & 31, CommonKey.getWorkerId());
            database.verifyNoInteractions();
            database.when(OrmInternal::getNoTransactionOrm).thenThrow(new IllegalStateException("主库不可用"));
            assertEquals("01000".hashCode() & 31, CommonKey.getWorkerId());
        }
    }

    /**
     * 复用已有节点编号，在表中有空位时分配未占用编号。
     * 当编号耗尽或当前记录无效时，保留整张表并回退到本机算法。
     */
    @Test
    void preservesExistingRegistrationsAndNeverClearsTheTable() {
        IDBAccess access = mock(IDBAccess.class);
        var occupied = IntStream.rangeClosed(1, 31).mapToObj(i -> row("10.0.0." + i, i)).toList();
        when(access.queryAll(SYS_WORK_IP.class))
                .thenReturn(occupied)
                .thenReturn(List.of(occupied.get(0), occupied.get(2)))
                .thenReturn(occupied)
                .thenReturn(List.of(row("10.0.0.32", 32)));
        try (var ignored = Easy4j.useEnvironment(new MockEnvironment());
             var database = mockStatic(OrmInternal.class);
             var network = mockStatic(NetUtil.class);
             var system = mockStatic(SystemUtil.class)) {
            database.when(OrmInternal::getNoTransactionOrm).thenReturn(access);
            network.when(NetUtil::localIpv4s).thenReturn(Set.of("10.0.0.31"), Set.of("10.0.0.32"));
            network.when(NetUtil::getLocalhost).thenThrow(new SecurityException("禁止读取网卡"));
            system.when(SystemUtil::getCurrentPID).thenReturn(1000L);
            assertEquals(31, CommonKey.getWorkerId());
            assertEquals(2, CommonKey.getWorkerId());
            assertEquals("01000".hashCode() & 31, CommonKey.getWorkerId());
            assertEquals("01000".hashCode() & 31, CommonKey.getWorkerId());
            var saved = ArgumentCaptor.forClass(SYS_WORK_IP.class);
            verify(access).save(saved.capture(), eq(SYS_WORK_IP.class));
            assertEquals("10.0.0.32", saved.getValue().getIp());
            assertEquals(2, saved.getValue().getNum());
            verify(access, times(4)).queryAll(SYS_WORK_IP.class);
            verifyNoMoreInteractions(access);
        }
    }

    /**
     * 准备节点表中的一条映射，用于模拟已有分配和越界数据。
     *
     * @param address 登记的 IPv4 地址
     * @param number 表中保存的工作节点号
     * @return 本次测试独占的映射对象
     */
    private static SYS_WORK_IP row(String address, int number) {
        var row = new SYS_WORK_IP();
        row.setIp(address);
        row.setNum(number);
        return row;
    }
}
