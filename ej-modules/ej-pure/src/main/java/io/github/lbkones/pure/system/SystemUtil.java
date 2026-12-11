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
package io.github.lbkones.pure.system;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.net.NetUtil;

import java.io.File;
import java.io.PrintWriter;
import java.lang.management.ClassLoadingMXBean;
import java.lang.management.CompilationMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryManagerMXBean;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.OperatingSystemMXBean;
import java.lang.management.ThreadMXBean;
import java.net.InetAddress;
import java.util.List;
import java.util.regex.Pattern;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.util.Locale;

/**
 * 提供 JVM 和操作系统的常用状态。访问受 JVM 权限约束，操作系统和内存值在调用时读取。
 */
public final class SystemUtil {
    /**
     * 保存一次操作系统属性读取结果。
     *
     * @param name 操作系统名称
     * @param version 操作系统版本
     * @param arch 系统架构
     */
    public record OsInfo(String name, String version, String arch) {
        /**
         * 判断系统名称是否以 Windows 开头。
         *
         * @return Windows 系统返回 true
         */
        public boolean isWindows() {
            return name.toLowerCase(Locale.ROOT).startsWith("windows");
        }

        /**
         * 判断系统名称是否以 Linux 开头。
         *
         * @return Linux 系统返回 true
         */
        public boolean isLinux() {
            return name.toLowerCase(Locale.ROOT).startsWith("linux");
        }

        /**
         * 判断系统名称是否表示 macOS 或 Darwin。
         *
         * @return macOS 或 Darwin 返回 true
         */
        public boolean isMac() {
            String lowerName = name.toLowerCase(Locale.ROOT);
            return lowerName.startsWith("mac") || lowerName.equals("darwin");
        }
    }

    /**
     * 通过静态方法读取运行环境。
     *
     */
    private SystemUtil() {

    }

    /**
     * 读取系统属性，属性缺失时读取同名环境变量。
     *
     * @param key 非空属性或环境变量名
     * @return 找到的值，均缺失时返回 null
     */
    public static String get(String key) {
        String value = System.getProperty(key);
        return value == null ? System.getenv(key) : value;
    }

    /**
     * 读取操作系统名称、版本和硬件架构。
     *
     * @return 当前操作系统的信息
     */
    public static OsInfo getOsInfo() {
        return new OsInfo(System.getProperty("os.name", ""), System.getProperty("os.version", ""),
                System.getProperty("os.arch", ""));
    }

    /**
     * 取得 JVM 提供的运行信息管理接口。
     *
     * @return 运行时管理接口
     */
    public static RuntimeMXBean getRuntimeMXBean() {
        return ManagementFactory.getRuntimeMXBean();
    }

    /**
     * 读取当前 JVM 进程号。
     *
     * @return 本进程号
     */
    public static long getCurrentPID() {
        return ProcessHandle.current().pid();
    }

    /**
     * 读取 JVM 当前可用的逻辑处理器数。
     *
     * @return 可用逻辑处理器数量
     */
    public static int getProcessorCount() {
        return Runtime.getRuntime().availableProcessors();
    }

    /**
     * 读取 JVM 当前分配的堆容量。
     *
     * @return 堆容量字节数
     */
    public static long getTotalMemory() {
        return Runtime.getRuntime().totalMemory();
    }

    /**
     * 读取当前分配堆中尚未使用的空间。
     *
     * @return 可用堆容量字节数
     */
    public static long getFreeMemory() {
        return Runtime.getRuntime().freeMemory();
    }

    /**
     * 读取 JVM 堆容量上限。
     *
     * @return 堆容量上限字节数
     */
    public static long getMaxMemory() {
        return Runtime.getRuntime().maxMemory();
    }


    /**
     * 查询系统属性或环境变量，缺失时返回默认值。
     *
     * @param key 非空配置键
     * @param fallback 缺省值，可为空
     * @return 配置值或缺省值
     */
    public static String get(String key, String fallback) {
        String value = get(key);
        return value == null ? fallback : value;
    }

    /**
     * 读取布尔环境配置，解析失败时使用默认值。
     *
     * @param key 非空配置键
     * @param fallback 默认布尔值
     * @return 解析值或默认值
     */
    public static boolean getBoolean(String key, boolean fallback) {
        return Convert.toBool(get(key), fallback);
    }

