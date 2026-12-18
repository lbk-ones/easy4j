package io.github.lbkones.storage.minio;

import io.github.lbkones.base.properties.Config;
import io.github.lbkones.storage.minio.EasyMinio;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 使用 Boot 的应用上下文验证独立存储模块的配置边界。
 * 只创建本地 SDK 客户端，容器退出时释放，不访问测试端点。
 */
class MinioAutoConfigurationTest {
    private final AutoConfigurations configurations = AutoConfigurations.of(Config.class, MinioAutoConfiguration.class);
    private final WebApplicationContextRunner web = new WebApplicationContextRunner()
            .withConfiguration(configurations);

    /**
     * 同一容器复用客户端，关闭容器后不得通过旧引用重新创建。此处同时检验 JVM 传输实现可加载。
     */
    @Test
    void createsAndClosesTheClientWithTheContext() {
        var reference = new AtomicReference<EasyMinio>();
        web.withPropertyValues("easy4j.minio-url=https://store:9000@sample:secret-key")
                .run(context -> {
                    assertThat(context).hasSingleBean(EasyMinio.class);
                    var storage = context.getBean(EasyMinio.class);
                    reference.set(storage);
                    assertThat(storage.getBaseUrl()).isEqualTo("https://store:9000");
                    assertThat(storage.getMinioClient()).isSameAs(storage.getMinioClient());
                });
        assertThatThrownBy(reference.get()::getMinioClient).isInstanceOf(IllegalStateException.class);
    }

    /**
     * 使用独立凭据项时补全端点协议。未配置存储或非 Servlet 应用不应创建客户端。
     */
    @Test
    void bindsSeparateCredentialsOnlyInServletApplications() {
        String[] settings = {"easy4j.minio-url=store:9000", "easy4j.minio-access-key=sample",
                "easy4j.minio-secret-key=secret-key"};
        web.withPropertyValues(settings).run(context -> {
            var storage = context.getBean(EasyMinio.class);
            assertThat(storage.getBaseUrl()).isEqualTo("http://store:9000");
            assertThat(storage.getMinioClient()).isNotNull();
        });
        web.run(context -> assertThat(context).doesNotHaveBean(EasyMinio.class));
        web.withPropertyValues("easy4j.minio-url=store:9000")
                .run(context -> assertThat(context.getBeansOfType(EasyMinio.class)).isEmpty());
        new ApplicationContextRunner().withConfiguration(configurations).withPropertyValues(settings)
                .run(context -> assertThat(context).doesNotHaveBean(EasyMinio.class));
    }
}
