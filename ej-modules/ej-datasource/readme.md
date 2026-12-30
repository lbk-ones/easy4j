# ej-datasource

本模块为 Easy4j 应用配置主库、动态连接池和本地事务。以下示例对应本仓 Easy4j 3.0.5、Java 17 和 Spring Boot 4.2。

同一套业务代码可以部署到双库测试环境和单库生产环境。通过启动配置 `easy4j.dynamic-data-source.enabled` 选择模式，业务方法上的 `@DataSource("report")` 可以保留。

| 环境 | 开关和连接配置 | 调用报表方法时的行为 |
| --- | --- | --- |
| 测试环境，两个库 | `true`，配置主库和 `report` | 切到报表库。若误写成 `reprot`，进入业务前抛出包含库名的 `IllegalStateException` |
| 生产环境，一个库 | `false` 或省略开关，只配置主库 | 忽略所有 `@DataSource`，不校验库名。默认 `REQUIRED` 加入主库事务，外层回滚时一起回滚 |

单库环境可在 `application-prod.properties` 中显式设置 `easy4j.dynamic-data-source.enabled=false`，覆盖公共配置中的 `true`。此时没有路由通知，单独的 `@DataSource` 不会开启事务，显式声明的 `@Transactional` 仍按 Spring 原有规则执行。

## 配置两个数据库

使用 [Easy4j 标准 Starter](../../ej-starter/ej-spring-boot-starter/README.md) 的项目已引入 `io.github.lbk-ones:ej-datasource`。按模块接入时，确认应用还引入了目标数据库的 JDBC 驱动。下面的演示使用 [ej-db-access](../ej-db-access/readme.md) 和 `com.h2database:h2`，无需准备业务表。

在 `application.yml` 中配置两个独立的 H2 内存库。连接串末尾的 `@sa:` 表示用户名为 `sa`、密码为空，仅用于本地演示。

```yaml
easy4j:
  data-source-url: "jdbc:h2:mem:main@sa:"
  druid-enable: false
  dynamic-data-source:
    enabled: true
    datasource:
      report:
        url: "jdbc:h2:mem:report@sa:"
        max-active: 4
        min-idle: 1
        max-wait: 5000
```

