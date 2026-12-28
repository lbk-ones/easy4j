package io.github.lbkones.scpurenacos;

import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.alibaba.nacos.api.exception.NacosException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.support.ResourcePropertySource;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * 从真实 SpringApplication 入口验证不同 Boot 版本的自动发现和配置优先级。
 * 只替换远端配置服务，关闭测试容器后恢复进程内的客户端和刷新状态。
 */
public class NacosStartupTest {

    private static final String PRIMARY = "APP_GROUP@orders.properties";
    private static final String SHARED = "COMMON_GROUP@common.yaml";
    private static final String PRIMARY_CONTENT = "demo.remote=primary\ndemo.local=remote";
    private static final String SHARED_CONTENT = "demo.shared: shared\ndemo.remote: fallback";

    private final StandardEnvironment environment = new StandardEnvironment();
    private final Map<String, Object> settings = new HashMap<>();
    private final List<String> requests = new ArrayList<>();
    private final List<Long> readTimeouts = new ArrayList<>();
    private final Map<String, Listener> listeners = new HashMap<>();
    private final Map<Field, Object> previousState = new HashMap<>();
    private final Set<String> previousSubscriptions = new HashSet<>();
    private Set<String> subscriptions;
    private Field serviceField;
    private Field ownerField;
    private CloudPropertiesRefresh previousRefresh;
    private int shutdowns;
    private ConfigReader reader;

