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
package io.github.lbkones.rpc.utils;
import com.sun.management.OperatingSystemMXBean;
import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.hardware.GlobalMemory;
import oshi.hardware.HardwareAbstractionLayer;
import oshi.software.os.FileSystem;
import oshi.software.os.OSFileStore;
import oshi.software.os.OperatingSystem;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Optional;

public class MetricsCollector {
    /**
     * 系统 CPU 平均负载采样的阻塞时长，单位为毫秒。
     */
    private static final int CPU_SAMPLE_MILLIS = 100;
    /**
     * 资源指标统一保留的小数位数。
     */
    private static final int METRIC_SCALE = 2;
    /**
     * 资源使用比例转换为百分数的倍率。
     */
    private static final int PERCENT_FACTOR = 100;
    /**
     * 读取不到 cgroup CPU 周期时使用的时长，单位为微秒。
     */
    private static final int DEFAULT_CPU_PERIOD_MICROS = 100_000;
    /**
     * 没有可用 CPU 配额时的标识。
     */
    private static final long UNLIMITED_CPU_QUOTA = -1L;
    /**
     * 延续原有容器 CPU 指标计算的周期换算系数。
     */
    private static final int CPU_PERIOD_FACTOR = 1_000_000;
    /**
     * 应用工作目录的系统属性名。
     */
    private static final String WORKING_DIRECTORY_PROPERTY = "user.dir";
    /**
     * 容器数据卷的默认挂载点。
     */
    private static final String POD_MOUNT_POINT = "/data";
    /**
     * CPU 限额对应的 cgroup 文件。
     */
    private static final String CPU_QUOTA_FILE = "/sys/fs/cgroup/cpu/cpu.cfs_quota_us";
    /**
     * CPU 调度周期对应的 cgroup 文件。
     */
    private static final String CPU_PERIOD_FILE = "/sys/fs/cgroup/cpu/cpu.cfs_period_us";
    /**
     * CPU 累计使用时间对应的 cgroup 文件。
     */
    private static final String CPU_USAGE_FILE = "/sys/fs/cgroup/cpu/cpuacct.usage";
    /**
     * 容器内存上限对应的 cgroup 文件。
     */
    private static final String MEMORY_LIMIT_FILE = "/sys/fs/cgroup/memory/memory.limit_in_bytes";
    /**
     * 容器已用内存对应的 cgroup 文件。
     */
    private static final String MEMORY_USAGE_FILE = "/sys/fs/cgroup/memory/memory.usage_in_bytes";

    // Oshi 核心对象（初始化一次，线程安全）
    private static final SystemInfo SYSTEM_INFO = new SystemInfo();
    private static final HardwareAbstractionLayer HARDWARE = SYSTEM_INFO.getHardware();
    private static final OperatingSystem OS = SYSTEM_INFO.getOperatingSystem();
    private static final CentralProcessor CPU = HARDWARE.getProcessor();
    private static final GlobalMemory MEMORY = HARDWARE.getMemory();
    private static final FileSystem FILE_SYSTEM = OS.getFileSystem();

