/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.seed;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.context.api.seed.SnowSeed;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.math.Snowflake;
import io.github.lbkones.pure.net.NetUtil;
import io.github.lbkones.pure.system.SystemUtil;
import io.github.lbkones.pure.text.StrUtil;
import lombok.Getter;
import lombok.Setter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Set;

/**
 * 为当前进程共享线程安全的雪花生成器，在首次注册或取号时确定工作节点号。
 * 禁用自动建表时跳过节点表。无法取得明确分配时按本机网卡和进程号推算，
 * 五位散列不能保证多进程之间的唯一性。
 *
 * @author bokun.li
 * @date 2023/11/19
 */
public class CommonKey implements SnowSeed {

    public static final Logger log = LoggerFactory.getLogger(CommonKey.class);
    public static final String HH_IP = InetAddress.getLoopbackAddress().getHostAddress();
    private static final int WORKER_COUNT = 32;
    private final Snowflake snowflake;

    /**
     * 沿用机房号 2 和已有 ID 位布局，网卡信息只参与工作节点号的推算。
     */
    private CommonKey() {
        snowflake = new Snowflake(getWorkerId(), 2L);
    }

    /**
     * 利用类初始化保证并发首次访问只分配一次节点号。
     */
    private static class CommonKeyHolder {
        private static final CommonKey INSTANCE = new CommonKey();
    }

    /**
     * 获取共享实例，首次调用时读取当前应用的启动配置。
     *
     * @return 本进程共用的雪花主键服务
     */
    public static CommonKey getCommonKey() {
        return CommonKeyHolder.INSTANCE;
    }

    /**
     * 禁止自动建表时优先使用显式配置，否则尝试按唯一的本机地址登记节点。
     * 禁用时不访问 ORM，无法确定节点时也不再重试数据库。
     *
     * @return 工作节点号，显式配置的取值范围由雪花生成器校验
     */
    static long getWorkerId() {
        if (Easy4j.isDbAutoDdlDisabled(null)) {
            Integer configured = Easy4j.getEjSysProperties().getSeedWorkerId();
            return configured != null ? configured : localWorkerId();
        }

        try {
            Set<String> addresses = NetUtil.localIpv4s();
            if (addresses.size() > 1) {
                String prefix = Easy4j.getEjSysProperties().getSeedIpSegment();
                if (StrUtil.isNotBlank(prefix)) {
                    addresses.removeIf(address -> !address.startsWith(prefix));
                }
            }
            /*
             * 多网卡仍有多个候选地址时，枚举顺序不能代表主网卡，避免登记错误的 IP。
             */
            if (addresses.size() == 1) {
                Integer registered = registerWorkerId(addresses.iterator().next());
                if (registered != null) {
                    return registered;
                }
            }
        } catch (RuntimeException failure) {
            log.warn("无法按 IP 登记雪花节点，改用本机信息推算工作节点号", failure);
        }
        return localWorkerId();
    }

    /**
     * 复用当前 IP 的有效编号，新节点沿用数据库从 1 开始的编号范围。
     * 只读取一次登记表，编号耗尽时保留其他运行中节点的记录。
     *
     * @param address 当前实例唯一匹配的非回环 IPv4 地址
     * @return 已登记或新保存的节点号，当前记录无效或无可用编号时返回空
     */
    private static Integer registerWorkerId(String address) {
        IDBAccess database = OrmInternal.getNoTransactionOrm();
        boolean[] assigned = new boolean[WORKER_COUNT];
        for (SYS_WORK_IP row : database.queryAll(SYS_WORK_IP.class)) {
            Integer number = row.getNum();
            boolean valid = number != null && number >= 0 && number < WORKER_COUNT;
            if (address.equals(row.getIp())) {
                return valid ? number : null;
            }
            if (valid) {
                assigned[number] = true;
            }
        }
        for (int number = 1; number < WORKER_COUNT; number++) {
            if (!assigned[number]) {
                SYS_WORK_IP row = new SYS_WORK_IP();
                row.setIp(address);
                row.setNum(number);
                database.save(row, SYS_WORK_IP.class);
                return number;
            }
        }
        return null;
    }