    /**
     * 读取整数环境配置。
     *
     * @param key 非空配置键
     * @param fallback 无法取得整数时的默认值
     * @return 整数值或默认值
     */
    public static int getInt(String key, int fallback) {
        return Convert.toInt(get(key), fallback);
    }

    /**
     * 读取长整数环境配置。
     *
     * @param key 非空配置键
     * @param fallback 无法取得整数时的默认值
     * @return 长整数值或默认值
     */
    public static long getLong(String key, long fallback) {
        return Convert.toLong(get(key), fallback);
    }

    /**
     * 读取Java 运行目录。
     *
     * @return Java 运行目录，缺失时返回 null
     */
    public static String getJavaHomeDir() {
        return System.getProperty("java.home");
    }

    /**
     * 读取当前用户名称。
     *
     * @return 当前用户名称，缺失时返回 null
     */
    public static String getUserName() {
        return System.getProperty("user.name");
    }

    /**
     * 读取用户主目录。
     *
     * @return 用户主目录，缺失时返回 null
     */
    public static String getHomeDir() {
        return System.getProperty("user.home");
    }

    /**
     * 读取JVM 工作目录。
     *
     * @return JVM 工作目录，缺失时返回 null
     */
    public static String getWorkingDir() {
        return System.getProperty("user.dir");
    }

    /**
     * 读取临时文件目录。
     *
     * @return 临时文件目录，缺失时返回 null
     */
    public static String getTempDir() {
        return System.getProperty("java.io.tmpdir");
    }

    /**
     * 读取操作系统名称。
     *
     * @return 操作系统名称，缺失时返回 null
     */
    public static String getOsName() {
        return System.getProperty("os.name");
    }

    /**
     * 读取操作系统架构。
     *
     * @return 操作系统架构，缺失时返回 null
     */
    public static String getOsArchitecture() {
        return System.getProperty("os.arch");
    }

    /**
     * 读取操作系统版本。
     *
     * @return 操作系统版本，缺失时返回 null
     */
    public static String getOsVersion() {
        return System.getProperty("os.version");
    }

    /**
     * 读取Java 版本文本。
     *
     * @return Java 版本文本，缺失时返回 null
     */
    public static String getJavaVersion() {
        return System.getProperty("java.version");
    }

    /**
     * 读取Java 发行商。
     *
     * @return Java 发行商，缺失时返回 null
     */
    public static String getJavaVendor() {
        return System.getProperty("java.vendor");
    }

    /**
     * 按系统路径分隔符分割应用类路径。
     *
     * @return 类路径项数组，属性为空时返回空数组
     */
    public static String[] getSystemClasspath() {
        String classPath = System.getProperty("java.class.path", "");
        return classPath.isEmpty() ? new String[0] : classPath.split(Pattern.quote(File.pathSeparator), -1);
    }

    /**
     * 读取当前 Java 运行时的主版本号。
     *
     * @return Java 主版本号
     */
    public static int getJavaVersionNumber() {
        return Runtime.version().feature();
    }

    /**
     * 判断当前 Java 主版本是否达到要求。
     *
     * @param feature 要求的最低主版本号
     * @return 达到要求时返回 true
     */
    public static boolean isAtLeastJavaVersion(int feature) {
        return getJavaVersionNumber() >= feature;
    }

    /**
     * 检测当前系统是否为 Windows。
     *
     * @return 是 Windows 时返回 true
     */
    public static boolean isWindows() {
        return getOsInfo().isWindows();
    }

    /**
     * 检测当前系统是否为 Linux。
     *
     * @return 是 Linux 时返回 true
     */
    public static boolean isLinux() {
        return getOsInfo().isLinux();
    }

    /**
     * 检测当前系统是否为 Mac。
     *
     * @return 是 Mac 时返回 true
     */
    public static boolean isMac() {
        return getOsInfo().isMac();
    }

