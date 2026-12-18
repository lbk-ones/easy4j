package {{package}}.config;

import io.github.lbkones.common.i18n.I18nBean;
import io.github.lbkones.common.i18n.I18nUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * WebFlux 网关没有 Servlet 国际化配置，为 EasyResult 和业务异常提供消息解析。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
public class ReactiveI18nConfig {

    /**
     * 先查找框架系统码，再查找应用业务码，缺少目标语言时回退到简体中文。
     *
     * @return 使用 UTF-8 资源的共享消息查询入口
     */
    @Bean
    public I18nBean i18nBean() {
        var source = new ReloadableResourceBundleMessageSource();
        source.setBasenames("classpath:/i18n/sys", "classpath:/i18n/messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        source.setDefaultLocale(Locale.SIMPLIFIED_CHINESE);
        return new I18nBean(source);
    }

    /**
     * 注册由容器注入消息查询入口的国际化工具。
     *
     * @return 供统一响应和异常处理使用的工具实例
     */
    @Bean
    public I18nUtils i18nUtils() {
        return new I18nUtils();
    }
}
