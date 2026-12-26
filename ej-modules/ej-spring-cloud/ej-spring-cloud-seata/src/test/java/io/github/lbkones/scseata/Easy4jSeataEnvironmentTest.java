package io.github.lbkones.scseata;

import io.github.lbkones.base.starter.env.EnvironmentResource;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.seataboot.SeataConfigEnvironmentPostProcessor;
import org.apache.seata.common.Constants;
import org.apache.seata.common.holder.ObjectHolder;
import org.apache.seata.spring.boot.autoconfigure.StarterConstants;
import org.apache.seata.spring.boot.autoconfigure.properties.client.ServiceProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.DefaultPropertiesPropertySource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.OverridingClassLoader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 通过 SCA 启动处理器和 Seata 的配置模型验证直连简写，不创建网络连接。
 */
class Easy4jSeataEnvironmentTest {

    /**
     * 验证 Seata 持有启动环境，后续处理器失败时也不会留下未完成的刷新副本。
     * 独立使用适配层且没有 ej-base 时，仍按原行为登记传入的环境。
     *
     * @param withBase 是否允许适配层加载 Easy4j 基础模块
     * @throws Exception 隔离加载器无法加载处理器、读取 Seata 注册表或释放资源
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void registersOnlyTheLiveEnvironmentWhenEasy4jIsPresent(boolean withBase) throws Exception {
        String[] hidden = withBase ? new String[0] : new String[]{"io.github.lbkones.base"};
        try (var dependencies = new FilteredClassLoader(hidden); var context = new GenericApplicationContext()) {
            /*
             * 让处理器与两个进程级注册表一起隔离，避免测试留下静态环境或修改其他应用的类型映射。
             * Spring 接口由父加载器提供，仍能从正常入口调用环境处理器。
             */
            var loader = new OverridingClassLoader(dependencies) {
                /**
                 * 只隔离适配层及其直接修改的两个 Seata 类型。
                 *
                 * @param className 正在加载的类名
                 * @return 需要独立静态状态时返回 true
                 */
                @Override
                protected boolean isEligibleForOverriding(String className) {
                    return className.equals(SeataConfigEnvironmentPostProcessor.class.getName())
                            || className.equals(ObjectHolder.class.getName())
                            || className.equals(StarterConstants.class.getName());
                }
            };
            var type = loader.loadClass(SeataConfigEnvironmentPostProcessor.class.getName());
            var processor = ReflectUtil.newInstance(type.asSubclass(EnvironmentPostProcessor.class));
            var holder = ReflectUtil.getStaticFieldValue(loader.loadClass(ObjectHolder.class.getName()).getField("INSTANCE"));
            String key = Constants.OBJECT_KEY_SPRING_CONFIGURABLE_ENVIRONMENT;
            var app = new SpringApplication(getClass());
            var live = context.getEnvironment();
            processor.postProcessEnvironment(live, app);
            assertSame(live, ReflectUtil.invoke(holder, "getObject", key));
            context.refresh();
            EnvironmentResource.attach(context);

            var copy = new MockEnvironment();
            copy.getPropertySources().addLast(live.getPropertySources().get(DefaultPropertiesPropertySource.NAME));
            processor.postProcessEnvironment(copy, app);
            assertSame(withBase ? live : copy, ReflectUtil.invoke(holder, "getObject", key));
        }
    }

    /**
     * 使用初始化器默认写法时，地址应属于 default 集群，禁用事务时不派生配置。
     */
    @Test
    void defaultClusterOnlyWhenEnabled() {
        var env = new MockEnvironment()
                .withProperty("easy4j.server-name", "orders")
                .withProperty("easy4j.seata-tc-url", "tc:8091");
        var processor = new Easy4jSeataEnvironment();
        processor.postProcessEnvironment(env, new SpringApplication());
        assertNull(env.getProperty("seata.service.grouplist.default"));
        env.setProperty("easy4j.seata-enable", "true");
        processor.postProcessEnvironment(env, new SpringApplication());
        assertEquals("file", env.getProperty("seata.registry.type"));
        assertEquals("tc:8091", env.getProperty("seata.service.grouplist.default"));
        assertEquals("default", env.getProperty("seata.service.vgroup-mapping.default_tx_group"));
    }

    /**
     * 验证事务协调器与业务服务分组不同，且显式指定的原生地址不继承公共凭据。
     */
    @Test
    void isolatesCoordinatorRegistration() {
        var env = new MockEnvironment()
                .withProperty("easy4j.server-name", "orders")
                .withProperty("easy4j.seata-enable", "true")
                .withProperty("easy4j.seata-registry-type", "nacos")
                .withProperty("easy4j.nacos-url", "main:8848@reader:secret")
                .withProperty("easy4j.nacos-group", "common")
                .withProperty("easy4j.seata-nacos-group", "coordinator")
                .withProperty("easy4j.seata-nacos-url", "nacos://tc:8848@operator:token");
        var processor = new Easy4jSeataEnvironment();
        processor.postProcessEnvironment(env, new SpringApplication());
        assertEquals("coordinator", env.getProperty("seata.registry.nacos.group"));
        assertEquals("tc:8848", env.getProperty("seata.registry.nacos.server-addr"));
        assertEquals("operator", env.getProperty("seata.registry.nacos.username"));

        /*
         * 另一个应用为协调器指定独立的原生地址，不能向其发送公共账号。
         */
        var other = new MockEnvironment()
                .withProperty("easy4j.server-name", "inventory")
                .withProperty("easy4j.seata-enable", "true")
                .withProperty("easy4j.nacos-url", "main:8848@reader:secret")
                .withProperty("seata.registry.type", "nacos")
                .withProperty("seata.registry.nacos.server-addr", "other:8848")
                .withProperty("seata.registry.nacos.group", "native");
        processor.postProcessEnvironment(other, new SpringApplication());
        assertEquals("native", other.getProperty("seata.registry.nacos.group"));
        assertNull(other.getProperty("seata.registry.nacos.username"));
        assertNull(other.getProperty("seata.registry.nacos.password"));
    }

    /**
     * 多集群 YAML 中原生地址优先，具名地址覆盖事务组通用地址，映射不能写死 default。
     *
     * @throws IOException YAML 资源加载失败
     */
    @Test
    void namedClusterAddressesRespectNativeSettings() throws IOException {
        String yaml = """
                easy4j:
                  server-name: orders
                  seata-enable: true
                  seata-registry-type: file
                  seata-tx-group: orders_tx
                  seata-tc-url: fallback:8091
                  seata-grouplist:
                    east: tc1:8091,tc2:8091
                    west: unused:8091
                seata:
                  service:
                    vgroup-mapping:
                      orders_tx: east
                    grouplist:
                      west: native:8091
                """;
        var env = new MockEnvironment();
        var resource = new ByteArrayResource(yaml.getBytes(StandardCharsets.UTF_8));
        env.getPropertySources().addFirst(new YamlPropertySourceLoader().load("app", resource).get(0));
        new Easy4jSeataEnvironment().postProcessEnvironment(env, new SpringApplication());
        var service = Binder.get(env).bind("seata.service", ServiceProperties.class).get();
        assertEquals("orders_tx", env.getProperty("seata.tx-service-group"));
        assertEquals("east", service.getVgroupMapping().get("orders_tx"));
        assertEquals("tc1:8091,tc2:8091", service.getGrouplist().get("east"));
        assertEquals("native:8091", service.getGrouplist().get("west"));
        assertNull(service.getGrouplist().get("default"));
    }
}
