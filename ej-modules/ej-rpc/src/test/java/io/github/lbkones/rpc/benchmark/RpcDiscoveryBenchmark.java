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
package io.github.lbkones.rpc.benchmark;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.rpc.client.RpcClient;
import io.github.lbkones.rpc.codec.Codec;
import io.github.lbkones.rpc.enums.FrameType;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.enums.LbType;
import io.github.lbkones.registry.RegisterInfoType;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.registry.RetryType;
import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.rpc.exception.RpcTimeoutException;
import io.github.lbkones.rpc.heart.NodeHeartbeatInfo;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.registry.nacos.NacosRegistry;
import io.github.lbkones.rpc.serializable.SerializableFactory;
import io.github.lbkones.rpc.server.DefaultServerNode;
import io.github.lbkones.rpc.server.Node;
import io.github.lbkones.rpc.server.RpcServer;
import io.github.lbkones.rpc.utils.Host;

import java.io.DataInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.SocketException;
import java.nio.ByteBuffer;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * 本地性能基准。需手动运行，测试目标仅限隔离的 Nacos、H2 和故障注入端点。
 */
public final class RpcDiscoveryBenchmark {
    /**
     * 并发采样任务数。
     */
    private static final int LANES = 6;

    /**
     * 每种场景用于统计的样本数。
     */
    private static final int SAMPLES = 120;

    /**
     * 需要超过常规测量范围时的单次观测上限。
     */
    private static final long OBSERVE_TIMEOUT_MS = 12_000;

    /**
     * 单个基准业务方法，启动时解析一次。
     */
    private static final Method PING = pingMethod();

    private RpcDiscoveryBenchmark() {
    }

    /**
     * 选择发现、故障转移或被测提供者子进程模式。
     */
    public static void main(String[] args) {
        try {
            run(args);
        } catch (Exception | AssertionError e) {
            e.printStackTrace(System.err);
            // CLI 单独运行，异常后也要终止 JDBC 等依赖的进程级线程。
            System.exit(1);
        }
        System.exit(0);
    }

    /**
     * 执行指定场景，并在返回前释放该场景创建的资源。
     */
    private static void run(String[] args) throws Exception {
        switch (args[0]) {
            case "nacos" -> discovery(RegisterType.NACOS, args[1], args[2]);
            case "jdbc" -> discovery(RegisterType.JDBC, null, null);
            case "failover" -> failover(args[1], Integer.parseInt(args[2]));
            case "provider" -> provider(Integer.parseInt(args[1]));
            default -> throw new IllegalArgumentException("Unknown benchmark: " + args[0]);
        }
    }

    /**
     * 启动注册中心，完成预热后并发测量节点写入到消费者可选的延迟。
     */
    private static void discovery(RegisterType type, String address, String namespace) throws Exception {
        E4jRpcConfig config = config(type);
        if (type == RegisterType.NACOS) {
            config.getRegistryNacos().setServerAddr(address);
            config.getRegistryNacos().setNamespace(namespace);
            config.getRegistryNacos().setGroup("EJ_RPC_PERF_" + UUID.randomUUID().toString().replace("-", ""));
            config.getRegistryNacos().setCheckPeriod(60_000);
        }
        Registry consumer = IntegratedFactory.getRegistry(config);
        Registry publisher = type == RegisterType.NACOS ? new NacosRegistry(config.getRegistryNacos()) : consumer;
        try {
            consumer.start();
            publisher.start();
            List<Callable<List<Long>>> work = new ArrayList<>();
            for (int i = 0; i < LANES; i++) {
                String service = "discovery-" + i;
                int port = 19_000 + i;
                work.add(() -> discoveryLane(config, publisher, service, port));
            }
            summarize(type + "_DISCOVERY", parallel(work));
        } finally {
            if (publisher != consumer) {
                publisher.close();
            }
            IntegratedFactory.closeRegistry();
        }
    }