    /**
     * 读取 JVM 当前已分配堆中的已使用字节数。
     *
     * @return 堆使用量，单位字节
     */
    public static long getUsedMemory() {
        return getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    /**
     * 估算距离 JVM 堆上限尚可分配的空间。
     *
     * @return 尚可使用的堆字节数
     */
    public static long getAvailableMemory() {
        return Math.max(0, getMaxMemory() - getUsedMemory());
    }

    /**
     * 取得当前 JVM 存活的线程数。
     *
     * @return 管理接口统计的当前线程数
     */
    public static int getTotalThreadCount() {
        return getThreadMXBean().getThreadCount();
    }

    /**
     * 取得用于读取类加载信息的 JDK 管理接口。
     *
     * @return JVM 管理接口，编译器接口在未提供时可能为空
     */
    public static ClassLoadingMXBean getClassLoadingMXBean() {
        return ManagementFactory.getClassLoadingMXBean();
    }

    /**
     * 取得用于读取堆与非堆内存信息的 JDK 管理接口。
     *
     * @return JVM 管理接口，编译器接口在未提供时可能为空
     */
    public static MemoryMXBean getMemoryMXBean() {
        return ManagementFactory.getMemoryMXBean();
    }

    /**
     * 取得用于读取线程信息的 JDK 管理接口。
     *
     * @return JVM 管理接口，编译器接口在未提供时可能为空
     */
    public static ThreadMXBean getThreadMXBean() {
        return ManagementFactory.getThreadMXBean();
    }

    /**
     * 取得用于读取操作系统监控信息的 JDK 管理接口。
     *
     * @return JVM 管理接口，编译器接口在未提供时可能为空
     */
    public static OperatingSystemMXBean getOperatingSystemMXBean() {
        return ManagementFactory.getOperatingSystemMXBean();
    }

    /**
     * 取得用于读取JIT 编译信息的 JDK 管理接口。
     *
     * @return JVM 管理接口，编译器接口在未提供时可能为空
     */
    public static CompilationMXBean getCompilationMXBean() {
        return ManagementFactory.getCompilationMXBean();
    }

    /**
     * 枚举 内存池的 JDK 管理接口。
     *
     * @return 内存池接口快照列表
     */
    public static List<MemoryPoolMXBean> getMemoryPoolMXBeans() {
        return List.copyOf(ManagementFactory.getMemoryPoolMXBeans());
    }

    /**
     * 枚举 内存管理器的 JDK 管理接口。
     *
     * @return 内存管理器接口快照列表
     */
    public static List<MemoryManagerMXBean> getMemoryManagerMXBeans() {
        return List.copyOf(ManagementFactory.getMemoryManagerMXBeans());
    }

    /**
     * 枚举 垃圾收集器的 JDK 管理接口。
     *
     * @return 垃圾收集器接口快照列表
     */
    public static List<GarbageCollectorMXBean> getGarbageCollectorMXBeans() {
        return List.copyOf(ManagementFactory.getGarbageCollectorMXBeans());
    }

    /**
     * 查询本地主机名，使用项目的本机地址探测。
     *
     * @return 主机名，无法取得本机地址时返回 null
     */
    public static String getHostName() {
        InetAddress host = NetUtil.getLocalhost();
        return host == null ? null : host.getHostName();
    }

    /**
     * 取得本机可用地址的文本表示。
     *
     * @return 本机地址，无法取得地址时返回 null
     */
    public static String getHostAddress() {
        InetAddress host = NetUtil.getLocalhost();
        return host == null ? null : host.getHostAddress();
    }

    /**
     * 将系统概要及堆状态打印到指定输出。
     *
     * @param output 非空输出，由调用方关闭
     */
    public static void dumpSystemInfo(PrintWriter output) {
        output.println(info());
        output.println("heapUsed=" + getUsedMemory() + ", heapMax=" + getMaxMemory() + ", threads=" + getTotalThreadCount());
        output.flush();
    }

    /**
     * 将系统概要及堆状态打印到标准输出。
     *
     */
    public static void dumpSystemInfo() {
        dumpSystemInfo(new PrintWriter(System.out));
    }

    /**
     * 汇总常用环境信息供日志显示。
     *
     * @return 操作系统、Java 版本、处理器数和进程号组成的文本
     */
    public static String info() {
        return getOsInfo() + ", java=" + Runtime.version() + ", processors=" + getProcessorCount()
                + ", pid=" + getCurrentPID();
    }

}
