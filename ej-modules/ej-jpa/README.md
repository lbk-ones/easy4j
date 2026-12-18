# ej-jpa

使用 `jpa-spring-boot-starter`。Hibernate 根据 JDBC 元数据选择方言，需要指定时设置 `spring.jpa.database-platform`。

## 审计与代码生成

- 字符串主键实体继承 `BaseEntity`，自定义主键继承 `BaseEntityNoId`。`createTime`、`lastUpdateTime` 和 `delTime` 用 `LocalDateTime`，数据库按不带时区的时间戳读写。
- `JpaGen` 从应用的 `domain` 包读取实体，生成仓库、DTO、服务接口、实现和控制器。默认把日期和本地时间生成为字符串。保留原类型时设 `setGenDtoDateToString(false)`。
- `BaseDto.toNewEntity` 和 `toModifyEntity` 分别读取 `@CopyToNewEntity` 和 `@CopyToOldEntity`。空值不写入，目标可为继承字段。无法构造实体或转换值会抛出 `IllegalArgumentException`。

生成器只创建缺失的源码，升级时先向空目录生成，再核对已有代码。两种日期模式的编译与 H2 回读示例见 [JpaAuditTimeTest](../../ej-starter/jpa-spring-boot-starter/src/test/java/io/github/lbkones/jpastarter/example/audit/JpaAuditTimeTest.java)。
