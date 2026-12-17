# RPC

使用 Dubbo 3 时按 [DNS 模块](../../../../ej-modules/ej-dns/README.md) 和 [Starter 双进程示例](../../../../ej-starter/dubbo3-spring-boot-starter/README.md) 接入。共享接口使用 `@DubboService` 和 `@DubboReference`。下文的 `@RpcService` 与 `@RpcProxy` 属于独立的 Easy4j RPC。

本分支已通过 Boot 3.5.16 与 4.2.0 的 Dubbo、Easy4j RPC 双向调用，覆盖 HTTP 和二进制 Kryo、Jackson。Seata 2.5.0 在 Boot 4.2.0 下验证了 Dubbo TCC 和 Cloud AT，参见[启动配置](startup.md)。Dubbo 服务参与 Seata 时，在消费端和提供端分别手动引入 [ej-seata-dubbo3](../../../../ej-modules/ej-dns/ej-seata-dubbo3/README.md)，设置 `easy4j.seata-enable=true`。入口用 `org.apache.seata.spring.annotation.GlobalTransactional`，异常需传播至事务切面。`easy4j.seata-tx-group` 对应的集群映射默认由模块生成。当前仓库的 Dubbo 3 与 Spring Cloud Seata 模块均支持 `easy4j.seata-registry-type=file` 和 `easy4j.seata-tc-url=${SEATA_TC:127.0.0.1:8091}`。直连地址按实际事务组的集群映射生成 `seata.service.grouplist.<集群名>`，多个节点用逗号分隔。多集群可用 `easy4j.seata-grouplist.blue` 等具名配置，原生地址优先。旧版需核对 `EjSysProperties` 是否已有这些简写。使用 Nacos 注册时可复用公共连接或指定 `easy4j.seata-nacos-url`。独立分组设置 `easy4j.seata-nacos-group`。使用原生 `seata.registry.nacos.server-addr` 时请独立配置凭据。AT 模式还需启用数据源代理并预建 `undo_log`。实际接入前核对应用版本是否已有此可选模块。

- 先确认应用使用的 RPC 集成。在已有 Easy4j RPC 的 Spring 应用中，以下示例要求 `ej-rpc` 和对应的启动配置已启用，例如参考版本的 `@EnableEasy4jRpc`。Dubbo、OpenFeign 等应用沿用自己的客户端、契约和接入方式。
- 提供者和消费者共享同一契约。确认服务名、接口签名、服务契约版本、实际协议和序列化配置。服务契约的版本独立于 Maven 构件版本。下面用的是参考版本支持的注解属性，旧版需按当前签名和配置替换。
- `timeOut` 在参考版本中使用毫秒。配置超时和重试时，保留应用已有策略。会产生写入的调用按业务幂等契约设置重试。在启动或集成测试中验证导出和代理注入，再覆盖服务不可用、超时及错误映射。

全局设置 `easy4j.disabled.db.autoddl=true` 时，JDBC 注册中心按 `none` 运行，跳过建表、订阅轮询和心跳。跨进程调用请配置直连地址或使用 Nacos。内置 JDBC 监控不会启动周期采集和清理，自定义指标存储可继续使用。

## 默认连接

业务 RPC 服务端和直连客户端统一默认端口 9898。指定 `easy4j.rpc.client.host` 即可直连，无需设置默认端口。服务端改用其他端口时按照启动日志设置 `easy4j.rpc.client.port`，显式服务 URL 优先。Spring 启用 RPC 且没有配置注册类型和可用注册库时使用 NONE。调度专用端口与业务 RPC 独立。

选择 `easy4j.rpc.register-type=NACOS` 时，模块的 `registry-nacos.*` 优先于 Easy4j 发现配置及公共 Nacos 配置。仅配置了配置中心地址时可复用其连接。未指定业务分组时沿用模块默认组，切换到不同的模块专用地址时需单独提供凭据。

## 导出、引用和调用

把共享接口放在应用已有的契约模块。下方提供方只演示导出路径，业务方法替换为应用现有查询。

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

