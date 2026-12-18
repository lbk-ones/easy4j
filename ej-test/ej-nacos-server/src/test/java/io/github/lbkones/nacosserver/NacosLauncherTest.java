package io.github.lbkones.nacosserver;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

/**
 * 验证无数据源入口和命令行运行器的 Boot 4 装配。
 * 在应用刷新前替换下载与启动组件，测试不下载软件或创建外部进程。
 */
@SpringBootTest(classes = App.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        args = {"--server.address=127.0.0.1", "--server.port=0", "--logging.level.root=WARN",
                "--nacos.data.dir=target/launcher-test", "--nacos.download.url=file:target/no-download.zip"})
class NacosLauncherTest {

    @MockitoBean(enforceOverride = true)
    private NacosServerStarter launcher;

    /**
     * 确认命令行入口启动服务后仅委派一次，外部 Nacos 生命周期由实际运行器管理。
     *
     * @throws Exception 无法调用命令行运行器
     */
    @Test
    void invokesLauncherOnce() throws Exception {
        verify(launcher).run(any(String[].class));
    }
}
