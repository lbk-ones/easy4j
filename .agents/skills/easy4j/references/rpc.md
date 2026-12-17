# RPC

Dubbo 3 共享接口用 `@DubboService`、`@DubboReference`，见 [DNS 模块](../../../../ej-modules/ej-dns/README.md) 和 [Starter 双进程示例](../../../../ej-starter/dubbo3-spring-boot-starter/README.md)。Dubbo、OpenFeign 沿用各自客户端和契约。下文 `@RpcService`、`@RpcProxy` 属于 Easy4j RPC。

- Spring 应用引入 `ej-rpc` 并启用 `@EnableEasy4jRpc`。两端核对服务名、接口签名、契约版本、协议和序列化。契约版本独立于 Maven 版本，旧版须核对注解签名和配置。
- `timeOut` 单位为毫秒。沿用原有超时和重试策略，写请求按幂等契约重试。测试服务导出、代理注入、不可用、超时和错误映射。
- 本分支已验证 Boot 3.5.16 与 4.2.0 间的 Dubbo、Easy4j RPC 双向调用，覆盖 HTTP 和二进制 Kryo、Jackson。Seata 2.5.0 在 Boot 4.2.0 下验证了 Dubbo TCC 和 Cloud AT，见[启动配置](startup.md)。

## Dubbo 全局事务

先确认目标版本提供 [ej-seata-dubbo3](../../../../ej-modules/ej-dns/ej-seata-dubbo3/README.md) 和 `EjSysProperties` 对应简写。两端手动引入该模块并设 `easy4j.seata-enable=true`。入口标注 `org.apache.seata.spring.annotation.GlobalTransactional`，异常须传到事务切面。AT 另需启用数据源代理并预建 `undo_log`。

Dubbo 3 和 Spring Cloud Seata 默认生成 `easy4j.seata-tx-group` 的集群映射。

- 直连用 `easy4j.seata-registry-type=file` 和 `easy4j.seata-tc-url=${SEATA_TC:127.0.0.1:8091}`，按映射生成 `seata.service.grouplist.<集群名>`。多节点逗号分隔，多集群用 `easy4j.seata-grouplist.blue` 等具名配置，原生地址优先。
- Nacos 复用公共连接或设 `easy4j.seata-nacos-url`，独立分组设 `easy4j.seata-nacos-group`。使用原生 `seata.registry.nacos.server-addr` 时单独配置凭据。

## 默认连接

- 业务端口默认 9898，独立于调度端口。直连设 `easy4j.rpc.client.host`，端口变更时按启动日志设 `easy4j.rpc.client.port`。显式服务 URL 优先。
- Spring 未指定注册类型且无可用注册库时用 NONE。`easy4j.disabled.db.autoddl=true` 使 JDBC 注册按 `none` 运行，跳过建表、订阅轮询、心跳及内置 JDBC 监控的周期采集和清理。跨进程用直连或 Nacos，自定义指标存储仍可用。

- `easy4j.rpc.register-type=NACOS` 依次取 `registry-nacos.*`、发现配置、公共配置。仅配配置中心时可复用其连接。未指定业务分组时用模块默认组，切换独立地址须单独提供凭据。

## 导出、引用和调用

共享接口放契约模块，提供者的示例查询换成实际业务。

```java
/**
 * 定义订单查询服务的共享 RPC 契约。
 */
public interface OrderRpc {
    /**
     * 查询订单当前状态。
     *
     * @param orderId 已校验的订单标识
     * @return 订单当前状态
     */
    String findStatus(long orderId);
}
```

```java
import easy4j.infra.rpc.integrated.spring.annotations.RpcService;

/**
 * 演示导出共享订单契约，固定返回值仅用于验证连通性。
 */
@RpcService(serviceName = "orders", version = "1.0.0")
public class OrderRpcProvider implements OrderRpc {
    /**
     * 返回用于连通性验证的示例状态。
     *
     * @param orderId 消费方传入的订单标识
     * @return 示例状态
     */
    @Override
    public String findStatus(long orderId) {
        return "CREATED";
    }
}
```

