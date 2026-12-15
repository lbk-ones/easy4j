# ej-registry 共享注册中心

只需要注册发现的模块直接依赖 `io.github.lbk-ones:ej-registry`，版本由 `ej-bom` 管理。依赖链为 `ej-schedule → ej-rpc → ej-registry`。引入 RPC 或 Easy4j Schedule 的项目已包含注册模块。独立使用注册中心无需启动 RPC 服务端。

[Registry](src/main/java/easy4j/infra/registry/Registry.java) 统一提供按路径注册与订阅、按业务名称心跳与发现两组操作。两组操作共享同一个客户端的连接、启动和清理流程。默认 JDBC，支持 Nacos Naming。

| 创建入口 | 适用场景 | 谁负责关闭 |
| --- | --- | --- |
| `factory.get(config, connections)` | 同一工厂复用客户端，提供服务治理缓存。按名称操作默认使用业务命名空间 `default`，租期 15 秒 | 调用 `factory.close()` |
| `RegistryFactory.createNodeRegistry(config, dataSource, namespace, ttlMillis)` | 指定业务命名空间和租期，独立管理应用或 Worker 的生命周期 | 调用 `registry.close()` |

两种入口均返回 `Registry`。业务命名空间只影响节点心跳和发现，路径注册仍使用传入的完整路径。先前直接使用 `NodeRegistry` 的代码应改为导入 `easy4j.infra.registry.Registry`，并重新编译。原有心跳、查询和停发方法签名不变。

## 路径注册和订阅

示例中的 `dataSource` 是调用方持有的注册库数据源。每个独立注册库创建一个工厂，在服务启动时创建和启动客户端，服务关闭时统一关闭工厂。以下代码用一个作用域展示完整生命周期。

```java
import easy4j.infra.registry.RegisterInfoType;
import easy4j.infra.registry.Registry;
import easy4j.infra.registry.RegistryAddress;
import easy4j.infra.registry.RegistryConfig;
import easy4j.infra.registry.RegistryFactory;

RegistryConfig config = new RegistryConfig();
try (RegistryFactory factory = new RegistryFactory()) {
    Registry registry = factory.get(config, () -> dataSource);
    registry.start();
    RegistryAddress address = new RegistryAddress("10.1.0.8", 9010);
    String service = RegisterInfoType.NODE.wrap("orders", null);
    registry.subscribe(service, event -> System.out.println(event.path()));
    registry.put(RegisterInfoType.NODE.wrap("orders", address), "ready", true);
    factory.getServiceControl().control("orders", address, policy -> policy.setWeight(12));
}
```

业务名称应与既有 RPC 服务隔离。示例中的 `ready` 是自定义节点值，RPC 服务由 `ej-rpc` 定期写入其约定的心跳内容。注册键按主机和端口区分，IPv6 端口前的地址用方括号包裹。节点路径为 `/e4j/node/<服务名>/<地址>`，策略路径为 `/e4j/service/<服务名>/<地址>`。

- 独立数据库可调用 `config.setRegistryJdbcUrl(url)` 后使用 `factory.get(config)`。显式地址优先，支持 `地址@用户名:密码`，也可分别设置账号和密码。JDBC 在首次登记订阅或连接监听器时启用后台轮询，默认每 10 秒批量读取订阅路径。仅心跳和主动发现无需轮询线程。正常关闭时清理本客户端登记的临时记录，持久策略保留。
- Nacos 应用额外引入可选 SDK `com.alibaba.nacos:nacos-client`，本仓使用 3.2.2。将 `config.setRegisterType(RegisterType.NACOS)` 和 `config.getRegistryNacos().setServerAddr(address)` 放在首次 `factory.get(config)` 之前。发布方和订阅方使用同一命名空间与分组。节点使用临时实例，策略保存在 `<group>_POLICY` 分组，重连后补拉快照。业务节点客户端也支持这组连接参数。
- 同一工厂重复获取相同类型的后端会复用客户端。变更地址、分组或切换后端时先调用 `factory.close()`，再获取并启动新客户端。不同工厂的服务策略缓存相互隔离。选择 `RegisterType.NONE` 的直连应用应跳过注册初始化。

## 从旧版 RPC 迁移