- `easy4j.dynamic-data-source.enabled` 默认关闭。开启后，框架将主库作为默认目标，将 `datasource` 下的每个有效条目注册为独立连接池，并将路由数据源设为 Spring 首选数据源。
- 主库也可以使用 `spring.datasource.url`、`username` 和 `password`。动态库可以在各自的 `url` 旁配置 `username`、`password`、`driver-class-name`，非空凭据分项优先于连接串中的值。生产凭据通过环境变量或配置中心注入。
- `easy4j.druid-enable` 默认开启，示例关闭后主库和动态库统一使用 HikariCP。`max-active`、`min-idle`、`max-wait` 分别控制单个动态库的最大连接数、最小空闲连接数和借连接等待时间（毫秒）。`initial-size` 仅用于 Druid。详见[连接串和连接池配置](../../docs/connections.md#数据库方言与连接池选择)。
- 路由表在应用启动时构建。缺少必要连接信息的条目会被跳过，显式空密码可用上面的简写。动态库在首次借连接时初始化，应用关闭时由路由数据源释放，主库由容器释放。修改连接池或路由配置后重启应用。

## 如何选择数据库

开启动态路由后，在 Spring 管理的类或公开方法上使用 `io.github.lbkones.datasource.dynamic.DataSource`。方法级声明优先于类级声明，嵌套调用结束后恢复外层路由。

| 调用方式 | 选择结果 |
| --- | --- |
| 类和方法都没有 `@DataSource` | 沿用当前路由，没有外层路由时使用主库 |
| `@DataSource`、`@DataSource("")` | 明确选择主库，可覆盖类级或外层的报表库路由 |
| `@DataSource("report")` | 使用上面注册的报表库 |
| `@DataSource("reprot")`、`@DataSource("report ")`、`@DataSource(" ")` | 名称不匹配，抛出 `IllegalStateException` |
| 指定的配置条目因连接参数不完整而被跳过 | 与未知库名一样抛出 `IllegalStateException` |

名称区分大小写，不会自动去掉空格。`DataSourceContextHolder.DEFAULT_KEY`（`$easy4j_default`）是主库保留标识，不能用来注册动态库。

**升级旧代码时**，将过去用 `@DataSource("unknown")` 等未配置名称切回主库的写法改为 `@DataSource`。想沿用调用方的库时，确认方法和所属类都没有切库注解。

## 验证主库、报表库和路由恢复

将两个类分别放在应用扫描范围内。示例使用 Lombok 生成构造器，通过 H2 的 `DATABASE()` 查询实际连接的库名。

`DatabaseNames.java`

```java
package com.example.orders;

import io.github.lbkones.datasource.dynamic.DataSource;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 通过应用注入的 ORM 查询当前 H2 数据库，连接由框架管理。
 */
@Service
@RequiredArgsConstructor
public class DatabaseNames {

    private final IDBAccess database;

    /**
     * 沿用调用方的路由读取数据库名称。
     *
     * @return 当前 JDBC 连接对应的 H2 库名
     */
    public String current() {
        return database.queryMapListBySql("SELECT DATABASE() AS DB_NAME", false)
                .get(0).get("DB_NAME").toString();
    }

    /**
     * 通过代理进入报表库的只读事务。
     *
     * @return 报表库名称
     */
    @DataSource("report")
    @Transactional(readOnly = true, timeout = 15)
    public String report() {
        return current();
    }
}
```

`RouteCheck.java`

```java
package com.example.orders;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 在主库事务中通过另一个 Spring 服务验证跨库访问和原事务恢复。
 */
@Service
@RequiredArgsConstructor
public class RouteCheck {

    private final DatabaseNames names;

    /**
     * 在没有外层路由时调用，依次读取切库前、报表事务内和切库后的库名。
     *
     * @return 当前示例配置下依次为 MAIN、REPORT、MAIN
     */
    @Transactional
    public List<String> read() {
        return List.of(names.current(), names.report(), names.current());
    }
}
```

通过 Spring 注入 `RouteCheck` 并调用 `read()`，预期得到 `[MAIN, REPORT, MAIN]`。将 `easy4j.dynamic-data-source.enabled` 设为 `false` 后重启，同一方法返回 `[MAIN, MAIN, MAIN]`。

必须让触发切库的调用经过 Spring 代理。同类中直接调用 `this.report()` 会绕过切库和事务通知。示例中的 `report()` 已经完成切库，内部调用无注解的 `current()` 只读取当前库。

## MyBatis、MyBatis-Plus 和 JPA

通过 Spring 代理调用服务方法，让各持久层使用同一个首选路由数据源和同一个本地事务管理器。直接连接物理池、自行打开的会话或另行配置的事务管理器不在下表的验证范围内。

| 持久层 | 接入方式与切库行为 |
| --- | --- |
| MyBatis | 使用 MyBatis-Spring 的 `SqlSessionFactoryBean` 和 `SqlSessionTemplate`。支持服务方法和 Mapper 方法上的 `@DataSource` |
| MyBatis-Plus | 使用 Easy4j 自动装配的会话工厂。支持服务层路由，也可在 Mapper 接口上声明库名，继承的 `BaseMapper` 方法同样生效 |
| Spring Data JPA / Hibernate | 支持在服务方法或 Repository 查询方法上声明库名。应用装配 `EntityManagerFactory` 后使用 JPA 事务管理器。跨库挂起外层 `EntityManager` 和 JDBC 连接，避免同一主键命中另一个库的一级缓存。同库时 Hibernate、Easy4j ORM 和 MyBatis-Plus 可共用事务连接 |

JPA 建议沿用初始化器的 `spring.jpa.open-in-view=false`，在服务事务内完成实体读写。切库不会替换会话工厂、实体映射或 SQL 方言，目标库需要兼容这些设置。JPA 写入需要事务，入口没有外层事务时应在写服务上声明 `@Transactional`。

双库提交、回滚和单库部署的完整用例见 [MyBatis 与 MyBatis-Plus 测试](../ej-mybatisplus/src/test/java/io/github/lbkones/mybatisplus/MybatisRoutingTransactionTest.java) 和 [JPA Starter 测试](../../ej-starter/jpa-spring-boot-starter/src/test/java/io/github/lbkones/jpastarter/example/jpa/JpaRoutingTransactionTest.java)。

## 事务传播

下表假设外层已开启事务，内层方法通过代理使用 `@DataSource`，且应用使用本模块自动装配的本地事务管理器和同一个路由数据源。同库指路由最终选中了同一个连接池实例，两个独立的池即使 URL 相同也按跨库处理。

| 内层声明 | 同库 | 跨库 |
| --- | --- | --- |
| 仅 `@DataSource` | 复用外层事务 | 挂起外层，自动开启独立事务 |
| `REQUIRED`，即 `@Transactional` 默认值 | 加入外层事务 | 挂起外层，按内层原有事务属性开启独立事务 |
| `REQUIRES_NEW` | 独立事务 | 独立事务，只开启一次 |
| `SUPPORTS` | 加入外层事务 | 挂起外层，在目标库非事务执行 |
| `NOT_SUPPORTED` | 挂起外层，非事务执行 | 挂起外层，在目标库非事务执行 |
| `MANDATORY` | 加入外层事务 | 无法加入其他库的事务，拒绝执行 |
| `NESTED` | JDBC 可用同一连接的保存点，JPA 管理器默认不支持嵌套事务 | 无法跨库创建保存点，拒绝执行 |
| `NEVER` | 拒绝执行 | 拒绝执行 |

拒绝执行时会在进入业务方法前抛出 `IllegalTransactionStateException`。没有外层事务时，单独的 `@DataSource` 只切库，`@Transactional` 按 Spring 原有传播规则执行。

**跨库事务独立提交和回滚。** 例如报表写入成功后，主库订单保存失败，主库回滚无法撤销已经提交的报表记录。内层异常继续抛出外层方法时，外层按自己的回滚规则处理。单独使用 `@DataSource` 自动开启的事务默认遇到 `RuntimeException` 或 `Error` 回滚。受检异常也需要回滚时，可使用 `@Transactional(rollbackFor = Exception.class)`。

**切库只比较目标库和当前事务使用的库，不会查找已挂起的事务。** 例如主库 A → 报表库 B → 主库 A，切回 A 时当前事务在 B 上。最内层只加 `@DataSource` 或同时加默认传播方式为 `REQUIRED` 的 `@Transactional`，都会挂起 B 并在 A 上开启新事务。最内层独立提交后，最外层主库事务回滚也不会撤销这次写入。

外层事务挂起期间仍占用原连接。这条调用链同时需要两条主库连接和一条报表库连接，配置连接池容量和等待时间时应考虑并发和嵌套深度。

## 执行顺序与排查

1. [注解拦截器](src/main/java/io/github/lbkones/datasource/dynamic/DynamicDataSourceAnnotationInterceptor.java) 在 Spring 事务通知之前解析库名。[路由数据源](src/main/java/io/github/lbkones/datasource/dynamic/DynamicDataSource.java) 根据已注册的连接池校验目标。即使方法不执行 SQL，未知名称也会立即失败，外层连接和标识保持不变。
2. [事务路由逻辑](src/main/java/io/github/lbkones/datasource/dynamic/RoutingTransactionSupport.java) 比较外层事务对应的池和目标池。跨库时先由 [JDBC 管理器](src/main/java/io/github/lbkones/datasource/dynamic/DynamicDataSourceTransactionManager.java) 或 [JPA 管理器](src/main/java/io/github/lbkones/datasource/dynamic/DynamicJpaTransactionManager.java) 挂起外层资源，再切换线程标识。声明式事务仍由 Spring 使用原有的隔离级别、只读、超时及回滚规则。无实际事务但已绑定连接的同步回调也需要隔离。
3. 内层正常返回、抛出异常或创建事务失败后，先恢复原路由，再恢复外层连接和同步回调。外部手工绑定的连接无法挂起时，框架拒绝跨库调用，连接仍由原持有者释放。

若看到 `IllegalStateException`，先查异常中的库名、动态开关和该库的连接参数。已注册但连接失败时应检查驱动、连接池状态和数据库可用性。直接调用 `DynamicDataSource.getConnection()` 遇到未知标识也会失败。业务代码通过注解切库，手工修改线程标识无法替换 Spring 已经绑定的事务连接。

在仓库根目录运行以下命令，使用 Druid、HikariCP 和两套 H2 内存库验证连接池、路由和事务。Windows 可将命令写在一行运行。

```shell
mvn -pl :ej-datasource,:ej-mybatisplus,:jpa-spring-boot-starter -am test "-Dtest=DataSourceSwitchTest,RoutingTransactionTest,RoutingPropagationTest,MybatisRoutingTransactionTest,JpaRoutingTransactionTest,SharedTransactionTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```
