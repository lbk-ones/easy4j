# ej-registry 共享注册中心

单独使用 [Registry](src/main/java/io/github/lbkones/registry/Registry.java) 只需 `io.github.lbk-ones:ej-registry`（`ej-bom` 管理版本）。`ej-schedule → ej-rpc → ej-registry` 已包含此依赖。路径订阅和节点发现共用客户端，默认 JDBC，也支持 Nacos Naming。

| 创建入口 | 适用场景 | 谁负责关闭 |
| --- | --- | --- |
| `factory.get(config, connections)` | 同一工厂复用客户端，提供服务治理缓存。按名称操作默认使用业务命名空间 `default`，租期 15 秒 | 调用 `factory.close()` |
| `RegistryFactory.createNodeRegistry(config, dataSource, namespace, ttlMillis)` | 指定业务命名空间和租期，独立管理应用或 Worker 的生命周期 | 调用 `registry.close()` |

业务命名空间只影响心跳与发现，路径注册始终使用完整路径。原 `NodeRegistry` 调用改用 `io.github.lbkones.registry.Registry` 并重新编译，方法签名不变。

## 路径注册和订阅

每个注册库用一个工厂。应用持有 `dataSource`，在启动和关闭时管理工厂及客户端。

```java
import io.github.lbkones.registry.RegisterInfoType;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.RegistryAddress;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryFactory;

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

自定义节点值（如 `ready`）须与 RPC 心跳使用不同业务名。节点路径为 `/e4j/node/<服务名>/<地址>`，策略为 `/e4j/service/<服务名>/<地址>`。地址含端口，IPv6 主机加方括号。

- **JDBC**。独立连接用 `config.setRegistryJdbcUrl(url)` 和 `factory.get(config)`，显式地址优先。支持 `地址@用户名:密码` 或分项凭据。首次订阅或监听连接时启动轮询，默认每 10 秒批量读取。仅心跳、主动发现无需轮询。关闭时清理临时记录，保留策略。
- **Nacos**。引入 `com.alibaba.nacos:nacos-client`（本仓 3.2.2），首次 `factory.get(config)` 前按下文配置。双方使用相同命名空间和分组，重连后补拉快照。
- **切换后端**。同一工厂按后端类型复用客户端，不同工厂的策略缓存隔离。地址、分组或后端变化时先 `factory.close()`，再获取并启动客户端。`RegisterType.NONE` 跳过初始化。

## 从旧版 RPC 迁移

数据库、注册路径、Nacos 分组和元数据键沿用原协议。直接调用旧 Java 类型的应用需要更新导入并重新编译。RPC 配置键与注解使用方式见 [RPC 注册中心](../ej-rpc/readme.md#注册中心)。

| 原有入口 | 当前入口 |
| --- | --- |
| RPC 注册中心接口、事件、快照、监听器、注册异常 | 从 `io.github.lbkones.registry` 导入对应类型 |
| `RegisterType`、`RegisterInfoType`、`RetryType`、`ServiceManagement` | 从 `io.github.lbkones.registry` 导入 |
| JDBC 实现、Nacos 实现和 `NacosRegistryConfig` | 分别从 `io.github.lbkones.registry.jdbc` 和 `io.github.lbkones.registry.nacos` 导入 |
| RPC 宿主中的静态 `RegistryFactory.get()` 和 `close()` | 由 `io.github.lbkones.rpc.integrated.IntegratedFactory` 提供 `getRegistry()` 和 `closeRegistry()`，一般交给宿主管理 |
| `ServiceControl.INSTANCE` | RPC 启动后用 `IntegratedFactory.getServiceControl()`，独立客户端用 `factory.getServiceControl()` |
| RPC 的 `ServiceManagement.getServiceManagement(service, host, config)` | `IntegratedFactory.getServiceManagement(service, host, config)`，独立客户端通过 `ServiceControl.lookup(service, address)` 读取 |
| 无参 `JdbcOperate` | RPC 中用 `IntegratedFactory.getRegistryJdbc()`，独立使用时传入连接管理器或 JDBC 地址 |

## 按业务名管理节点

- [RegistryNode](src/main/java/io/github/lbkones/registry/RegistryNode.java) 是只读快照，包含节点编号、主机、端口、服务名集合、扩展指标、心跳时间和启停状态。
- [JdbcRegistry](src/main/java/io/github/lbkones/registry/jdbc/JdbcRegistry.java) 和 [NacosRegistry](src/main/java/io/github/lbkones/registry/nacos/NacosRegistry.java) 共享租约和发现逻辑。每个节点每次心跳只写一行或一个临时实例，即使发布了多个服务名。
- [JdbcRegistryStore](src/main/java/io/github/lbkones/registry/jdbc/JdbcRegistryStore.java) 封装建表、路径批量查询、写入和临时记录回收。[ej-rpc](../ej-rpc/readme.md#注册中心) 和业务节点客户端共用这层存储。

### 最小调用

双方各自持有长生命周期客户端，共用注册后端、命名空间和租期。先监听，再发布其他进程可达的地址。

```java
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryFactory;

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

