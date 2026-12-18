package io.github.lbkones.common.i18n;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 Servlet 应用精简文档依赖后的消息源和语言拦截器。
 * 每次运行独立创建并关闭容器，避免混用两种类路径。
 */
class ServletI18nTest {

    /**
     * 仅保留 Servlet 和 Spring Web 时仍可查询系统提示，容器不应加载 MVC 拦截器。
     *
     * @throws IOException 测试类加载器关闭失败时抛出
     */
    @Test
    void resolvesMessagesWithoutMvc() throws IOException {
        /*
         * 公共模块编译时有 MVC，独立的 Servlet 应用可能未携带此依赖。
         * 隐藏整个包以覆盖自动配置的类路径条件。
         */
        try (var loader = new FilteredClassLoader("org.springframework.web.servlet")) {
            new WebApplicationContextRunner()
                    .withClassLoader(loader)
                    .withConfiguration(AutoConfigurations.of(Config.class, ServletMessages.class))
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context).doesNotHaveBean("localeInterceptor");
                        assertThat(context).hasSingleBean(I18nBean.class);
                        assertThat(context.getBean(I18nBean.class)
                                .getMessage("A00001", Locale.SIMPLIFIED_CHINESE, null)).isEqualTo("操作成功");
                    });
        }
    }

    /**
     * 原有 MVC 应用继续共享同一消息源，并且仅注册一个语言拦截器。
     */
    @Test
    void registersLocaleInterceptorWithMvc() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(Config.class, ServletMessages.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(I18nBean.class);
                    assertThat(context).hasSingleBean(WebMvcConfigurer.class);
                    assertThat(context.getBean(Config.class).messageSource()).isSameAs(context.getBean("messageSource"));
                });
    }
}