    /**
     * 每个测试仅替换远端客户端，复用真实启动入口所读的配置文件。
     * 测试按调用顺序控制配置可见性，避免依赖后台线程或实际发布时延。
     *
     * @throws IOException 无法读取启动配置文件
     * @throws ReflectiveOperationException 无法隔离加载器的静态客户端或订阅状态
     */
    @Before
    @SuppressWarnings("unchecked")
    public void prepareClient() throws IOException, ReflectiveOperationException {
        previousRefresh = CloudPropertiesRefreshHolder.cloudPropertiesRefresh;
        settings.putAll(new ResourcePropertySource("classpath:pure-nacos-test.properties").getSource());
        environment.getPropertySources().addFirst(new MapPropertySource("test", settings));
        /*
         * 进程内的客户端和订阅按单应用复用。先保存原值，再模拟本次测试的首次启动。
         */
        serviceField = NacosConfigLoader.class.getDeclaredField("configService");
        ownerField = NacosConfigLoader.class.getDeclaredField("owner");
        for (Field field : Arrays.asList(serviceField, ownerField,
                NacosConfigLoader.class.getDeclaredField("legacyClient"))) {
            field.setAccessible(true);
            previousState.put(field, field.get(null));
            field.set(null, null);
        }
        Field subscriptionField = NacosConfigLoader.class.getDeclaredField("subscriptions");
        subscriptionField.setAccessible(true);
        subscriptions = (Set<String>) subscriptionField.get(null);
        previousSubscriptions.addAll(subscriptions);
        subscriptions.clear();
        CloudPropertiesRefreshHolder.cloudPropertiesRefresh = null;
        serviceField.set(null, Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{ConfigService.class}, (proxy, method, args) -> {
                    if ("shutDown".equals(method.getName())) {
                        shutdowns++;
                        return null;
                    }
                    /*
                     * 不允许额外探测服务器或切换租户。每个 Data ID 的订阅只能登记一次。
                     */
                    assertTrue(method.getName(), "getConfig".equals(method.getName())
                            || "addListener".equals(method.getName()));
                    String name = args[1] + "@" + args[0];
                    if ("addListener".equals(method.getName())) {
                        assertNull(name, listeners.put(name, (Listener) args[2]));
                        return null;
                    }
                    requests.add(name);
                    readTimeouts.add((Long) args[2]);
                    return reader.read(name, Collections.frequency(requests, name));
                }));
    }

    /**
     * 无论断言是否通过，均释放测试环境持有的连接并还原其他用例的静态状态。
     *
     * @throws NacosException 测试连接关闭失败
     * @throws IllegalAccessException 无法还原先前的客户端或环境
     */
    @After
    public void restoreClient() throws NacosException, IllegalAccessException {
        try {
            NacosConfigLoader.close(environment);
        } finally {
            if (subscriptions != null) {
                subscriptions.clear();
                subscriptions.addAll(previousSubscriptions);
            }
            for (Map.Entry<Field, Object> entry : previousState.entrySet()) {
                entry.getKey().set(null, entry.getValue());
            }
            CloudPropertiesRefreshHolder.cloudPropertiesRefresh = previousRefresh;
        }
    }

    /**
     * 在仓库使用 JDK 17 运行测试时也检查旧应用必须加载的类，防止再次继承父工程的字节码版本。
     * 独立宿主的类路径中也不应被传递引入 ej-pure。
     *
     * @throws IOException 无法读取入口类的字节码
     */
    @Test
    public void keepsJava8EntrypointsIndependent() throws IOException {
        ClassLoader loader = getClass().getClassLoader();
        assertNull(loader.getResource("META-INF/maven/io.github.lbk-ones/ej-pure/pom.properties"));
        for (Class<?> entry : Arrays.asList(EnableNacosConfigCenter.class, LegacyNacosEnvironmentListener.class)) {
            /*
             * class 文件的魔数和次版本之后是主版本号，Java 8 对应 52。
             */
            try (InputStream resource = entry.getResourceAsStream(entry.getSimpleName() + ".class")) {
                assertNotNull(entry.getName(), resource);
                DataInputStream header = new DataInputStream(resource);
                header.readInt();
                header.readUnsignedShort();
                assertEquals(entry.getName(), 52, header.readUnsignedShort());
            }
        }
    }

    /**
     * 从本地配置文件读取应用名及共享配置，验证两个启动入口只触发一次拉取。
     * 禁用订阅或未添加启用注解时均不应访问客户端。
     *
     * @throws IllegalAccessException 无法核对加载器的关闭状态
     */
    @Test
    public void loadsRemoteSourcesOnceAfterLocalConfiguration() throws IllegalAccessException {
        reader = (name, attempt) -> SHARED.equals(name) ? SHARED_CONTENT : PRIMARY_CONTENT;
        try (ConfigurableApplicationContext context = application(Enabled.class).run()) {
            assertEquals("primary", context.getEnvironment().getProperty("demo.remote"));
            assertEquals("shared", context.getEnvironment().getProperty("demo.shared"));
            assertEquals("local", context.getEnvironment().getProperty("demo.local"));
            assertEquals(Arrays.asList(PRIMARY, SHARED), requests);
        }
        assertEquals(1, shutdowns);
        assertNull(serviceField.get(null));
        assertNull(ownerField.get(null));
        requests.clear();
        try (ConfigurableApplicationContext context = application(Enabled.class)
                .run("--spring.cloud.nacos.config.enabled=false")) {
            assertNull(context.getEnvironment().getProperty("demo.remote"));
        }
        try (ConfigurableApplicationContext context = application(Disabled.class).run()) {
            assertNull(context.getEnvironment().getProperty("demo.remote"));
        }
        assertTrue(requests.isEmpty());
    }

    /**
     * 模拟从业务主类启动并仅在自定义名称的 bootstrap 文件中配置连接。
     * 父容器不应访问客户端，主容器只读取一次，并在收到推送后更新自己的环境。
     *
     * @throws IllegalAccessException 无法核对加载器持有的环境
     */
    @Test
    public void subscribesOnlyInMainContextWithCloudBootstrap() throws IllegalAccessException {
        reader = (name, attempt) -> SHARED.equals(name) ? SHARED_CONTENT : PRIMARY_CONTENT + "\ndemo.value=initial";
        SpringApplication app = application(Enabled.class);
        app.addPrimarySources(Collections.singleton(NacosRefreshTest.Beans.class));
        app.setDefaultProperties(Collections.singletonMap("spring.config.name", "no-application-config"));
        try (ConfigurableApplicationContext context = Enabled.main(app)) {
            assertNotNull(context.getParent());
            assertEquals(Arrays.asList(PRIMARY, SHARED), requests);
            assertSame(context.getEnvironment(), ownerField.get(null));
            assertNull(context.getParent().getEnvironment().getProperty("demo.remote"));
            assertEquals("primary", context.getEnvironment().getProperty("demo.remote"));
            assertEquals("shared", context.getEnvironment().getProperty("demo.shared"));
            assertEquals("local", context.getEnvironment().getProperty("demo.local"));
            assertEquals(Collections.singleton(PRIMARY), listeners.keySet());
            NacosRefreshTest.ValueBean bean = context.getBean(NacosRefreshTest.ValueBean.class);
            assertEquals("initial", bean.getValue());
            listeners.get(PRIMARY).receiveConfigInfo("demo.remote=pushed\ndemo.value=updated");
            assertEquals("pushed", context.getEnvironment().getProperty("demo.remote"));
            assertEquals("updated", bean.getValue());
        }
        assertEquals(1, shutdowns);
        assertNull(ownerField.get(null));
        assertTrue(subscriptions.isEmpty());
    }

    /**
     * 模拟旧版 Spring Cloud 通过临时父环境重建配置。刷新时需要重新查询，
     * 但已有监听必须继续更新主环境。主应用的配置文件名本身不标识父容器。
     *
     * @throws IllegalAccessException 无法核对加载器持有的环境
     */
    @Test
    public void reloadsBootstrapDuringRefreshWithoutMovingSubscriptions() throws IllegalAccessException {
        settings.put("spring.config.name", "bootstrap");
        settings.put("spring.cloud.refresh.enabled", "true");
        reader = (name, attempt) -> SHARED.equals(name) ? SHARED_CONTENT : PRIMARY_CONTENT;
        NacosConfigLoader loader = new NacosConfigLoader();
        SpringApplication app = application(Enabled.class);
        loader.postProcessEnvironment(environment, app);
        assertSame(environment, ownerField.get(null));

        StandardEnvironment refresh = new StandardEnvironment();
        refresh.getPropertySources().addFirst(new MapPropertySource("bootstrap", settings));
        refresh.getPropertySources().addFirst(new MapPropertySource("refreshArgs", Collections.emptyMap()));
        loader.postProcessEnvironment(refresh, app);
        assertEquals(Arrays.asList(PRIMARY, SHARED, PRIMARY, SHARED), requests);
        assertSame(environment, ownerField.get(null));
        assertEquals(Collections.singleton(PRIMARY), listeners.keySet());
        listeners.get(PRIMARY).receiveConfigInfo("demo.remote=pushed");
        assertEquals("primary", refresh.getProperty("demo.remote"));
        assertEquals("pushed", environment.getProperty("demo.remote"));
    }

    /**
     * 主配置先未命中、共享配置已可见时，仅补读主配置。
     * 补读前应完成主配置订阅，恢复后主配置仍优先于共享配置，且不能覆盖本地值。
     */
    @Test
    public void recoversPrimaryBeforeSharedWithoutSubscribingTwice() {
        settings.put("spring.cloud.refresh.enabled", "true");
        reader = (name, attempt) -> {
            if (SHARED.equals(name)) {
                return SHARED_CONTENT;
            }
            if (attempt == 1) {
                return null;
            }
            assertNotNull(listeners.get(PRIMARY));
            return PRIMARY_CONTENT;
        };

        loadWithStartupLog(15000);

        assertEquals(Arrays.asList(PRIMARY, SHARED, PRIMARY), requests);
        assertEquals(Collections.singleton(PRIMARY), listeners.keySet());
        assertEquals("local", environment.getProperty("demo.local"));
        assertEquals("primary", environment.getProperty("demo.remote"));
        assertEquals("shared", environment.getProperty("demo.shared"));
        /*
         * 用删除事件移除优先来源，验证共享配置一直留在原位置。
         */
        listeners.get(PRIMARY).receiveConfigInfo(null);
        assertEquals("fallback", environment.getProperty("demo.remote"));
    }

    /**
     * 将启动补读超时设为零后，主配置未命中时不再发起查询。
     * 主配置仍保留订阅和原有优先级，后续推送应覆盖共享配置的同名值。
     */
    @Test
    public void zeroRetryTimeoutKeepsSubscriptionWithoutAnotherRead() {
        settings.put("spring.cloud.nacos.config.startup-retry-timeout", "0");
        settings.put("spring.cloud.refresh.enabled", "true");
        reader = (name, attempt) -> {
            assertEquals(1, attempt);
            return SHARED.equals(name) ? SHARED_CONTENT : null;
        };

        List<String> logs = loadWithStartupLog(0);

        assertTrue(logs.stream().anyMatch(line -> line.contains("跳过补读")
                && line.contains(PRIMARY) && line.contains("监听已注册")));
        assertTrue(logs.stream().noneMatch(line -> line.contains("开始补读")));
        assertEquals(Arrays.asList(PRIMARY, SHARED), requests);
        assertEquals(Collections.singleton(PRIMARY), listeners.keySet());
        assertEquals("fallback", environment.getProperty("demo.remote"));
        listeners.get(PRIMARY).receiveConfigInfo(PRIMARY_CONTENT);
        assertEquals("primary", environment.getProperty("demo.remote"));
    }

    /**
     * 两秒的补读窗口仅限制补读请求，主配置和共享配置的首次读取仍各有五秒超时。
     */
    @Test
    public void retryTimeoutOnlyLimitsSubsequentReads() {
        settings.put("spring.cloud.nacos.config.startup-retry-timeout", "2s");
        reader = (name, attempt) -> {
            if (SHARED.equals(name)) {
                return SHARED_CONTENT;
            }
            return attempt == 1 ? null : PRIMARY_CONTENT;
        };

        List<String> logs = loadWithStartupLog(2000);

        assertTrue(logs.stream().anyMatch(line -> line.contains("开始补读")));
        assertTrue(logs.stream().anyMatch(line -> line.contains("补读成功")));
        /*
         * 直接核对 SDK 收到的毫秒参数，补读可用时长应为正且不超过剩余窗口。
         */
        assertEquals(Arrays.asList(PRIMARY, SHARED, PRIMARY), requests);
        assertEquals(Arrays.asList(5000L, 5000L), readTimeouts.subList(0, 2));
        long retryTimeout = readTimeouts.get(2);
        assertTrue(retryTimeout > 0 && retryTimeout <= 2000);
        assertEquals("primary", environment.getProperty("demo.remote"));
    }

    /**
     * 通过加载器的日志入口捕获本次启动消息，检查生效的补读时长仅输出一次。
     *
     * @param expectedTimeoutMs 预期补读时长，单位为毫秒，零表示关闭补读
     * @return 按输出顺序记录的消息，供各场景核对补读和监听状态
     */
    private List<String> loadWithStartupLog(long expectedTimeoutMs) {
        List<String> logs = new ArrayList<>();
        NacosConfigLoader loader = new NacosConfigLoader() {
            /**
             * 仅记录当前加载器的输出，不替换进程共享的标准输出流。
             *
             * @param error 是否为错误消息
             * @param msg 加载器输出的消息正文
             */
            @Override
            public void log(boolean error, String msg) {
                logs.add(msg);
            }
        };
        loader.postProcessEnvironment(environment, application(Enabled.class));
        String expected = NacosConfigConstants.NACOS_CONFIG_STARTUP_RETRY_TIMEOUT + "=" + expectedTimeoutMs + "ms";
        assertEquals(expected, 1L, logs.stream().filter(line -> line.contains(expected)).count());
        return logs;
    }

    /**
     * 共享配置晚于主配置可见时，遵循共享项自己的刷新开关，不重新查询或订阅主配置。
     */
    @Test
    public void recoversSharedUsingItsOwnRefreshFlag() {
        settings.put("spring.cloud.nacos.config.shared-configs[0].refresh", "true");
        reader = (name, attempt) -> {
            if (PRIMARY.equals(name)) {
                return PRIMARY_CONTENT;
            }
            if (attempt == 1) {
                return null;
            }
            assertNotNull(listeners.get(SHARED));
            return SHARED_CONTENT;
        };

        new NacosConfigLoader().postProcessEnvironment(environment, application(Enabled.class));

        assertEquals(Arrays.asList(PRIMARY, SHARED, SHARED), requests);
        assertEquals(Collections.singleton(SHARED), listeners.keySet());
        assertEquals("primary", environment.getProperty("demo.remote"));
        assertEquals("shared", environment.getProperty("demo.shared"));
    }

    /**
     * 自定义空间的两份配置都暂不可见时，在原连接补读两项。
     * 即使关闭刷新，启动时仍应补读，且不能探测默认空间或提前关闭连接。
     */
    @Test
    public void retriesBothMissingSourcesWithinCustomNamespace() {
        settings.put("spring.cloud.nacos.config.namespace", "orders");
        reader = (name, attempt) -> {
            if (attempt == 1) {
                return null;
            }
            return PRIMARY.equals(name) ? PRIMARY_CONTENT : SHARED_CONTENT;
        };

        new NacosConfigLoader().postProcessEnvironment(environment, application(Enabled.class));

        assertEquals(Arrays.asList(PRIMARY, SHARED), requests.subList(0, 2));
        assertEquals(2, Collections.frequency(requests, PRIMARY));
        assertEquals(2, Collections.frequency(requests, SHARED));
        assertEquals("primary", environment.getProperty("demo.remote"));
        assertEquals("shared", environment.getProperty("demo.shared"));
        assertTrue(listeners.isEmpty());
        assertEquals(0, shutdowns);
    }

    /**
     * 在补读返回旧值前同步触发推送，模拟请求与回调交错，后返回的旧配置不能覆盖推送内容。
     */
    @Test
    public void keepsPushThatArrivesWhileRetryIsInFlight() {
        settings.put("spring.cloud.refresh.enabled", "true");
        reader = (name, attempt) -> {
            if (SHARED.equals(name)) {
                return SHARED_CONTENT;
            }
            if (attempt == 1) {
                return null;
            }
            listeners.get(PRIMARY).receiveConfigInfo("demo.remote=pushed");
            return PRIMARY_CONTENT;
        };

        new NacosConfigLoader().postProcessEnvironment(environment, application(Enabled.class));

        assertEquals(Arrays.asList(PRIMARY, SHARED, PRIMARY), requests);
        assertEquals("pushed", environment.getProperty("demo.remote"));
        assertEquals("shared", environment.getProperty("demo.shared"));
    }

    /**
     * 补读返回空值时置位中断标志，下一次等待必须及时终止并保留中断状态，同时释放已注册的订阅。
     *
     * @throws IllegalAccessException 无法核对加载器的关闭状态
     */
    @Test
    public void interruptedRetryRestoresInterruptAndClosesClient() throws IllegalAccessException {
        settings.put("spring.cloud.refresh.enabled", "true");
        reader = (name, attempt) -> {
            if (SHARED.equals(name)) {
                return SHARED_CONTENT;
            }
            if (attempt == 2) {
                Thread.currentThread().interrupt();
            }
            return null;
        };

        try {
            assertThrows(IllegalStateException.class,
                    () -> new NacosConfigLoader().postProcessEnvironment(environment, application(Enabled.class)));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(Arrays.asList(PRIMARY, SHARED, PRIMARY), requests);
            assertEquals(1, shutdowns);
            assertNull(serviceField.get(null));
            assertNull(ownerField.get(null));
            assertTrue(subscriptions.isEmpty());
        } finally {
            /*
             * JUnit 会复用当前线程，不能将模拟中断传递给下一条测试。
             */
            Thread.interrupted();
        }
    }

    /**
     * 空文本属于已发布配置，不能按暂未发布处理或探测其他租户。
     *
     * @throws IllegalAccessException 无法核对加载器的关闭状态
     */
    @Test
    public void neverRetriesEmptyContent() throws IllegalAccessException {
        reader = (name, attempt) -> "";
        assertFailsWithoutRetry();
    }

    /**
     * 访问被拒绝时必须直接失败，保留 SDK 抛出的原始异常。
     *
     * @throws IllegalAccessException 无法核对加载器的关闭状态
     */
    @Test
    public void neverRetriesAccessDenials() throws IllegalAccessException {
        NacosException denied = new NacosException(NacosException.NO_RIGHT, "Access denied");
        reader = (name, attempt) -> {
            throw denied;
        };
        assertEquals(denied, assertFailsWithoutRetry().getCause());
    }

    /**
     * 仅保留主配置以区分一次查询和重复读取，验证失败后应用不再持有客户端。
     *
     * @return 首次启动抛出的异常，供具体场景核对根因
     * @throws IllegalAccessException 无法读取加载器的客户端或环境字段
     */
    private IllegalStateException assertFailsWithoutRetry() throws IllegalAccessException {
        settings.remove("spring.cloud.nacos.config.shared-configs[0].data-id");
        settings.remove("spring.cloud.nacos.config.shared-configs[0].group");
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> new NacosConfigLoader().postProcessEnvironment(environment, application(Enabled.class)));
        assertEquals(Collections.singletonList(PRIMARY), requests);
        assertTrue(listeners.isEmpty());
        assertEquals(1, shutdowns);
        assertNull(serviceField.get(null));
        assertNull(ownerField.get(null));
        return failure;
    }

    /**
     * 模拟同一条连接中各配置分次可见的读取行为，不访问网络。
     */
    @FunctionalInterface
    private interface ConfigReader {

        /**
         * 根据每项配置独立的请求序号返回内容或抛出服务端错误。
         *
         * @param name 分组和 Data ID 组成的属性源名称
         * @param attempt 从一开始的该配置读取次数
         * @return 远程内容，未发布时返回 null
         * @throws NacosException 模拟服务端拒绝访问
         */
        String read(String name, int attempt) throws NacosException;
    }

    /**
     * 显式指定主类，避免 Spring Boot 从测试运行器的调用栈推断启用注解。
     *
     * @param source 启用或未启用独立客户端的主类
     * @return 仅读取测试配置的非 Web 应用，调用方负责关闭启动后的上下文
     */
    private SpringApplication application(Class<?> source) {
        SpringApplication application = new SpringApplication(source);
        application.setMainApplicationClass(source);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        application.setLogStartupInfo(false);
        application.setRegisterShutdownHook(false);
        application.setDefaultProperties(Collections.singletonMap("spring.config.name", "pure-nacos-test"));
        return application;
    }

    /**
     * 模拟开启独立配置中心的应用。
     */
    @EnableNacosConfigCenter
    static class Enabled {

        /**
         * 让 Spring Cloud 创建父容器时也能从调用栈识别带有启用注解的主类。
         *
         * @param application 指定测试主类的非 Web 应用
         * @return 已加载 bootstrap 配置的应用上下文
         */
        static ConfigurableApplicationContext main(SpringApplication application) {
            return application.run("--spring.cloud.bootstrap.enabled=true",
                    "--spring.cloud.bootstrap.name=pure-nacos-test", "--spring.cloud.refresh.enabled=true");
        }
    }

    /**
     * 模拟仅引入依赖的应用。
     */
    static class Disabled {
    }
}
