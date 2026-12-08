package io.github.lbkones.config.api;

import easy4j.infra.base.starter.env.Easy4j;
import org.springframework.core.env.Environment;

public class DefaultConfigCenter extends AbstractConfigCenter {
    private final Environment environment;

    public DefaultConfigCenter() {
        this(null);
    }

    DefaultConfigCenter(Environment environment) {
        this.environment = environment;
    }

    @Override
    public String defaultGet(String key) {
        return Easy4j.getEnvProperty(key, String.class, environment);
    }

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