    // JVM 原生 API 对象
    private static final OperatingSystemMXBean JVM_OS_BEAN = 
            (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private static final MemoryMXBean JVM_MEM_BEAN = ManagementFactory.getMemoryMXBean();

    // 常量：单位转换（字节 -> MB/GB）
    private static final double BYTE_TO_MB = 1024.0 * 1024.0;
    private static final double BYTE_TO_GB = BYTE_TO_MB * 1024.0;

    // CPU 使用率计算：需要缓存上次的 CPU 时间片（保留这行代码，避免瞬时值不准）
    private static long[] PREVIOUS_CPU_TICKS = CPU.getSystemCpuLoadTicks();

    /**
     * 采集所有指标，填充 SystemMetrics 对象
     */
    public SystemMetrics collectAllMetrics() {
        SystemMetrics metrics = new SystemMetrics();

        // 1. 采集 CPU 指标（系统 + JVM 进程）
        collectCpuMetrics(metrics);
        // 2. 采集内存指标（系统 + JVM）
        collectMemoryMetrics(metrics);
        // 3. 采集磁盘指标（系统 + Pod）
        collectDiskMetrics(metrics);
        // 4. 采集 Pod 资源指标（K8s 环境下生效）
        if (isK8sEnvironment()) {
            collectPodMetrics(metrics);
        }

        return metrics;
    }

    // ------------------------------ CPU 指标采集 ------------------------------
    private void collectCpuMetrics(SystemMetrics metrics) {
        // 1. 系统 CPU 使用率（需对比两次 CPU 时间片，等待 100ms 保证准确性）
        double systemCpuLoad = CPU.getSystemCpuLoad(CPU_SAMPLE_MILLIS);
        metrics.setSystemCpuUsagePercentage(round(systemCpuLoad * PERCENT_FACTOR, METRIC_SCALE));

        // 2. JVM 进程 CPU 使用率（Java 7+ 支持，返回 0.0~N，N=CPU核心数）
        double jvmCpuLoad = JVM_OS_BEAN.getProcessCpuLoad();
        int cpuCoreCount = CPU.getLogicalProcessorCount();
        // 转换为百分比（如 8 核 CPU，进程占 4 核 → 4.0 → 400%）
        metrics.setJvmCpuUsagePercentage(round(jvmCpuLoad * PERCENT_FACTOR, METRIC_SCALE));
    }

    // ------------------------------ 内存指标采集 ------------------------------
    private void collectMemoryMetrics(SystemMetrics metrics) {
        // 1. 系统内存指标（总内存、已用内存）
        long systemTotalMem = MEMORY.getTotal(); // 总内存（字节）
        long systemAvailableMem = MEMORY.getAvailable(); // 可用内存（字节）
        long systemUsedMem = systemTotalMem - systemAvailableMem;

        metrics.setSystemMemoryMax(round(systemTotalMem / BYTE_TO_MB, METRIC_SCALE));
        metrics.setSystemMemoryUsed(round(systemUsedMem / BYTE_TO_MB, METRIC_SCALE));
        metrics.setSystemMemoryUsedPercentage(round((double) systemUsedMem / systemTotalMem * PERCENT_FACTOR, METRIC_SCALE));

        // 2. JVM 堆内存指标（默认统计堆内存，非堆可通过 getNonHeapMemoryUsage() 获取）
        MemoryUsage jvmHeapUsage = JVM_MEM_BEAN.getHeapMemoryUsage();
        long jvmHeapUsed = jvmHeapUsage.getUsed();
        long jvmHeapMax = jvmHeapUsage.getMax();

        metrics.setJvmMemoryUsed(round(jvmHeapUsed / BYTE_TO_MB, METRIC_SCALE));
        metrics.setJvmMemoryMax(round(jvmHeapMax / BYTE_TO_MB, METRIC_SCALE));
        metrics.setJvmMemoryUsedPercentage(round((double) jvmHeapUsed / jvmHeapMax * PERCENT_FACTOR, METRIC_SCALE));
    }

    // ------------------------------ 磁盘指标采集 ------------------------------
    private void collectDiskMetrics(SystemMetrics metrics) {
        // 系统磁盘：获取应用所在分区（如 /opt/app 所在的 / 分区）
        File appDir = new File(System.getProperty(WORKING_DIRECTORY_PROPERTY));
        Optional<OSFileStore> targetStore = FILE_SYSTEM.getFileStores().stream()
                .filter(store -> appDir.getAbsolutePath().startsWith(store.getMount()))
                .findFirst();

        if (targetStore.isPresent()) {
            OSFileStore store = targetStore.get();
            long diskTotal = store.getTotalSpace(); // 总容量（字节）
            long diskUsed = diskTotal - store.getUsableSpace(); // 已用容量（字节）

            metrics.setDiskTotal(round(diskTotal / BYTE_TO_GB, METRIC_SCALE));
            metrics.setDiskUsed(round(diskUsed / BYTE_TO_GB, METRIC_SCALE));
            metrics.setDiskUsedPercentage(round((double) diskUsed / diskTotal * PERCENT_FACTOR, METRIC_SCALE));
        }
    }

    // ------------------------------ Pod 指标采集（K8s 环境） ------------------------------
    private void collectPodMetrics(SystemMetrics metrics) {
        // 1. Pod CPU 使用率（基于 cgroup 配额）
        // Pod CPU 配额：/sys/fs/cgroup/cpu/cpu.cfs_quota_us（默认 -1 表示无限制）
        // Pod CPU 已用：/sys/fs/cgroup/cpu/cpuacct.usage（累计使用时间，纳秒）
        long cpuQuota = readCgroupLongValue(CPU_QUOTA_FILE, UNLIMITED_CPU_QUOTA);
        long cpuPeriod = readCgroupLongValue(CPU_PERIOD_FILE, DEFAULT_CPU_PERIOD_MICROS);
        long cpuUsedNanos = readCgroupLongValue(CPU_USAGE_FILE, 0);

        double podCpuUsage = 0.0;
        if (cpuQuota > 0) {
            // 计算 1 个周期内的使用率：(已用时间 / 周期) * (配额 / 周期) → 转换为百分比
            double usedRatio = (double) cpuUsedNanos / (cpuPeriod * CPU_PERIOD_FACTOR);
            podCpuUsage = round(usedRatio * (cpuQuota / (double) cpuPeriod) * PERCENT_FACTOR, METRIC_SCALE);
        }
        metrics.setPodCpuUsagePercentage(podCpuUsage);

        // 2. Pod 内存指标（基于 cgroup 配额）
        long podMemLimit = readCgroupLongValue(MEMORY_LIMIT_FILE, MEMORY.getTotal());
        long podMemUsed = readCgroupLongValue(MEMORY_USAGE_FILE, 0);

        metrics.setPodMemoryMax(round(podMemLimit / BYTE_TO_MB, METRIC_SCALE));
        metrics.setPodMemoryUsed(round(podMemUsed / BYTE_TO_MB, METRIC_SCALE));
        metrics.setPodMemoryUsedPercentage(round((double) podMemUsed / podMemLimit * PERCENT_FACTOR, METRIC_SCALE));

        // 3. Pod 磁盘指标（获取 PVC 挂载点，如 /data）
        // 假设 PVC 挂载在 /data，可通过配置文件指定挂载点
        String podMountPoint = POD_MOUNT_POINT;
        Optional<OSFileStore> podStore = FILE_SYSTEM.getFileStores().stream()
                .filter(store -> store.getMount().equals(podMountPoint))
                .findFirst();

        if (podStore.isPresent()) {
            OSFileStore store = podStore.get();
            long podDiskTotal = store.getTotalSpace();
            long podDiskUsed = podDiskTotal - store.getUsableSpace();

            metrics.setPodDiskTotal(round(podDiskTotal / BYTE_TO_GB, METRIC_SCALE));
            metrics.setPodDiskUsed(round(podDiskUsed / BYTE_TO_GB, METRIC_SCALE));
            metrics.setPodDiskUsedPercentage(round((double) podDiskUsed / podDiskTotal * PERCENT_FACTOR, METRIC_SCALE));
        }
    }

    // ------------------------------ 辅助方法 ------------------------------
    /**
     * 判断是否为 K8s 环境（检查环境变量或 cgroup 文件）
     */
    private boolean isK8sEnvironment() {
        // 方式1：检查 K8s 环境变量（Pod 内默认存在）
        if (System.getenv(KubernetesUtils.SERVICE_HOST_ENV) != null) {
            return true;
        }
        // 方式2：检查 cgroup 挂载路径（K8s 容器必挂载）
        return new File(CPU_QUOTA_FILE).exists();
    }

    /**
     * 读取 cgroup 文件中的长整型值（Pod 指标专用）
     */
    private long readCgroupLongValue(String path, long defaultValue) {
        try {
            String content = new String(Files.readAllBytes(Paths.get(path))).trim();
            return Long.parseLong(content);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    /**
     * 四舍五入保留指定小数位
     */
    private double round(double value, int scale) {
        return BigDecimal.valueOf(value)
                .setScale(scale, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
