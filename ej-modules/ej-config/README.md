# ej-config 配置中心

非 SCA 应用按 Nacos 版本和接入方式选择实现。Maven 组名为 `io.github.lbk-ones`，版本与 Easy4j 一致。SCA 应用使用 Spring Cloud 的配置机制。

| 模块 | 用途 |
| --- | --- |
| `ej-config-api` | 配置中心接口 |
| `ej-config-nacos-http` | 通过 HTTP 调用 Nacos OpenAPI |
| `ej-nacos-client-2.X` | Nacos 2.x 客户端 |
| `ej-nacos-client-3.X` | Nacos 3.x 客户端 |

## 启动配置

```properties
easy4j.server-name=test-service
easy4j.nacos-url=nacos:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}
easy4j.nacos-namespace=develop
easy4j.nacos-group=dataspace-service
easy4j.data-ids=common.properties,dataspace-auth.properties
```

- `easy4j.nacos-config-url` 可单独指定配置中心，缺失字段继承[公共连接](../../docs/connections.md)。
- Data ID 以文件类型结尾，如 `.properties`、`.yml`，多项用逗号或 YAML 列表。分组按 `common.properties?group=APP_GROUP` 中的 `group` → `easy4j.nacos-config-group` → `easy4j.nacos-group` → `DEFAULT_GROUP` 选取。
- 远端 `easy4j.disabled.db.autoddl=true` 须在启动时加载，变更后重启。见[单体 Starter](../../ej-starter/ej-spring-boot-starter/README.md#关闭系统表初始化和数据库轮询)。

刷新只更新 Spring 环境。用 `Easy4j.getProperty(key)` 或 `SpringUtil.getProperty(key)` 读取最新值。独立客户端不提供 `RefreshScope`，已注入的 `@Value` 和配置 Bean 不会自动更新。