Nacos 模式下，创建节点客户端前设置以下参数，`createNodeRegistry` 可传 `null` 数据源。

```java
config.setRegisterType(RegisterType.NACOS);
config.getRegistryNacos().setServerAddr("nacos.internal:8848");
config.getRegistryNacos().setGroup("ORDERS");
```

Nacos 临时实例以 `e4j-nodes-<业务命名空间摘要>` 发布，按元数据业务名索引。停发策略以节点编号关联，使用 `<group>_POLICY` 分组。

定期调用 `heartbeat`（例如租期 15 秒、每 5 秒一次），覆盖当前会话的全部服务名和元数据。框架任务用 `Easy4jThreads`。关闭顺序为停止心跳、`Registry.close()`、释放数据源。JVM 停机钩子也会尝试注销。[ej-schedule](../ej-schedule/README.md#切换-worker-注册中心) 自动管理这些步骤，用 `easy4j.schedule.register-type` 切换后端。

### 发现和治理

| 操作 | 行为 |
| --- | --- |
| `discover(name)` | 按服务名精确匹配，区分大小写。返回在线且允许分发的只读列表。无候选时返回空列表，注册中心读取失败时抛出异常。 |
| `nodes()` | 直接读取注册库，返回所有在线节点，包括暂停分发的节点，并刷新当前实例的发现缓存。 |
| `setEnabled(id, false)` | 暂停该编号下所有服务的新分发，保留正在执行的操作。策略独立持久化，心跳及同编号重启不会解除暂停。 |
| `setEnabled(id, true)` | 移除停用标识。需要有效心跳才能重新进入候选列表。 |
| `close()` | 幂等关闭，只删除本客户端会话的临时记录。再次使用需新建实例。 |

同一命名空间用唯一稳定编号并同步各机时钟，重叠启动取最新心跳。缓存最多 1 秒且不超过最近租约剩余时间，启停后本地立即失效，跨进程下次刷新生效。租约过期即摘除。Nacos 由 Naming 回收，JDBC 查询时按分钟限频回收，额外保留 2 秒兼容时间精度。

## JDBC 注册库

JDBC 后端通过 `ej-db-access` 的 ORM 访问 `sys_e4j_jdbc_reg_data`。启动时先探测注册表，已有 RPC 注册库直接复用。缺表时通过 `DynamicDDL` 从 [SysE4jJdbcRegData](src/main/java/io/github/lbkones/registry/jdbc/SysE4jJdbcRegData.java) 生成目标数据库的表、路径唯一约束和类型索引，无需部署建表脚本。注册中心借用专用连接执行建表，归还后再复查，允许多个实例同时首次启动。

新表保留路径唯一性，MySQL 的路径长度为 768，其余沿用 2000。支持身份列的数据库由数据库生成主键。早于 12c 的 Oracle 由客户端分配负数主键，与旧版触发器使用的正数序列隔离。

公共节点和停用策略位于 `/e4j/registry/`，与 RPC 的 `/e4j/node/` 和 `/e4j/service/` 路径隔离。命名空间及节点编号按摘要构造路径，避免数据库排序规则和特殊字符引起的碰撞。

设置 `easy4j.disabled.db.autoddl=true` 时，内置 JDBC 客户端的 `start()` 跳过初始化、探测和停机登记。此时不要安排心跳或发现任务，未启动及已关闭的客户端拒绝这些操作。

## 注册中心验证

默认测试用 H2 和模拟的 Nacos Naming。真实联调使用独立环境，另见[调度联调](../ej-schedule/README.md#真实注册中心与数据库联调)。

- `NacosRegistryTest` 读取 `EASY4J_TEST_NACOS`，需能读写随机测试分组。验证临时实例、跨客户端发现、停发恢复和注销。
- `JdbcDatabaseRegistryTest` 读取 `EASY4J_TEST_MYSQL` 或 `EASY4J_TEST_POSTGRES` 加 `_URL`、`_USER`、`_PASSWORD`。提供完整 JDBC 地址及空库建表、索引权限。首次验证建表和大字段，重跑验证复用。结束时清理临时记录、恢复策略、保留表结构。
