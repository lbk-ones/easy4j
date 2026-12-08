package easy4j.infra.base.starter.env;

import org.springframework.boot.DefaultPropertiesPropertySource;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Retains environment resources until their last context closes. */
public final class EnvironmentResource<T> extends PropertySource<T> {
    private static final String OWNERS = EnvironmentResource.class.getName() + ".owners";
    private final List<ConfigurableApplicationContext> contexts = new ArrayList<>();
    private final Consumer<ConfigurableEnvironment> release;
    private boolean closed;

    public EnvironmentResource(String name, T source, Consumer<ConfigurableEnvironment> release) {
        super(name, source);
        this.release = release;
    }

    @Override
    public Object getProperty(String name) {
        return null;
    }

    public synchronized List<ConfigurableApplicationContext> contexts() {
        return List.copyOf(contexts);
    }

    private synchronized void add(ConfigurableApplicationContext context) {
        if (closed) {
            throw new IllegalStateException("Environment resource already closed: " + getName());
        }
        if (!contexts.contains(context)) {
            contexts.add(context);
        }
    }

    private void remove(ConfigurableApplicationContext context, ConfigurableEnvironment environment) {
        synchronized (this) {
            if (context != null) {
                contexts.remove(context);
            }
            if (closed || !contexts.isEmpty()) {
                return;
            }
            closed = true;
        }
        try {
            release.accept(environment);
        } finally {
            var sources = environment.getPropertySources();
            synchronized (sources) {
                if (sources.get(getName()) == this) {
                    sources.remove(getName());
                }
            }
        }
    }

    public static void attach(ConfigurableApplicationContext context) {
        ConfigurableEnvironment environment = context.getEnvironment();
        var sources = environment.getPropertySources();
        synchronized (sources) {
            Owners owners = owners(environment);
            if (owners == null) {
                owners = new Owners();
                PropertySource<?> defaults = sources.get(DefaultPropertiesPropertySource.NAME);
                Map<String, Object> values = new LinkedHashMap<>();
                if (defaults != null && defaults.getSource() instanceof Map<?, ?> map) {
                    map.forEach((key, value) -> values.put(key.toString(), value));
                }
                values.put(OWNERS, owners);
                DefaultPropertiesPropertySource source = new DefaultPropertiesPropertySource(values);
                if (defaults == null) {
                    sources.addLast(source);
                } else {
                    sources.replace(defaults.getName(), source);
                }
            }

            Owners attachedOwners = owners;
            attachedOwners.add(context);
            context.addApplicationListener(event -> {
                if (event instanceof ContextClosedEvent closed && closed.getApplicationContext() == context) {
                    close(context, environment);
                }
            });
            for (PropertySource<?> source : sources) {
                if (source instanceof EnvironmentResource<?> resource) {
                    resource.add(context);
                }
            }
        }
    }

    public static void install(ConfigurableEnvironment environment, EnvironmentResource<?> resource) {
        var sources = environment.getPropertySources();
        synchronized (sources) {
            Owners owners = owners(environment);
            if (owners != null) {
                owners.snapshot().forEach(resource::add);
            }
            sources.addLast(resource);
        }
    }

    /** Spring Cloud retains default properties when constructing its refresh environment. */
    public static List<ConfigurableApplicationContext> refreshOwners(ConfigurableEnvironment candidate) {
        Owners owners = owners(candidate);
        if (owners != null) {
            List<ConfigurableApplicationContext> contexts = owners.snapshot();
            if (contexts.stream().noneMatch(context -> context.getEnvironment() == candidate)) {
                return contexts;
            }
        }
        return List.of();
    }

    public static void close(ConfigurableApplicationContext context, ConfigurableEnvironment environment) {
        if (environment == null) {
            return;
        }
        Owners owners = owners(environment);
        if (context != null && owners != null) {
            owners.remove(context);
        }
        for (PropertySource<?> source : environment.getPropertySources()) {
            if (source instanceof EnvironmentResource<?> resource) {
                resource.remove(context, environment);
            }
        }
    }

    private static Owners owners(ConfigurableEnvironment environment) {
        PropertySource<?> defaults = environment.getPropertySources().get(DefaultPropertiesPropertySource.NAME);
        return defaults != null && defaults.getProperty(OWNERS) instanceof Owners owners ? owners : null;
    }

    private static final class Owners {
        private final List<ConfigurableApplicationContext> contexts = new ArrayList<>();

        synchronized void add(ConfigurableApplicationContext context) {
            contexts.add(context);
        }

        synchronized void remove(ConfigurableApplicationContext context) {
            contexts.remove(context);
        }

        synchronized List<ConfigurableApplicationContext> snapshot() {
            return List.copyOf(contexts);
        }
    }
}