    /**
     * 保留每个服务的订阅，交替注册和删除同一个待测实例。
     */
    private static List<Long> discoveryLane(E4jRpcConfig config, Registry publisher, String service, int port) throws Exception {
        String key = RegisterInfoType.NODE.wrap(service, new Host("127.0.0.1", port));
        List<Long> trials = new ArrayList<>();
        DefaultServerNode.INSTANCE.availableNodes(service, config, "easy4j");
        for (int i = -2; i < SAMPLES / LANES; i++) {
            Thread.sleep(ThreadLocalRandom.current().nextInt(30, 850));
            publisher.put(key, heartbeat(), true);
            long start = System.nanoTime();
            await(() -> available(service, config).stream().anyMatch(node -> node.getHost().getPort() == port));
            if (i >= 0) {
                trials.add(System.nanoTime() - start);
            }
            publisher.delete(key);
            await(() -> available(service, config).isEmpty());
        }
        return trials;
    }

    /**
     * 保持故障实例注册记录不变，分别注入提供者进程退出和 TCP 丢包。
     */
    private static void failover(String blackholeIp, int blackholePort) throws Exception {
        E4jRpcConfig config = config(RegisterType.JDBC);
        ExecutorService sinks = Easy4jThreads.newCachedThreadPool("rpc-benchmark-sink-");
        try (RpcServer backup = new RpcServer(config);
             ServerSocket silent = new ServerSocket(0, 128, InetAddress.getLoopbackAddress())) {
            Host blackhole = new Host(blackholeIp, blackholePort);
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(blackholeIp, blackholePort), 500);
                throw new IllegalStateException("Blackhole endpoint unexpectedly accepted a connection");
            } catch (SocketTimeoutException expected) {
                System.out.println("TCP SYN DROP verified with a 500 ms connect budget");
            }
            AtomicInteger silentRequests = new AtomicInteger();
            sinks.submit(() -> {
                acceptWithoutReply(silent, sinks, silentRequests);
                return null;
            });
            backup.export("crash", Probe.class, () -> "backup");
            backup.export("syn-drop", Probe.class, () -> "backup");
            backup.export("response-drop", Probe.class, () -> "backup");
            int backupPort = backup.bind();
            Host crashed = crashProvider(config);
            Host silentHost = new Host("127.0.0.1", silent.getLocalPort());
            registerFault(config, "syn-drop", blackhole);
            registerFault(config, "response-drop", silentHost);
            runFault(config, "crash", crashed, backupPort, false);
            runFault(config, "syn-drop", blackhole, backupPort, false);
            runFault(config, "response-drop", silentHost, backupPort, true);
            if (silentRequests.get() != (SAMPLES + LANES) * 2) {
                throw new IllegalStateException("Unexpected number of transmissions to the silent endpoint: " + silentRequests.get());
            }
            System.out.println("RESPONSE_DROP transmissions=" + silentRequests.get() + " automaticReplays=0");
        } finally {
            sinks.shutdownNow();
            IntegratedFactory.closeRegistry();
        }
    }

    /**
     * 启动独立提供者，确认能够调用后强制终止进程，保留其注册信息。
     */
    private static Host crashProvider(E4jRpcConfig config) throws Exception {
        int port;
        try (ServerSocket reservation = new ServerSocket(0)) {
            port = reservation.getLocalPort();
        }
        Host primary = new Host("127.0.0.1", port);
        Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), RpcDiscoveryBenchmark.class.getName(),
                "provider", Integer.toString(port)).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
        try (RpcClient ready = new RpcClient(config(RegisterType.NONE))) {
            // 独立 JVM 从共享测试类路径启动，预留较长的进程就绪时间。
            await(() -> {
                if (!process.isAlive()) {
                    throw new IllegalStateException("Provider exited before readiness: " + process.exitValue());
                }
                try {
                    return "primary".equals(ready.sendRequestSync(request("crash"), primary).getResult());
                } catch (RuntimeException ignored) {
                    return false;
                }
            }, 60_000);
            registerFault(config, "crash", primary);
        } finally {
            process.destroyForcibly();
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Provider process did not stop");
            }
            System.out.println("PROVIDER_EXIT code=" + process.exitValue() + " endpoint=" + primary);
        }
        return primary;
    }

    /**
     * 提供独立的待终止子进程，关闭不依赖注册中心优雅注销。
     */
    private static void provider(int port) throws Exception {
        E4jRpcConfig config = config(RegisterType.NONE);
        config.getServer().setPort(port);
        try (RpcServer server = new RpcServer(config)) {
            server.export("crash", Probe.class, () -> "primary");
            int bound = server.bind();
            System.out.println("PROVIDER_READY port=" + bound);
            server.start();
        }
    }

    /**
     * 接收正常 TCP 请求并丢弃响应，模拟已发送后的不确定结果。
     */
    private static void acceptWithoutReply(ServerSocket server, ExecutorService sinks,
                                           AtomicInteger requests) throws Exception {
        while (!server.isClosed()) {
            try {
                Socket connection = server.accept();
                sinks.submit(() -> {
                    try (connection) {
                        DataInputStream input = new DataInputStream(connection.getInputStream());
                        byte[] header;
                        while ((header = input.readNBytes(Codec.HEADER_LENGTH)).length == Codec.HEADER_LENGTH) {
                            int payloadLength = ByteBuffer.wrap(header).getInt(14);
                            input.skipNBytes(payloadLength);
                            if (header[13] == FrameType.CALL_REQUEST.getFrameType()) {
                                requests.incrementAndGet();
                            }
                        }
                    } catch (IOException ignored) {
                        // 样本结束时客户端会关闭其通道。
                    }
                });
            } catch (SocketException e) {
                if (!server.isClosed()) {
                    throw e;
                }
            }
        }
    }

    /**
     * 使用每次新建的消费者隔离本地摘除状态，先预热备用连接再开始计时。
     */
    private static void runFault(E4jRpcConfig config, String service, Host fault, int backupPort,
                                 boolean written) throws Exception {
        List<Node> candidates = available(service, config);
        if (candidates.size() != 2 || !candidates.get(0).getHost().equals(fault)) {
            throw new IllegalStateException("Fault is not the first candidate: " + service + " " + candidates);
        }
        Host backup = candidates.stream().map(Node::getHost).filter(host -> host.getPort() == backupPort).findFirst().orElseThrow();
        List<Callable<List<Long>>> work = new ArrayList<>();
        for (int lane = 0; lane < LANES; lane++) {
            work.add(() -> {
                List<Long> samples = new ArrayList<>();
                for (int i = -1; i < SAMPLES / LANES; i++) {
                    try (RpcClient client = new RpcClient(config)) {
                        requireReply(client, service, backup);
                        long start = System.nanoTime();
                        if (written) {
                            for (int failure = 0; failure < 2; failure++) {
                                try {
                                    client.sendRequestSync(request(service));
                                    throw new IllegalStateException("A written blackhole call must not replay to backup");
                                } catch (RpcTimeoutException expected) {
                                    // 保留已经发出请求的不确定结果，后续调用才可切换。
                                }
                            }
                        }
                        requireReply(client, service, null);
                        if (i >= 0) {
                            samples.add(System.nanoTime() - start);
                        }
                    }
                }
                return samples;
            });
        }
        summarize(service.toUpperCase(Locale.ROOT), parallel(work));
    }

    /**
     * 验证发现或直连实际返回的是备用节点结果。
     */
    private static void requireReply(RpcClient client, String service, Host target) throws Exception {
        var response = client.sendRequestSync(request(service), target);
        if (!"backup".equals(response.getResult())) {
            throw new IllegalStateException("Expected backup response: " + response);
        }
    }

    /**
     * 构造本轮独立的请求消息。
     */
    private static RpcRequest request(String service) {
        return RpcRequest.of(PING, null, service);
    }

    /**
     * 缓存用于构造测试请求的契约方法。
     */
    private static Method pingMethod() {
        try {
            return Probe.class.getMethod("ping");
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /**
     * 注册故障端点但保留其可选状态。
     */
    private static void registerFault(E4jRpcConfig config, String service, Host host) {
        IntegratedFactory.getRegistry(config).put(RegisterInfoType.NODE.wrap(service, host), heartbeat(), true);
    }

    /**
     * 实际执行消费者的版本、可用性、协议和序列化匹配。
     */
    private static List<Node> available(String service, E4jRpcConfig config) {
        return DefaultServerNode.INSTANCE.availableNodes(service, config, "easy4j", "1.0.0", SerializableType.JACKSON);
    }

    /**
     * 构造与正常提供者一致的节点能力及尚未过期的心跳。
     */
    private static String heartbeat() {
        NodeHeartbeatInfo heartbeat = new NodeHeartbeatInfo().setReportTime(System.currentTimeMillis())
                .setStartupTime(System.currentTimeMillis()).setProtocols(List.of("easy4j"))
                .setVersions(Set.of("1.0.0")).setSerializations(List.of(SerializableType.JACKSON));
        return new String(SerializableFactory.getJackson().serializable(heartbeat), StandardCharsets.UTF_8);
    }

    /**
     * 配置本地 H2、固定建连预算与便于稳定复现的选址策略。
     */
    private static E4jRpcConfig config(RegisterType type) {
        E4jRpcConfig config = new E4jRpcConfig();
        config.setRegisterType(type);
        config.setSerializableType(SerializableType.JACKSON);
        config.setLbType(LbType.LEAST_CONNECTIONS);
        config.setRetryType(RetryType.BLOCK);
        config.setInvokeRetryMaxCount(1);
        config.setRegistryJdbcUrl("jdbc:h2:mem:ej_rpc_perf;DB_CLOSE_DELAY=-1@sa:");
        config.setRegistryJdbcCheckPeriod(1000);
        config.getClient().setConnectTimeOutMillis(500L);
        config.getClient().setInvokeTimeOutMillis(1250L);
        config.getServer().setPort(0);
        config.getServer().setHeartDeathFixRateMilli(TimeUnit.MINUTES.toMillis(10));
        return config;
    }

    /**
     * 等待快照或进程就绪，超过观测上限按失败处理。
     */
    private static void await(BooleanSupplier condition) throws InterruptedException {
        await(condition, OBSERVE_TIMEOUT_MS);
    }

    /**
     * 等待指定条件，进程启动和快照采样使用各自的超时。
     */
    private static void await(BooleanSupplier condition, long timeoutMillis) throws InterruptedException {
        long started = System.nanoTime();
        while (!condition.getAsBoolean()) {
            if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) >= timeoutMillis) {
                throw new IllegalStateException("Observation did not complete within " + timeoutMillis + " ms");
            }
            Thread.sleep(5);
        }
    }

    /**
     * 并行执行所有评测任务，保留每次请求的原始耗时。
     */
    private static List<Long> parallel(List<Callable<List<Long>>> tasks) throws Exception {
        ExecutorService executor = Easy4jThreads.newFixedThreadPool(LANES, "rpc-benchmark-lane-");
        try {
            List<Long> timings = new ArrayList<>();
            for (var result : executor.invokeAll(tasks)) {
                timings.addAll(result.get());
            }
            return timings;
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * 使用最近秩法输出各场景的毫秒分位数。
     */
    private static void summarize(String name, List<Long> values) {
        long[] sorted = values.stream().mapToLong(Long::longValue).toArray();
        Arrays.sort(sorted);
        System.out.println(String.format(Locale.ROOT,
                "%s n=%d p50=%.2fms p95=%.2fms p99=%.2fms max=%.2fms",
                name, sorted.length, percentile(sorted, 0.50), percentile(sorted, 0.95),
                percentile(sorted, 0.99), percentile(sorted, 1.0)));
    }

    /**
     * 取最近秩位置的样本，并转换为毫秒。
     */
    private static double percentile(long[] sorted, double quantile) {
        return sorted[(int) Math.ceil(sorted.length * quantile) - 1] / 1_000_000.0;
    }

    /**
     * 生命周期和故障转移基准使用的最小业务接口。
     */
    public interface Probe {
        /**
         * 返回可区分提供者的字符串。
         */
        String ping();
    }
}