    /**
     * 参考 MyBatis-Plus Sequence 3.5.16，将网卡标识与进程号的十进制文本拼接后散列。
     * 无法读取网络信息时仍使用进程号，容器常见的小进程号在首次初始化时做一次随机替换。
     *
     * @return 取散列低十六位后映射到 0 至 31 的工作节点号
     */
    private static int localWorkerId() {
        int machine = 0;
        try {
            machine = machineId(NetworkInterface.getByInetAddress(NetUtil.getLocalhost()));
        } catch (SocketException | SecurityException failure) {
            log.warn("无法读取网卡，使用默认网卡标识推算雪花节点号", failure);
        }
        long pid;
        try {
            pid = SystemUtil.getCurrentPID();
        } catch (SecurityException | UnsupportedOperationException failure) {
            log.warn("无法读取进程号，使用容器环境的替代策略", failure);
            pid = 0;
        }
        if (pid < 10) {
            pid = RandomUtil.randomInt(10, 4_194_304);
        }
        String identity = Integer.toString(machine) + pid;
        return (identity.hashCode() & 0xffff) % WORKER_COUNT;
    }

    /**
     * 按 Sequence 的字节顺序组合 MAC 末两字节，倒数第二字节放在低位，
     * 右移六位后仅保留五位作为本机标识。
     *
     * @param network 本机地址对应的网卡，找不到时可为空
     * @return 无网卡时为 1，网卡未提供完整硬件地址时为 0，否则为五位标识
     * @throws SocketException 操作系统无法读取网卡硬件地址
     */
    static int machineId(NetworkInterface network) throws SocketException {
        if (network == null) return 1;
        byte[] mac = network.getHardwareAddress();
        if (mac == null || mac.length < 2) return 0;
        int suffix = Byte.toUnsignedInt(mac[mac.length - 2])
                | (Byte.toUnsignedInt(mac[mac.length - 1]) << 8);
        return (suffix >>> 6) % WORKER_COUNT;
    }

    /**
     * 通过共享生成器分配下一个主键。
     *
     * @return 十进制主键文本
     * @throws IllegalStateException 时钟回拨超限或等待下一毫秒时被中断
     */
    public static String gennerString() {
        return getCommonKey().snowflake.nextIdStr();
    }

    /**
     * 与字符串入口共享同一毫秒内的序列。
     *
     * @return 新分配的长整型主键
     * @throws IllegalStateException 时钟回拨超限或等待下一毫秒时被中断
     */
    public static long gennerLong() {
        return getCommonKey().snowflake.nextId();
    }

    /**
     * 保留旧版号段接口，本类只负责雪花主键。
     *
     * @param tag 业务键，当前实现不使用
     * @return 固定返回空字符串
     */
    public static String leafKey(String tag) {
        return "";
    }

    /**
     * 映射工作节点登记表，以 IP 为主键保存分配的工作节点号。
     */
    @Setter
    @Getter
    @JdbcTable(name = "sys_work_ip")
    static class SYS_WORK_IP implements Serializable {

        @JdbcColumn(name = "ip", isPrimaryKey = true)
        private String ip;
        private Integer num;
    }

    /**
     * 通过框架的雪花服务接口获取字符串主键。
     *
     * @return 共享生成器分配的十进制主键
     * @throws IllegalStateException 时钟回拨超限或等待下一毫秒时被中断
     */
    @Override
    public String nextIdStr() {
        return gennerString();
    }

    /**
     * 通过框架的雪花服务接口获取长整型主键。
     *
     * @return 共享生成器分配的主键
     * @throws IllegalStateException 时钟回拨超限或等待下一毫秒时被中断
     */
    @Override
    public long nextIdLong() {
        return gennerLong();
    }
}