数据库、注册路径、Nacos 分组和元数据键沿用原协议。直接调用旧 Java 类型的应用需要更新导入并重新编译。RPC 配置键与注解使用方式见 [RPC 注册中心](../ej-rpc/readme.md#注册中心)。

| 原有入口 | 当前入口 |
| --- | --- |
| RPC 注册中心接口、事件、快照、监听器、注册异常 | 从 `easy4j.infra.registry` 导入对应类型 |
| `RegisterType`、`RegisterInfoType`、`RetryType`、`ServiceManagement` | 从 `easy4j.infra.registry` 导入 |
| JDBC 实现、Nacos 实现和 `NacosRegistryConfig` | 分别从 `easy4j.infra.registry.jdbc` 和 `easy4j.infra.registry.nacos` 导入 |
| RPC 宿主中的静态 `RegistryFactory.get()` 和 `close()` | 由 `easy4j.infra.rpc.integrated.IntegratedFactory` 提供 `getRegistry()` 和 `closeRegistry()`，一般交给宿主管理 |
| `ServiceControl.INSTANCE` | RPC 启动后用 `IntegratedFactory.getServiceControl()`，独立客户端用 `factory.getServiceControl()` |
| RPC 的 `ServiceManagement.getServiceManagement(service, host, config)` | `IntegratedFactory.getServiceManagement(service, host, config)`，独立客户端通过 `ServiceControl.lookup(service, address)` 读取 |
| 无参 `JdbcOperate` | RPC 中用 `IntegratedFactory.getRegistryJdbc()`，独立使用时传入连接管理器或 JDBC 地址 |

## 按业务名管理节点

- [RegistryNode](src/main/java/easy4j/infra/registry/RegistryNode.java) 是只读快照，包含节点编号、主机、端口、服务名集合、扩展指标、心跳时间和启停状态。
- [JdbcRegistry](src/main/java/easy4j/infra/registry/jdbc/JdbcRegistry.java) 和 [NacosRegistry](src/main/java/easy4j/infra/registry/nacos/NacosRegistry.java) 共享租约和发现逻辑。每个节点每次心跳只写一行或一个临时实例，即使发布了多个服务名。
- [JdbcRegistryStore](src/main/java/easy4j/infra/registry/jdbc/JdbcRegistryStore.java) 封装建表、路径批量查询、写入和临时记录回收。[ej-rpc](../ej-rpc/readme.md#注册中心) 和业务节点客户端共用这层存储。

### 最小调用

下面展示一次心跳和发现，`dataSource` 为应用提供的 `javax.sql.DataSource`。实际部署时，提供者和调用者各自创建长生命周期的注册客户端，共用注册后端、命名空间和租期。先完成服务端监听，再发布可供其他进程访问的真实地址。

```java
import easy4j.infra.registry.Registry;
import easy4j.infra.registry.RegistryNode;
import easy4j.infra.registry.RegistryConfig;
import easy4j.infra.registry.RegistryFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;

RegistryConfig config = new RegistryConfig();
try (Registry registry = RegistryFactory.createNodeRegistry(config, dataSource, "orders-prod", 15_000)) {
    registry.start();
    registry.heartbeat(new RegistryNode(
            "worker-01", "10.1.0.8", 9010,
            Set.of("reconcileOrders", "rebuildReport"), Map.of("running", "3")
    ));
    List<RegistryNode> candidates = registry.discover("reconcileOrders");
    registry.setEnabled("worker-01", false);
    List<RegistryNode> online = registry.nodes();
    registry.setEnabled("worker-01", true);
}
```

默认配置使用 JDBC。切换 Nacos 时，引入可选 SDK，导入 `easy4j.infra.registry.RegisterType`，在创建节点客户端前设置以下选项。此时 `createNodeRegistry` 的数据源参数可以传 `null`。

```java
config.setRegisterType(RegisterType.NACOS);
config.getRegistryNacos().setServerAddr("nacos.internal:8848");
config.getRegistryNacos().setGroup("ORDERS");
```

Nacos 在指定分组中按 `e4j-nodes-<业务命名空间摘要>` 发布临时节点。中心按元数据中的业务名称建立索引。停发策略位于同名服务的 `<group>_POLICY` 分组，使用稳定的节点编号关联。节点客户端独立持有生命周期，关闭时调用 `Registry.close()`。Easy4j Schedule 应用直接设置 `easy4j.schedule.register-type`，参见[双方配置](../ej-schedule/README.md#切换-worker-注册中心)。

调用方负责周期性执行 `heartbeat`，例如每 5 秒发送一次，租期取 15 秒。心跳覆盖该编号当前会话的全部服务名和元数据。框架内部创建周期任务时使用 `Easy4jThreads`，关闭时先停止心跳，再关闭注册客户端，最后由应用释放数据源。JVM 停机钩子也会尝试注销仍在运行的客户端。使用 [ej-schedule](../ej-schedule/) 时由调度模块负责这些步骤。

### 发现和治理

| 操作 | 行为 |
| --- | --- |
| `discover(name)` | 按服务名精确匹配，区分大小写。返回在线且允许分发的只读列表。无候选时返回空列表，注册中心读取失败时抛出异常。 |
| `nodes()` | 直接读取注册库，返回所有在线节点，包括暂停分发的节点，并刷新当前实例的发现缓存。 |
| `setEnabled(id, false)` | 暂停该编号下所有服务的新分发，保留正在执行的操作。策略独立持久化，心跳及同编号重启不会解除暂停。 |
| `setEnabled(id, true)` | 移除停用标识。需要有效心跳才能重新进入候选列表。 |
| `close()` | 幂等关闭，只删除本客户端会话的临时记录。再次使用需新建实例。 |

同一命名空间中每个工作节点应使用唯一且稳定的编号。重叠启动期间按相同编号的最新心跳去重。各服务器应保持时钟同步。发现缓存最长 1 秒，且不超过最近一条租约的剩余时间。本客户端提交启停操作后立即使缓存失效，其他进程在下次刷新后可见。异常终止留下的心跳到期即停止参与路由，Nacos 由 Naming 回收临时实例，JDBC 在后续查询发现过期记录时按分钟限频回收，保留额外 2 秒以兼容数据库时间精度。

## JDBC 注册库

JDBC 后端通过 `ej-db-access` 的 ORM 访问 `sys_e4j_jdbc_reg_data`。启动时先探测注册表，已有 RPC 注册库直接复用。缺表时通过 `DynamicDDL` 从 [SysE4jJdbcRegData](src/main/java/easy4j/infra/registry/jdbc/SysE4jJdbcRegData.java) 生成目标数据库的表、路径唯一约束和类型索引，无需部署建表脚本。注册中心借用专用连接执行建表，归还后再复查，允许多个实例同时首次启动。

新表保留路径唯一性，MySQL 的路径长度为 768，其余沿用 2000。支持身份列的数据库由数据库生成主键。早于 12c 的 Oracle 由客户端分配负数主键，与旧版触发器使用的正数序列隔离。

公共节点和停用策略位于 `/e4j/registry/`，与 RPC 的 `/e4j/node/` 和 `/e4j/service/` 路径隔离。命名空间及节点编号按摘要构造路径，避免数据库排序规则和特殊字符引起的碰撞。

设置 `easy4j.disabled.db.autoddl=true` 时，内置 JDBC 客户端的 `start()` 跳过初始化、探测和停机登记。此时不要安排心跳或发现任务，未启动及已关闭的客户端拒绝这些操作。

## 注册中心验证

默认单元测试使用 H2 和模拟的 Nacos Naming 服务。可将环境变量 `EASY4J_TEST_NACOS` 指向独立的 Nacos 测试实例后运行 `NacosRegistryTest`，验证真实的临时实例、跨客户端发现、策略写入、恢复与注销。该用例会在随机测试分组中写入数据，需要对应的读写权限。

真实关系库测试使用 `JdbcDatabaseRegistryTest`，分别读取 `EASY4J_TEST_MYSQL` 和 `EASY4J_TEST_POSTGRES` 前缀下的 `_URL`、`_USER`、`_PASSWORD` 环境变量。URL 使用完整 JDBC 地址。请使用独立的空测试库，账号应有建表和索引权限。首次运行验证建表及大字段读写，重复运行验证已有表复用。用例关闭后清理临时记录并恢复停发策略，保留表结构。与 Easy4j Schedule 一起联调见[真实注册中心与数据库联调](../ej-schedule/README.md#真实注册中心与数据库联调)。
