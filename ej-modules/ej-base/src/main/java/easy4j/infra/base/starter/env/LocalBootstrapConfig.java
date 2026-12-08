package easy4j.infra.base.starter.env;

import org.springframework.boot.DefaultBootstrapContext;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.config.ConfigData;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.config.ConfigDataLoader;
import org.springframework.boot.context.config.ConfigDataLoaderContext;
import org.springframework.boot.context.config.ConfigDataLocation;
import org.springframework.boot.context.config.ConfigDataLocationResolver;
import org.springframework.boot.context.config.ConfigDataLocationResolverContext;
import org.springframework.boot.context.config.ConfigDataResource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;

import java.net.URI;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Runs the local Config Data phase in isolation before Easy4j configures remote imports.
 */
public class LocalBootstrapConfig implements ConfigDataLocationResolver<LocalBootstrapConfig.RemoteLocation>, Ordered {
    private static final Pattern SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]+:");

    static ConfigurableEnvironment load(ConfigurableEnvironment original, SpringApplication application) {
        ConfigurableEnvironment copy = copyOf(original, source -> true);
        DefaultBootstrapContext bootstrap = new DefaultBootstrapContext();
        bootstrap.register(LocalBootstrapConfig.class, context -> new LocalBootstrapConfig());
        ConfigDataEnvironmentPostProcessor.applyTo(copy, new DefaultResourceLoader(application.getClassLoader()),
                bootstrap, application.getAdditionalProfiles());
        return copy;
    }

    static void useArchiveDirectory(ConfigurableEnvironment environment, SpringApplication application) {
        Binder binder = Binder.get(environment);
        if (binder.bind("spring.config.location", String[].class).isBound()) {
            return;
        }
        Path directory = archiveDirectory(application);
        if (directory == null || directory.equals(Path.of("").toAbsolutePath().normalize())) {
            return;
        }
        String key = "spring.config.additional-location";
        List<String> locations = new ArrayList<>();
        locations.add("optional:" + directory.toUri() + ";optional:" + directory.resolve("config").toUri()
                .toString().replaceAll("/+$", "") + "/");
        locations.addAll(binder.bind(key, Bindable.listOf(String.class)).orElse(List.of()));
        environment.getPropertySources().addFirst(new MapPropertySource(
                "easy4j-archive-config-locations", Map.of(key, locations)));
    }

    private static Path archiveDirectory(SpringApplication application) {
        Class<?> main = Easy4j.mainApplicationClass(application);
        if (main == null) {
            return null;
        }
        CodeSource source = main.getProtectionDomain().getCodeSource();
        if (source == null || source.getLocation() == null) {
            return null;
        }
        String location = source.getLocation().toExternalForm();
        if (location.startsWith("jar:nested:")) {
            int separator = location.indexOf("/!");
            if (separator < 0) {
                return null;
            }
            location = "file:" + location.substring("jar:nested:".length(), separator);
        }
        if (location.startsWith("file:") && location.endsWith(".jar")) {
            return Path.of(URI.create(location)).toAbsolutePath().normalize().getParent();
        }
        return null;
    }

    static ConfigurableEnvironment copyOf(ConfigurableEnvironment original, Predicate<PropertySource<?>> include) {
        ConfigurableEnvironment copy = new StandardEnvironment();
        MutablePropertySources sources = copy.getPropertySources();
        List<String> defaultNames = sources.stream().map(PropertySource::getName).toList();
        defaultNames.forEach(sources::remove);
        for (PropertySource<?> source : original.getPropertySources()) {
            if (!ConfigurationPropertySources.isAttachedConfigurationPropertySource(source) && include.test(source)) {
                sources.addLast(source);
            }
        }
        copy.setConversionService(original.getConversionService());
        copy.setActiveProfiles(original.getActiveProfiles());
        copy.setDefaultProfiles(original.getDefaultProfiles());

        return copy;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public boolean isResolvable(ConfigDataLocationResolverContext context, ConfigDataLocation location) {
        if (!context.getBootstrapContext().isRegistered(LocalBootstrapConfig.class)) {
            return false;
        }
        String value = location.getValue();
        return SCHEME.matcher(value).find()
                && !location.hasPrefix("file:")
                && !location.hasPrefix("classpath:")
                && !location.hasPrefix("classpath*:")
                && !location.hasPrefix("configtree:");
    }

    @Override
    public List<RemoteLocation> resolve(ConfigDataLocationResolverContext context, ConfigDataLocation location) {
        return List.of(new RemoteLocation(location));
    }

    public static final class RemoteLocation extends ConfigDataResource {
        private final ConfigDataLocation location;

        private RemoteLocation(ConfigDataLocation location) {
            super(location.isOptional());
            this.location = location;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof RemoteLocation remote && location.equals(remote.location);
        }

        @Override
        public int hashCode() {
            return location.hashCode();
        }
    }

    public static final class Loader implements ConfigDataLoader<RemoteLocation> {
        @Override
        public ConfigData load(ConfigDataLoaderContext context, RemoteLocation resource) {
            return ConfigData.EMPTY;
        }
    }
}
