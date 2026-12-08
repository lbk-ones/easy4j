package io.github.lbkones.config.api;

import easy4j.infra.base.starter.env.Easy4j;
import org.springframework.core.env.Environment;

public class DefaultConfigCenter extends AbstractConfigCenter {
    private final Environment environment;

    /**
     * 创建独立使用的配置订阅中心，通过当前环境解析缺失的缓存键。
     */
    public DefaultConfigCenter() {
        this(null);
    }

    /**
     * 创建绑定到指定环境的配置订阅中心。
     *
     * @param environment 本次操作所属的 Spring 环境
     */
    DefaultConfigCenter(Environment environment) {
        this.environment = environment;
    }

    /**
     * 在订阅缓存中找不到键时，从关联的 Easy4j 环境读取其值。
     *
     * @param key 配置键或待更新数据标识
     * @return 所属环境中的属性值
     */
    @Override
    public String defaultGet(String key) {
        return Easy4j.getEnvProperty(key, String.class, environment);
    }

    /**
     * 在订阅所属环境的线程作用域内调用回调，确保回调读取本应用配置。
     *
     * @param callback 要执行的配置订阅回调
     * @param key 配置键或待更新数据标识
     * @param value 配置值，删除键时为空
     * @param kind 配置通知类型，例如初始化或后续变更
     */
    @Override
    protected void invokeCallback(ConfigCallbackFunction callback, String key, String value, String kind) {
        if (environment == null) {
            super.invokeCallback(callback, key, value, kind);
            return;
        }
        try (var scope = Easy4j.useEnvironment(environment)) {
            super.invokeCallback(callback, key, value, kind);
        }
    }
}