应用使用直连时，检查该版本支持的配置。参考版本可设置 `easy4j.rpc.reference.orders.url`。URL 携带协议 scheme 时，由其选择协议，省略注解的 `protocol` 属性。

## 通过上下文使用客户端

在仅依赖 `ej-context` 的模块中使用 `easy4j.infra.context.api.rpc.Easy4jRpcClient`。宿主应用启用 `@EnableEasy4jRpc` 后，`ej-rpc` 通过 `AutoRegisterContext` 回调注册实现。在容器完成刷新后通过 `context.get(Easy4jRpcClient.class).reference("orders", OrderRpc.class)` 获取单播代理。支持服务发现与 `easy4j.rpc.reference.orders.url` 直连。不要在 Bean 构造期间提前读取上下文。

内置契约需要在嵌套 JAR 中声明 Kryo 传输类型时，通过 Java SPI 实现 `easy4j.infra.context.api.rpc.RpcPayloadTypes`，只列出双方共享的具体传输类型。`easy4j.rpc.server.bind-address` 可限制服务监听地址，未设置时沿用原有监听行为。可参考[认证调用示例](../../../../ej-texample/ej-console-example/README.md#双进程验证-ej-rpc-鉴权)。

## 跨模块节点发现

JDBC 注册中心由 `ej-db-access` ORM 读写，缺表时通过 `DynamicDDL` 按 `SysE4jJdbcRegData` 生成 `sys_e4j_jdbc_reg_data`，已有表直接复用。新版本不需要部署各数据库的注册表脚本。使用路径注册接口时，`get(key)` 返回 `null` 表示路径不存在，写入空字符串的记录读取时仍返回空字符串。

路径订阅与业务名注册共用 `Registry` 和同一个客户端生命周期。只需要业务名注册与发现时，通过 `ej-registry` 的 `RegistryFactory.createNodeRegistry(config, dataSource, namespace, ttlMillis)` 创建 `Registry`，用 `RegistryNode` 发布业务名称。默认 JDBC，设置 `RegisterType.NACOS` 并指定 Naming 连接后可省略数据源。启动后周期续租，调用方关闭客户端时注销本会话。本仓 2.1.7 的依赖顺序是 `ej-schedule → ej-rpc → ej-registry`。路径订阅、JDBC、Nacos Naming 和服务治理均由 [ej-registry](../../../../ej-modules/ej-registry/README.md) 提供。独立应用用 `easy4j.infra.registry.RegistryConfig` 和 `RegistryFactory` 创建客户端，调用 `start()` 后使用并在关闭时释放工厂。RPC 宿主复用 `IntegratedFactory.getRegistry()` 和 `IntegratedFactory.getServiceControl()`，由宿主管理生命周期。Nacos SDK 为可选依赖，使用时由应用引入 `com.alibaba.nacos:nacos-client`。已有选址逻辑需要专用直连监听器时，可用 `RpcServer.isolated(config)`，要求从 `easy4j.infra.registry` 导入 `RegisterType` 并设置 `RegisterType.NONE`，不会替换宿主应用主端口。任务调度的分发和回调已封装此流程，接入见 [Job Skill](../../job/SKILL.md)。

## RPC 监控

本仓 2.1.7 源码支持在 `easy4j.rpc.registry-jdbc-url`、`easy4j.rpc.registry-nacos.server-addr`、`easy4j.rpc.monitor.storage.url` 和 `easy4j.rpc-monitor.query.datasource.url` 中使用 `地址@用户名:密码`。从旧的 `easy4j.rpc.monitor.jdbc-url` 迁移时，把写入地址和凭据合并到 `easy4j.rpc.monitor.storage.url`。同组分项仍能补齐未写入简写的凭据。独立查询使用 `easy4j.rpc-monitor.query.enabled` 和 `easy4j.rpc-monitor.query.datasource` 配置。读写端应指向同一监控库，并使用相同的环境标识。

新建 `rpc_monitor_instance` 表的资源使用率列使用 `DECIMAL(24,18)`。在应用预先建表时按该精度定义 CPU、内存和磁盘使用率列。已有浮点列可继续读写，列类型转换由应用数据库迁移处理。
