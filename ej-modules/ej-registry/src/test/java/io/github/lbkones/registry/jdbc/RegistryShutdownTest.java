package io.github.lbkones.registry.jdbc;

import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryFactory;
import io.github.lbkones.registry.RegistryNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用独立 JVM 和文件注册库验证兜底清理。
 * 子进程省略主动关闭，父进程在其退出后重新读取物理记录，排除仅从内存过滤节点的情况。
 */
class RegistryShutdownTest {

    /**
     * 复现应用未注册容器销毁回调的场景。退出后应移除临时注册，保留管理端的停用决定。
     *
     * @param directory 本次测试独享的临时目录，包括 H2 数据文件和子进程输出
     * @throws Exception 启动子进程、读取日志或等待 JVM 退出失败
     */
    @Test
    void unregistersOnlyEphemeralNodesAtJvmShutdown(@TempDir Path directory) throws Exception {
        String url = "jdbc:h2:file:" + directory.resolve("registry").toAbsolutePath().toString().replace('\\', '/')
                + ";DB_CLOSE_ON_EXIT=FALSE@sa:";
        Path output = directory.resolve("provider.log");
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        /*
         * 动态建表会记录中文表注释。子进程显式写入 UTF-8，确保 Windows 的默认编码不影响父进程读取。
         */
        Process process = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Dfile.encoding=UTF-8", "-cp", classpath, Provider.class.getName(), url
        ).redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "注册进程未能及时退出");
            assertEquals(0, process.exitValue(), Files.readString(output));
            var jdbc = new JdbcTemplate(OrmFactory.getTempDataSource(url, null, null));
            assertEquals(0, jdbc.queryForObject(
                    "select count(*) from sys_e4j_jdbc_reg_data where data_type = '0'", Integer.class
            ));
            assertEquals(1, jdbc.queryForObject(
                    "select count(*) from sys_e4j_jdbc_reg_data where data_type = '1'", Integer.class
            ));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    /**
     * 子进程模拟提供方，先确认数据库已登记节点再正常退出。
     */
    public static class Provider {

        /**
         * 写入心跳和持久策略，不主动关闭，让实际 JVM 钩子负责清理。
         *
         * @param args 第一个参数为父进程传入的 H2 文件库地址
         */
        public static void main(String[] args) {
            var source = OrmFactory.getTempDataSource(args[0], null, null);
            Registry registry = RegistryFactory.createNodeRegistry(new RegistryConfig(), source, "shutdown", 15_000);
            registry.start();
            registry.heartbeat(new RegistryNode("worker", "127.0.0.1", 9010, Set.of("report"), Map.of()));
            registry.setEnabled("worker", false);
            assertEquals(1, registry.nodes().size());
        }
    }
}
