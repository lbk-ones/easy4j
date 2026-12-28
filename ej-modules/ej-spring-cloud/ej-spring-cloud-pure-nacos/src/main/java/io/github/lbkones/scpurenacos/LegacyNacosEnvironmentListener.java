package io.github.lbkones.scpurenacos;

import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.util.ClassUtils;

/**
 * 在 Spring Boot 2、3 的本地配置加载后、日志初始化前接入独立 Nacos。
 * 监听器不持有应用环境或客户端，后续推送沿用共享加载器的订阅。
 */
@Order(Ordered.HIGHEST_PRECEDENCE + 12)
public final class LegacyNacosEnvironmentListener implements ApplicationListener<ApplicationEnvironmentPreparedEvent> {

    private static final boolean HAS_BOOT_4_PROCESSOR = ClassUtils.isPresent(
            "org.springframework.boot.EnvironmentPostProcessor", LegacyNacosEnvironmentListener.class.getClassLoader());

    /**
     * 仅在宿主缺少新版环境处理器接口时，通过环境准备事件加载远程配置。
     *
     * @param event 当前应用在创建上下文之前发布的环境准备事件
     * @throws RuntimeException 首次加载 Nacos 配置失败
     */
    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        /*
         * Boot 4 继续由原处理器在 Config Data 之后执行。包括同时保留新旧接口的版本，
         * 都不能在事件阶段再次拉取配置或重复订阅。
         */
        if (!HAS_BOOT_4_PROCESSOR) {
            new NacosConfigLoader().postProcessEnvironment(event.getEnvironment(), event.getSpringApplication());
        }
    }
}
