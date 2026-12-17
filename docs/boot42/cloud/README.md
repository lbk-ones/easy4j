# Cloud 与 Seata 隔离启动对照

这里保留第一阶段的上游原始 Starter 对照。第五阶段在 Easy4j 事务模块中增加了 `ej-seata-boot`，真实联调见[迁移方案](../../../SPRING_BOOT_4_MIGRATION.md)和[双服务 AT 验证](../seata-at/README.md)。本目录的原始对照不加载该适配模块。

这是独立于 Easy4j reactor 的 Maven 小项目，直接加载上游 Starter。运行环境为 JDK 17.0.19、Maven 3.9.11、PowerShell 7。命令在仓库根目录执行，先把 `JAVA_HOME` 指向 JDK 17。输出位于 `target/boot42-cloud`。默认从 Maven Central 解析，可通过 `-Settings` 指定镜像配置，依赖已缓存时可加 `-Offline`。本次 Central 连接超时后使用阿里云 Central 镜像补齐，最终以 Maven 完整类路径离线复跑下表。

每行单独运行。成功时输出 `CLOUD_PROBE_OK`，失败和预期的负例均返回非零状态。两组均显式开启 Spring Cloud 兼容校验，监听回环地址随机端口，禁止服务注册和全局事务通信。Nacos 负例保留导入检查，其余场景禁用远程配置。未验证配置刷新、真实注册发现、Feign 调用、限流或分布式回滚。

| PowerShell 命令 | 2026-12-17 实测 |
| --- | --- |
| `./docs/boot42/cloud/run.ps1 -Profile service -Boot3` | 通过，注册全局事务扫描器 |
| `./docs/boot42/cloud/run.ps1 -Profile service -Boot3 -Seata disabled` | 通过，未注册全局事务扫描器 |
| `./docs/boot42/cloud/run.ps1 -Profile service` | 失败，`config type can not be null` |
| `./docs/boot42/cloud/run.ps1 -Profile service -Seata disabled` | 失败，禁用 Seata 仍触发同一错误 |
| `./docs/boot42/cloud/run.ps1 -Profile service -Seata type` | 失败，只指定 `seata.config.type=file` 后缺少文件名，`name can't be null` |
| `./docs/boot42/cloud/run.ps1 -Profile service -Seata file` | 通过，再指定 `seata.config.file.name=file.conf` 后全局事务扫描器和 Feign 事务拦截器均已注册 |
| `./docs/boot42/cloud/run.ps1 -Profile service -Seata absent` | 通过，从类路径移除 Seata Starter，保留 Nacos、Feign、Sentinel、MVC 和 Cloud 兼容校验，未注册事务扫描器 |
| `./docs/boot42/cloud/run.ps1 -Profile service -SeataVersion 2.7.0` | 失败，单独升级 Seata 仍报 `config type can not be null` |
| `./docs/boot42/cloud/run.ps1 -Profile service -SeataVersion 2.7.0 -Seata disabled` | 失败，禁用 Seata 仍报相同错误 |
| `./docs/boot42/cloud/run.ps1 -Profile gateway` | 通过，存在 Nacos 服务发现、Feign 上下文、Sentinel 网关过滤器和 Cloud 兼容校验器 |
| `./docs/boot42/cloud/run.ps1 -Profile gateway -CheckNacosImport` | 按预期拒绝，缺少 `spring.config.import` |

## Seata 回归定位

基线为 Boot 3.5.16、Cloud 2025.0.1、Alibaba 2025.0.0.0。候选为 Boot 4.2.0、Cloud 2026.0.0、Alibaba 2025.1.0.0，实际解析 Cloud Commons、OpenFeign、Gateway 5.1.0、Nacos 3.1.1、Sentinel 1.8.9。两组 MVC 场景都使用 Seata 2.5.0。

Easy4j 的 `EjSysProperties.seataEnable` 默认为 false。禁用对照直接传 `seata.enabled=false`。启用对照按 [Easy4jSeataEnvironment](../../../ej-modules/ej-spring-cloud/ej-spring-cloud-seata/src/main/java/io/github/lbkones/seata/Easy4jSeataEnvironment.java) 和 [SeataServiceResolve](../../../ej-modules/ej-base/src/main/java/easy4j/infra/base/resolve/SeataServiceResolve.java) 选用 `seata.registry.type=file`、`default_tx_group` 和 `default` 集群。注册方式与配置来源是独立的，现有代码没有设置 `seata.config.type` 和 `seata.config.file.name`。验证只模拟这些关键参数，未引入 Easy4j 环境处理器或真实 TC。

检查 Seata 2.5.0 的 `seata-spring-autoconfigure-core` 和 `seata-spring-autoconfigure-client` 两个 JAR 的 `META-INF/spring.factories` 与字节码，两个处理器仍注册并实现旧的 `org.springframework.boot.env.EnvironmentPostProcessor`。Boot 4.2 使用[新接口和注册键](https://docs.spring.io/spring-boot/api/java/org/springframework/boot/EnvironmentPostProcessor.html)。负责填充 `StarterConstants.PROPERTY_BEAN_MAP` 的 `SeataCoreEnvironmentPostProcessor` 无法按旧键加载，但 `SeataPropertiesLoader` 仍通过 `ApplicationContextInitializer` 执行。失败日志先报告 `PropertyClass for prefix: [seata.config] should not be null`，随后在 `ConfigurationFactory` 初始化时终止。

2.7.0 对照通过 Maven 依赖管理单独覆盖 `org.apache.seata:seata-spring-boot-starter`，已确认启动类路径中的 Starter 和两项自动配置依赖都为 2.7.0。该版本两个 JAR 仍注册旧的环境处理器键。

显式文件参数只用于定位，无法证明其余默认属性、代理和事务链路兼容。无分布式事务需求的应用可先验证把 Seata 拆为可选依赖，有事务需求的应用应先验证适配新 SPI 的客户端，再回归禁用、启用和真实回滚路径。
