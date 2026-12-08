package io.github.lbkones.config.api;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.base.starter.env.EnvironmentResource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;

import java.util.Map;
import java.util.Set;

public class ConfigCenterFactory {
    private static final String RESOURCE_NAME = "easy4j-config-subscriptions";

    public static ConfigCenter get() {
        return get(Easy4j.currentEnvironment());
    }

    public static ConfigCenter get(Environment environment) {
        return center(environment);
    }

    public static void replace(Environment environment, Set<String> removed, Map<String, String> values) {
        center(environment).replace(removed, values);
    }

    private static DefaultConfigCenter center(Environment environment) {
        if (environment instanceof ConfigurableEnvironment configurable) {
            var sources = configurable.getPropertySources();
            synchronized (sources) {
                PropertySource<?> source = sources.get(RESOURCE_NAME);
                if (source != null && source.getSource() instanceof DefaultConfigCenter center) {
                    return center;
                }
                DefaultConfigCenter center = new DefaultConfigCenter(environment);
                EnvironmentResource.install(configurable, new EnvironmentResource<>(RESOURCE_NAME, center,
                        current -> center.close()));
                return center;
            }
        }
        return Standalone.INSTANCE;
    }

    private static final class Standalone {
        private static final DefaultConfigCenter INSTANCE = new DefaultConfigCenter();
    }
}
