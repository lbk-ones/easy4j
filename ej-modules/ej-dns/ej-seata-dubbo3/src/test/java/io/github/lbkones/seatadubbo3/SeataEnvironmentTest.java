package io.github.lbkones.seatadubbo3;

import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.RpcException;
import org.apache.dubbo.rpc.RpcInvocation;
import org.apache.seata.core.context.RootContext;
import org.apache.seata.core.model.BranchType;
import org.apache.seata.spring.boot.autoconfigure.properties.client.ServiceProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 不连接协调器，分别验证启用条件、连接和事务组优先级、同步异常后的上下文恢复。
 */
class SeataEnvironmentTest {

    /**
     * 直连地址必须使用事务组实际映射的集群。更换分组并重新准备环境时不能残留旧键。
     * 验证地址占位符和 Spring 对 Seata 原生配置模型的绑定。
     */
    @Test
    void directAddressFollowsMappedCluster() {
        var env = new MockEnvironment()
                .withProperty("easy4j.seata-enable", "true")
                .withProperty("easy4j.seata-tc-url", "${SEATA_TC:127.0.0.1:8091}")
                .withProperty("easy4j.seata-tx-group", "orders_tx")
                .withProperty("seata.service.vgroup-mapping.orders_tx", "blue");
        var processor = new SeataEnvironment();
        processor.postProcessEnvironment(env, new SpringApplication());
        assertNull(env.getProperty("seata.service.grouplist.default"));
        assertEquals("127.0.0.1:8091", env.getProperty("seata.service.grouplist.blue"));
        env.setProperty("SEATA_TC", "tc1:8091,tc2:8091");
        var service = Binder.get(env).bind("seata.service", ServiceProperties.class).get();
        assertEquals("blue", service.getVgroupMapping().get("orders_tx"));
        assertEquals("tc1:8091,tc2:8091", service.getGrouplist().get("blue"));

        env.setProperty("seata.tx-service-group", "other_tx");
        env.setProperty("easy4j.seata-nacos-cluster", "green");
        processor.postProcessEnvironment(env, new SpringApplication());
        assertNull(env.getProperty("seata.service.grouplist.blue"));
        assertEquals("tc1:8091,tc2:8091", env.getProperty("seata.service.grouplist.green"));
        env.setProperty("seata.registry.type", "nacos");
        processor.postProcessEnvironment(env, new SpringApplication());
        assertNull(env.getProperty("seata.service.grouplist.green"));
    }

    /**
     * 手动引入但未启用时不能使用 Seata Starter 的默认开启行为。
     */
    @Test
    void disabledByDefault() {
        var env = new MockEnvironment().withProperty("easy4j.nacos-url", "registry:8848@a:b");
        new SeataEnvironment().postProcessEnvironment(env, new SpringApplication());
        assertFalse(env.getRequiredProperty("seata.enabled", Boolean.class));
        assertNull(env.getProperty("dubbo.consumer.filter"));
        assertNull(env.getProperty("seata.registry.nacos.username"));
    }

    /**
     * 复用 SCA 的公共连接语法，专用连接只覆盖显式提供的字段。
     *
     * @throws IOException 测试 YAML 加载失败
     */
    @Test
    void nacosOverridesAndGroupMapping() throws IOException {
        String yaml = """
                easy4j:
                  server-name: order
                  seata-enable: true
                  seata-tx-group: order_tx
                  nacos-url: "common:8848@reader:secret"
                  nacos-group: common
                  nacos-namespace: test-space
                  seata-nacos-url: "tc1:8848,tc2:8848@:p@ss:word"
                  seata-nacos-group: isolated
                  seata-nacos-cluster: blue
                dubbo:
                  consumer:
                    filter: custom
                """;
        var env = new MockEnvironment();
        env.getPropertySources().addFirst(new YamlPropertySourceLoader().load("app",
                new ByteArrayResource(yaml.getBytes(StandardCharsets.UTF_8))).get(0));
        var processor = new SeataEnvironment();
        processor.postProcessEnvironment(env, new SpringApplication());
        processor.postProcessEnvironment(env, new SpringApplication());
        assertEquals("true", env.getProperty("seata.enabled"));
        assertEquals("order", env.getProperty("seata.application-id"));
        assertEquals("nacos", env.getProperty("seata.registry.type"));
        assertEquals("tc1:8848,tc2:8848", env.getProperty("seata.registry.nacos.server-addr"));
        assertEquals("reader", env.getProperty("seata.registry.nacos.username"));
        assertEquals("p@ss:word", env.getProperty("seata.registry.nacos.password"));
        assertEquals("isolated", env.getProperty("seata.registry.nacos.group"));
        assertEquals("test-space", env.getProperty("seata.registry.nacos.namespace"));
        assertEquals("blue", env.getProperty("seata.service.vgroup-mapping.order_tx"));
        assertEquals("custom,ejSeataConsumer", env.getProperty("dubbo.consumer.filter"));
        assertEquals("ejSeataProvider", env.getProperty("dubbo.provider.filter"));
        assertEquals("false", env.getProperty("seata.enable-auto-data-source-proxy"));
    }

