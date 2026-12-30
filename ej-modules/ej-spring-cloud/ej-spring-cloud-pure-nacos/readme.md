# 独立 Nacos 配置客户端

Java 8 + Spring Boot 2.6.4 应用可以直接使用下列依赖。该模块不依赖 `ej-pure`，Spring Boot 和 Spring Cloud 版本由宿主管理。主类添加 `io.github.lbkones.scpurenacos.EnableNacosConfigCenter`，按[接入示例](../readme.md#独立-nacos-配置客户端)配置地址、凭据和 Data ID。需要 `@RefreshScope` 时，由应用提供匹配的 `spring-cloud-context` 和刷新作用域。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-spring-cloud-pure-nacos</artifactId>
    <version>3.0.4</version>
</dependency>
```

Boot 2、3 通过环境准备事件接入，Boot 4 在 Config Data 加载后执行环境处理器。两条入口互斥，无需自行注册。远程属性源追加到已有配置之后。Java 8 兼容范围仅限独立模块，Easy4j 3.0.4 的完整 Starter 仍以 Java 17 和 Boot 4.2 为基线。

启用 Spring Cloud bootstrap 时，保留原有的 `bootstrap.yml` 和 `spring.cloud.nacos.config.enabled` 开关。启动时模块跳过临时父容器，在主应用挂载父上下文后读取连接参数、加载配置并订阅。推送直接更新主环境，主容器关闭时释放连接。无需按配置文件名切换开关，也无需在 `application.yml` 中重复导入 `bootstrap.yml`。依赖此时机的应用应将日志初始化等更早阶段所需的参数放在本地。

## 连接 Nacos Server 2.x

Java 8 + Spring Boot 2.6.4 连接 **Nacos Server 2.2.3 默认空间** 时，直接使用上面的模块依赖和随模块传递的 Nacos Client 3.2.2。无需单独指定客户端版本，也无需迁移服务端配置。`spring.cloud.nacos.config.namespace` 可以省略或填写 `public`。自定义空间填写命名空间 ID。

在 Spring Cloud Context 3.1.1 下实测了主配置和共享 YAML 的加载、分别推送变更，以及删除共享配置后刷新作用域中的值回退到默认值。

| Nacos Server | 命名空间 | 客户端 3.2.2 的处理方式 |
| --- | --- | --- |
| 2.2.3、2.3.2、2.4.3 | 默认空间 | 首次未命中后，自动按空租户读取并订阅 |
| 2.2.3、2.3.2 | 自定义空间 | 使用指定的命名空间 ID |
| 2.5.2 | 默认空间 | 沿用 SDK 的 `public` |

模块在首次加载时优先使用标准客户端。仅当实际空间是 `public`、连接正常且所有 Data ID 都未找到时，才关闭初始连接，改用空租户重试一次。任意配置已命中、已存在空内容、鉴权被拒或使用自定义空间时，均不切换。后续查询和订阅复用选中的连接。首次加载失败由 Spring 报告启动异常，应用关闭时释放连接和订阅。

旧服务端的空租户适配使用了 Nacos Client 3.2.2 的 `ClientWorker`、配置过滤器和服务列表管理器。升级客户端时需复测旧版服务端的读取和推送。

## 发布配置后并发启动

Nacos Server 3.2.2 冷启动时，管理端可能已确认发布，应用通过 gRPC 查询同一份配置却仍收到 `not-found`。可按命名空间、分组和 Data ID 对照服务端 `config-trace.log` 中的 `persist|pub`、`pull|not-found` 和 `dump|ok`。若需要在部署前确认指定版本已生效，可用客户端接口 `GET /nacos/v3/client/cs/config` 核对内容。

模块首次启动时按原有规则选择默认空间或自定义空间。首读全部命中时不会增加请求或等待。对返回 `null` 的配置，模块保留其在属性源中的顺序，按原刷新开关注册监听，再在选定的连接上错开补读。主配置和共享配置共用一个补读窗口，默认 **15 秒**。单次读取最多等待 5 秒，已读到的配置不会重复查询。刷新关闭时仍可补读。空文本和拒绝访问不触发补读。

只使用共享配置的应用可以在本地 `application.properties` 中关闭启动补读，避免等待不存在的主配置。

```properties
spring.cloud.nacos.config.startup-retry-timeout=0
```

`startup-retry-timeout` 是 `ej-spring-cloud-pure-nacos` 的启动参数，由模块在首次远程查询之前从本地读取。设为 `0` 只跳过补读和等待，保留首次查询、旧版默认空间适配和已开启的监听。也可填写 `3s`、`500ms` 等时长，纯数字按毫秒解析，负值会导致启动失败。

启动日志中的 `Nacos 启动补读参数` 显示实际生效的毫秒数。首读未命中时，按 `分组@Data ID` 查看是否跳过补读以及是否已注册监听。开始补读后，结果日志中的耗时从整批补读开始计时，不包含首次查询、客户端连接和旧版默认空间适配的时间。

窗口结束后，若有可用配置，应用沿用已加载的值启动。开启监听的缺失项在后续发布时仍能更新，使用 `@RefreshScope` 的 Bean 可重新绑定。若所有配置均不可用，启动失败并释放客户端。需要在启动时就使用主配置的应用，应在发布流程中确认主配置对客户端可见，或在应用中校验必填属性。

## Spring Boot 兼容验证

以下组合使用同一个模块 JAR 和 Nacos Client 3.2.2，连接 Nacos Server 3.2.2 验证了主配置、共享 YAML、配置推送和刷新作用域。

| 宿主 JDK | Spring Boot | Spring Cloud Context |
| --- | --- | --- |
| 8 | 2.6.4、2.7.18 | 3.1.1 |
| 17 | 3.2.5 | 4.1.4 |
| 17 | 3.5.16 | 4.3.1 |
| 17 | 4.0.0 | 5.0.0 |
| 17 | 4.2.0 | 5.1.0 |

在仓库根目录用 JDK 17 构建，以便编译 Boot 4 专用入口。本模块通过 `--release 8` 限制 JDK API 和字节码版本。下游仅需使用已构建的 JAR。

```shell
mvn -pl :ej-spring-cloud-pure-nacos -am install
```

将 `JAVA_HOME` 切换到 JDK 8，用 `mvn -version` 确认 Maven 的运行环境。在同一仓库执行[独立宿主测试](src/it/pom.xml)，默认使用 Boot 2.6.4 和 Spring Cloud Context 3.1.1。测试替换远程客户端，无需启动 Nacos。

```shell
mvn -f ej-modules/ej-spring-cloud/ej-spring-cloud-pure-nacos/src/it/pom.xml clean test
```

如需用真实 Nacos Server 2.2.3 复测默认空间，在测试实例的默认空间、`DEFAULT_GROUP` 下发布 `easy4j-nacos-it.properties`，内容为 `probe.legacy=loaded`。设置环境变量 `NACOS_IT_ADDR`、`NACOS_IT_USERNAME`、`NACOS_IT_PASSWORD` 后，用 JDK 8 运行以下命令。该测试只读取配置，在一个 JVM 内连续启动和关闭两次应用。

```shell
mvn -f ej-modules/ej-spring-cloud/ej-spring-cloud-pure-nacos/src/it/pom.xml "-Dtest=LegacyDefaultNamespaceIT" clean test
```

如需回归已经锁定旧客户端 2.5.2 的宿主，可使用以下测试配置。连接旧服务端无需启用它。

```shell
mvn -f ej-modules/ej-spring-cloud/ej-spring-cloud-pure-nacos/src/it/pom.xml -Pnacos-client-2 clean test
```

验证 Boot 3、4 时切回 JDK 17，按表传入对应版本。

```shell
mvn -f ej-modules/ej-spring-cloud/ej-spring-cloud-pure-nacos/src/it/pom.xml "-Dboot.version=3.5.16" "-Dcloud.context.version=4.3.1" clean test
```
