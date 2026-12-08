package easy4j.infra.base.starter.env;

import io.github.lbkones.pure.Easy4jThreads;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class EnvironmentChainTest {
    @Rule
    public TemporaryFolder files = new TemporaryFolder();

    @Test
    public void matchesConfigDataForLocalYamlProfilesImportsAndPlaceholders() throws Exception {
        File config = files.newFolder();
        Files.writeString(config.toPath().resolve("application.yaml"), """
                spring:
                  config:
                    import: imported.properties
                app:
                  port: 18081
                easy4j:
                  server-port: "${app.port}"
                  marker: base
                ---
                spring:
                  config:
                    activate:
                      on-profile: inactive
                easy4j:
                  marker: inactive
                """);
        Files.writeString(config.toPath().resolve("imported.properties"), "app.imported=from-import");
        Files.writeString(config.toPath().resolve("application-west.properties"), "easy4j.marker=west");
        Files.writeString(config.toPath().resolve("application-east.properties"), "easy4j.marker=east");
        try (var context = start(config, "--spring.profiles.active=west,east", "--review.arg=a=b=c")) {
            var env = context.getEnvironment();
            assertEquals("east", env.getProperty("easy4j.marker"));
            assertEquals("18081", env.getProperty("server.port"));
            assertEquals("from-import", env.getProperty("app.imported"));
            assertEquals("a=b=c", env.getProperty("review.arg"));
        }
    }

    @Test
    public void successfulContextDoesNotHideAnotherStartupsErrors() throws Exception {
        File config = files.newFolder();
        try (var first = start(config, "--review.value=one")) {
            assertEquals("one", Easy4j.getProperty("review.value"));
            var processor = new AbstractEasy4jEnvironment() {
                @Override public String getName() { return "throwing-processor"; }
                @Override public Properties getProperties() { return null; }
                @Override
                public void handlerEnvironMent(ConfigurableEnvironment env, SpringApplication application) {
                    throw new IllegalStateException("incomplete environment");
                }
            };
            assertThrows(IllegalStateException.class,
                    () -> processor.postProcessEnvironment(new StandardEnvironment(), new SpringApplication(App.class)));
            try (var second = start(config, "--review.value=two", "--easy4j.disabled.env.inject=true")) {
                assertThrows(IllegalStateException.class, () -> Easy4j.getProperty("review.value"));
                try (var scope = Easy4j.useApplicationContext(second)) {
                    assertEquals("two", Easy4j.getProperty("review.value"));
                }
                try (var scope = Easy4j.useEnvironment(first.getEnvironment())) {
                    assertEquals("one", Easy4j.getProperty("review.value"));
                }
                assertNull(second.getEnvironment().getPropertySources().get(AbstractEasy4jEnvironment.FIRST_ENV_NAME));
            }
            assertEquals("one", Easy4j.getProperty("review.value"));
        }
    }

    @Test
    public void fileCanDisableInjectionBeforeInvalidAliasesAreConverted() throws Exception {
        File config = files.newFolder();
        Files.writeString(config.toPath().resolve("application.properties"),
                "easy4j.disabled.env.inject=true\neasy4j.server-port=ignored");
        try (var context = start(config)) {
            var environment = context.getEnvironment();
            assertNull(environment.getProperty("server.port"));
            assertNull(environment.getPropertySources().get(AbstractEasy4jEnvironment.FIRST_ENV_NAME));
        }
    }

    @Test
    public void fileVirtualThreadFlagDoesNotBecomeAProcessProperty() throws Exception {
        String original = System.getProperty(Easy4jThreads.ENABLE_PROPERTY);
        File enabled = files.newFolder();
        File disabled = files.newFolder();
        Files.writeString(enabled.toPath().resolve("application.properties"), "easy4j.virtual-threads.enable=true");
        Files.writeString(disabled.toPath().resolve("application.properties"), "easy4j.virtual-threads.enable=false");
        try (var first = start(enabled); var second = start(disabled)) {
            assertEquals("true", first.getEnvironment().getProperty("spring.threads.virtual.enabled"));
            assertNull(second.getEnvironment().getProperty("spring.threads.virtual.enabled"));
            assertEquals(original, System.getProperty(Easy4jThreads.ENABLE_PROPERTY));
        }
    }

    @Test
    public void bootsFromAThreadWithoutAMainStackFrame() throws Exception {
        File config = files.newFolder();
        CompletableFuture<String> result = new CompletableFuture<>();
        Thread thread = new Thread(() -> {
            try (var context = start(config, "--review.value=worker")) {
                result.complete(context.getEnvironment().getProperty("review.value"));
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        thread.start();
        assertEquals("worker", result.get(10, TimeUnit.SECONDS));
        thread.join(1000);
    }

    @Test
    public void debugReportsSourceNamesWithoutReadingTheirValues() {
        var environment = new StandardEnvironment();
        environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                        Map.of("EASY4J_BOOT_DEBUG", "true", "REVIEW_PASSWORD", "example-only")));
        assertEquals("true", environment.getProperty("easy4j.boot.debug"));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream previous = System.out;
        try (PrintStream capture = new PrintStream(output, false, StandardCharsets.UTF_8)) {
            System.setOut(capture);
            new Easy4jEnvironmentDebug().handlerEnvironMent(environment, new SpringApplication(App.class));
        } finally {
            System.setOut(previous);
        }
        String log = output.toString(StandardCharsets.UTF_8);
        assertTrue(log.contains(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME));
        assertFalse(log.contains("example-only"));
    }

    private ConfigurableApplicationContext start(File config, String... args) {
        var app = new SpringApplication(App.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setDefaultProperties(Map.of("spring.config.location", config.toURI().toString(),
                "spring.main.banner-mode", "off"));
        app.setLogStartupInfo(false);
        return app.run(args);
    }

    @Configuration(proxyBeanMethods = false)
    static class App {
    }
}