    /**
     * 原生键可以覆盖默认事务组映射和代理设置。使用独立原生地址时不得复制公共密码。
     */
    @Test
    void nativeSettingsTakePrecedence() {
        var env = new MockEnvironment()
                .withProperty("easy4j.seata-enable", "true")
                .withProperty("easy4j.nacos-url", "main:8848@user:pass")
                .withProperty("easy4j.seata-tx-group", "other")
                .withProperty("seata.tx-service-group", "native")
                .withProperty("seata.service.vgroup-mapping.native", "direct")
                .withProperty("seata.registry.type", "nacos")
                .withProperty("seata.registry.nacos.server-addr", "separate:8848")
                .withProperty("seata.enable-auto-data-source-proxy", "true");
        new SeataEnvironment().postProcessEnvironment(env, new SpringApplication());
        assertEquals("direct", env.getProperty("seata.service.vgroup-mapping.native"));
        assertNull(env.getProperty("seata.service.vgroup-mapping.other"));
        assertEquals("true", env.getProperty("seata.enable-auto-data-source-proxy"));
        assertNull(env.getProperty("seata.registry.nacos.password"));
    }

    /**
     * 服务发现与事务协调器共用一套公共 Nacos 连接，直连模式下不展开这些参数。
     */
    @Test
    void sharedConnectionIsOnlyUsedForNacos() {
        for (String type : new String[]{"nacos", "file"}) {
            var env = new MockEnvironment()
                    .withProperty("easy4j.seata-enable", "true")
                    .withProperty("easy4j.nacos-url", "main:8848@user:pass")
                    .withProperty("easy4j.nacos-group", "common")
                    .withProperty("easy4j.seata-registry-type", type);
            new SeataEnvironment().postProcessEnvironment(env, new SpringApplication());
            if ("nacos".equals(type)) {
                assertEquals("main:8848", env.getProperty("seata.registry.nacos.server-addr"));
                assertEquals("user", env.getProperty("seata.registry.nacos.username"));
                assertEquals("common", env.getProperty("seata.registry.nacos.group"));
            } else {
                assertNull(env.getProperty("seata.registry.nacos.server-addr"));
            }
        }
    }

    /**
     * 模拟同线程嵌套 TCC 调用与小写附件。下游失败后，原事务与分支都必须恢复。
     */
    @Test
    void nestedFailureRestoresCaller() {
        var request = new RpcInvocation();
        var next = mock(Invoker.class);
        try {
            RootContext.bind("incoming");
            RootContext.bindBranchType(BranchType.TCC);
            when(next.invoke(request)).thenReturn(new AppResponse());
            new SeataConsumerFilter().invoke(next, request);
            assertEquals("incoming", request.getAttachment("TX_XID"));
            assertEquals("TCC", request.getAttachment("TX_BRANCH_TYPE"));
            RootContext.unbindBranchType();
            RootContext.bind("outer");
            RootContext.bindBranchType(BranchType.XA);
            var remote = new RpcInvocation();
            remote.setAttachment("tx_xid", "incoming");
            remote.setAttachment("tx_branch_type", "TCC");
            when(next.invoke(remote)).thenAnswer(call -> {
                assertEquals("incoming", RootContext.getXID());
                assertTrue(RootContext.inTccBranch());
                throw new RpcException("probe");
            });
            assertThrows(RpcException.class, () -> new SeataProviderFilter().invoke(next, remote));
            assertEquals("outer", RootContext.getXID());
            assertEquals(BranchType.XA, RootContext.getBranchType());
        } finally {
            RootContext.unbindBranchType();
            RootContext.unbind();
        }
    }
}
