# ej-jpa

使用 `jpa-spring-boot-starter`。Hibernate 根据 JDBC 元数据选择方言，需要指定时设置 `spring.jpa.database-platform`。

## 动态数据源与事务

开启 [ej-datasource 动态路由](../ej-datasource/readme.md) 后，在通过 Spring 代理调用的服务方法上声明 `@DataSource("report")`。JPA 事务管理器负责切换持久化上下文和 JDBC 连接。外层已有主库事务时，内层仅标注库名或同时声明默认 `@Transactional` 都会开启独立的报表库事务。主库回滚不会撤销报表库已提交的数据。同库时默认复用原事务，JPA 默认不支持嵌套保存点。

单库环境关闭或省略 `easy4j.dynamic-data-source.enabled` 即可保留原注解并统一使用主库。建议设置 `spring.jpa.open-in-view=false`，各库使用兼容的表结构和方言。双库隔离、同库混合写入及单库回滚见 [JpaRoutingTransactionTest](../../ej-starter/jpa-spring-boot-starter/src/test/java/io/github/lbkones/jpastarter/example/jpa/JpaRoutingTransactionTest.java)。

## 审计与代码生成

- 字符串主键实体继承 `BaseEntity`，自定义主键继承 `BaseEntityNoId`。`createTime`、`lastUpdateTime` 和 `delTime` 用 `LocalDateTime`，数据库按不带时区的时间戳读写。
- `JpaGen` 从应用的 `domain` 包读取实体，生成仓库、DTO、服务接口、实现和控制器。默认把日期和本地时间生成为字符串。保留原类型时设 `setGenDtoDateToString(false)`。
- `BaseDto.toNewEntity` 和 `toModifyEntity` 分别读取 `@CopyToNewEntity` 和 `@CopyToOldEntity`。空值不写入，目标可为继承字段。无法构造实体或转换值会抛出 `IllegalArgumentException`。

生成器只创建缺失的源码，升级时先向空目录生成，再核对已有代码。两种日期模式的编译与 H2 回读示例见 [JpaAuditTimeTest](../../ej-starter/jpa-spring-boot-starter/src/test/java/io/github/lbkones/jpastarter/example/audit/JpaAuditTimeTest.java)。