```java
import easy4j.infra.rpc.integrated.spring.annotations.RpcProxy;
import org.springframework.stereotype.Component;

/**
 * 通过 Spring 管理的 Easy4j RPC 代理读取订单状态。
 */
@Component
class OrderStatusClient {
    @RpcProxy(value = "orders", version = "1.0.0", timeOut = 1500)
    private OrderRpc orders;

    /**
     * 调用远端订单查询接口。
     *
     * @param orderId 已校验的订单标识
     * @return 远端服务返回的状态
     */
    String findStatus(long orderId) {
        return orders.findStatus(orderId);
    }
}
```

直连可设 `easy4j.rpc.reference.orders.url`。URL 有 scheme 时省略注解 `protocol`。

## 通过上下文使用客户端

模块仅依赖 `ej-context` 时，宿主启用 `@EnableEasy4jRpc`，`ej-rpc` 通过 `AutoRegisterContext` 注册 `easy4j.infra.context.api.rpc.Easy4jRpcClient`。**容器刷新后**用 `context.get(Easy4jRpcClient.class).reference("orders", OrderRpc.class)` 获取单播代理，支持发现或 `easy4j.rpc.reference.orders.url` 直连。避免在 Bean 构造中读取。

嵌套 JAR 用 Java SPI `easy4j.infra.context.api.rpc.RpcPayloadTypes` 声明双方共享的具体 Kryo 传输类型。`easy4j.rpc.server.bind-address` 限制监听地址，缺省沿用原行为。见[认证调用示例](../../../../ej-texample/ej-console-example/README.md#双进程验证-ej-rpc-鉴权)。

## 跨模块节点发现

3.0.0 依赖链为 `ej-schedule → ej-rpc → ej-registry`。[ej-registry](../../../../ej-modules/ej-registry/README.md) 提供路径订阅、JDBC、Nacos Naming 和治理。路径和业务名共用 `Registry` 生命周期。

- 独立应用用 `easy4j.infra.registry.RegistryConfig` 和 `RegistryFactory` 创建客户端，调用 `start()` 后使用，退出时释放工厂。RPC 宿主复用并管理 `IntegratedFactory.getRegistry()` 和 `IntegratedFactory.getServiceControl()`。
- 仅按业务名发现时，用 `ej-registry` 的 `RegistryFactory.createNodeRegistry(config, dataSource, namespace, ttlMillis)` 创建客户端，通过 `RegistryNode` 发布，启动后定期续租，关闭时注销本会话。
- 默认 JDBC 经 `ej-db-access` ORM 访问 `sys_e4j_jdbc_reg_data`，缺表时 `DynamicDDL` 按 `SysE4jJdbcRegData` 创建，无需脚本。路径 `get(key)` 返回 `null` 表示不存在，空字符串原样返回。
- Nacos 需引入可选 SDK `com.alibaba.nacos:nacos-client`。设 `RegisterType.NACOS` 并指定 Naming 连接后可省略数据源。
- 独立直连监听用 `RpcServer.isolated(config)`，从 `easy4j.infra.registry` 导入 `RegisterType` 并设 `RegisterType.NONE`，不替换主端口。调度分发和回调已封装，见 [Job Skill](../../job/SKILL.md)。

## RPC 监控

3.0.0 的 `easy4j.rpc.registry-jdbc-url`、`easy4j.rpc.registry-nacos.server-addr`、`easy4j.rpc.monitor.storage.url`、`easy4j.rpc-monitor.query.datasource.url` 支持 `地址@用户名:密码`，同组分项补齐凭据。把旧 `easy4j.rpc.monitor.jdbc-url` 和凭据迁到 `easy4j.rpc.monitor.storage.url`。独立查询设 `easy4j.rpc-monitor.query.enabled` 和 `easy4j.rpc-monitor.query.datasource`，读写共用监控库和环境标识。

新建 `rpc_monitor_instance` 时 CPU、内存、磁盘使用率列用 `DECIMAL(24,18)`。旧浮点列可保留，改类型须单独迁移。
