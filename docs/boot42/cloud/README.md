# Cloud 与 Seata 隔离启动对照

第一阶段只测上游 Starter，未加载 `ej-seata-boot`。适配结果见[迁移记录](../../../SPRING_BOOT_4_MIGRATION.md)和[双服务 AT 验证](../seata-at/README.md)。

在仓库根目录逐行运行，使用 PowerShell 7、JDK 17.0.19（`JAVA_HOME`）和 Maven 3.9.11。可传 `-Settings` 指定镜像，缓存齐全后用 `-Offline`。结果写入 `target/boot42-cloud`，成功打印 `CLOUD_PROBE_OK`，失败和负例均返回非零。

两组均启用 Cloud 兼容校验，使用随机回环端口。仅 Nacos 负例检查配置导入。未连接注册中心或 TC，未测刷新、服务调用、限流和回滚。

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

`EjSysProperties.seataEnable` 默认关闭。禁用组传 `seata.enabled=false`。启用组按 [Easy4jSeataEnvironment](../../../ej-modules/ej-spring-cloud/ej-spring-cloud-seata/src/main/java/io/github/lbkones/seata/Easy4jSeataEnvironment.java) 和 [SeataServiceResolve](../../../ej-modules/ej-base/src/main/java/easy4j/infra/base/resolve/SeataServiceResolve.java) 模拟 `seata.registry.type=file`、`default_tx_group` 和 `default` 集群。注册方式不决定 `seata.config.type` 和 `seata.config.file.name`。

Seata 2.5.0 和单独覆盖的 2.7.0 在自动配置 core、client 两个 JAR 中仍用旧键 `org.springframework.boot.env.EnvironmentPostProcessor`。Boot 4.2 使用[新接口和注册键](https://docs.spring.io/spring-boot/api/java/org/springframework/boot/EnvironmentPostProcessor.html)。`SeataCoreEnvironmentPostProcessor` 未填充 `StarterConstants.PROPERTY_BEAN_MAP`，`SeataPropertiesLoader` 仍执行，先报 `PropertyClass for prefix: [seata.config] should not be null`，再由 `ConfigurationFactory` 终止启动。

显式文件参数仅用于定位。使用分布式事务时还需验证适配层、代理和真实回滚。
