# Sentinel 资源保护

SCA 使用原生 `@SentinelResource`，见 [Spring Cloud 集成](../ej-spring-cloud/readme.md#alibaba-sentinel-流控和降级)。单体应用用本模块选择规则范围。

| 启用注解 | 拦截资源 | 规则 |
| --- | --- | --- |
| `@EnableFlowDegrade` | `@FlowDegradeResource` | 按资源设置流控、降级规则 |
| `@EnableEasy4jSentinelResource` | `@SentinelResource` | 共用全局规则，配置中心更新后影响所有接口 |

Dashboard 下发的新规则会覆盖注解规则。
