# ej-db-access

JDBC ORM 提供实体映射、SQL 构造、方言与事务连接。常用入口有 `IDBAccess`、`DBAccess.of(...)` 和按需扫描的 Mapper。

## 最小接入

引入含 `io.github.lbkones.dbaccess.orm.mapper` 的 `io.github.lbk-ones:ej-db-access` 和 JDBC 驱动。配置 Spring 数据源后自动提供 `IDBAccess`，无需 XML 或 MyBatis。

以[订单实体](../../.agents/skills/easy4j/references/database.md)为例。以下类型分文件放在同一 Mapper 包。

```java
import io.github.lbkones.dbaccess.orm.mapper.OrmMapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * 以订单接口定位扫描包，同时扫描其子包。
 */
@Configuration(proxyBeanMethods = false)
@OrmMapperScan(basePackageClasses = PurchaseOrderMapper.class)
public class OrderDatabaseConfiguration {
}
```

```java
import io.github.lbkones.dbaccess.orm.IDBAccessBase;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.dbaccess.orm.mapper.OrmQuery;
import java.util.List;

/**
 * 订单表的类型化入口。单表约束由 ORM 构造，原生投影自行指定查询范围。
 */
public interface PurchaseOrderMapper extends IDBAccessBase<PurchaseOrder> {
    /**
     * 沿用实体映射和已启用的单表插件查询指定客户的订单。
     *
     * @param customerId 客户编号
     * @return 按主键排序的订单列表
     */
    default List<PurchaseOrder> byCustomer(long customerId) {
        return query(WhereBuild.get().eq("customer_id", customerId).asc("id"));
    }

    /**
     * 用固定 SQL 查询本例不分租户的订单表。
     *
     * @param customerId 客户编号
     * @param status 订单状态
     * @return 匹配的订单列表
     */
    @OrmQuery("select id, customer_id, order_status from purchase_order "
            + "where customer_id = ? and order_status = ? order by id")
    List<PurchaseOrder> byStatus(long customerId, String status);
}
```

构造器注入 `PurchaseOrderMapper` 后，可调用 `queryByPrimaryKey(12L)`、`byCustomer(7L)`、`byStatus(7L, "PAID")`、`save(order)`、`updateById(order, true)`。默认 ORM 加入当前 Spring 事务。用 `@Transactional` 包围原子操作，事务管理器与 Mapper 必须使用同一数据源。

### 动态切库

启用 [ej-datasource 动态路由](../ej-datasource/readme.md) 并配置独立报表库后，主库事务可以通过 Spring 代理调用标有 `@DataSource("report")` 的报表服务。内层只加切库注解，或同时使用默认的 `@Transactional`（`REQUIRED`），框架都会自动挂起主库事务并在报表库开启独立事务。内层声明的超时、只读及回滚规则仍生效。报表库已提交的写入不会随主库回滚。

方法和类都未标注 `@DataSource` 时，沿用外层路由，没有外层路由时使用主库。`@DataSource`、`@DataSource("")` 和保留标识 `DataSourceContextHolder.DEFAULT_KEY` 均选择主库。

动态路由开启时，其他标识须与已注册的动态库名精确匹配。库名未知或对应配置被跳过时，指定该动态库的注解会在业务方法执行前触发 `IllegalStateException`。纯空格也按未知标识处理。直接调用 `DynamicDataSource.getConnection()` 遇到未知标识也会抛出该异常。

单库部署可显式设置 `easy4j.dynamic-data-source.enabled=false` 或省略开关。此时忽略 `@DataSource` 及库名，原有报表方法直接使用主库，默认 `REQUIRED` 随外层主库事务一起提交或回滚。

同库调用或没有外层事务时，`@Transactional` 遵循 Spring 传播规则，`@DataSource` 本身不会开启新事务。其他跨库传播方式的行为与限制见[动态数据源与事务传播](../../.agents/skills/easy4j/references/database.md#动态数据源与事务传播)。

### 通用业务服务

业务接口继承 [IService<T>](src/main/java/io/github/lbkones/dbaccess/orm/base/IService.java)，`@Service` 实现继承 [ServiceImpl<M, T>](src/main/java/io/github/lbkones/dbaccess/orm/base/ServiceImpl.java)。构造器调用 `super(mapper)`，用 `baseMapper` 执行自定义查询。无需扫描服务基类。

单条 `save` 返回可回填主键的实体，`updateById` 默认忽略空属性，更新、删除和批量写入返回影响行数。批量写入经 Spring 事务代理调用，按需在业务入口指定事务管理器。常用接口见[服务方法对照](../../.agents/skills/easy4j/references/database.md#通用业务服务)，完整业务示例见[订单增删改查](../../.agents/skills/easy4j/references/application.md#业务接口与实现)。

### 扫描和方法扩展

- `@OrmMapperScan` 扫描当前包及子包，也可指定包名或 `basePackageClasses`。Bean 名按接口简单类名生成，如 `purchaseOrderMapper`，重名报错。
- 扫描器跳过泛型父接口 `BusinessMapper<T> extends IDBAccessBase<T>`，从具体子接口解析实体。组合查询优先用 `default` 方法。
- 多数据源按包拆配置类。用 `OrmFactory.getInternal(source, config -> config.setInTransaction(true))` 创建各库的 `IDBAccess`，自行配置插件。`@OrmMapperScan(value = "com.example.audit", dbAccessRef = "auditAccess")` 指定实例，默认按类型和 `@Primary` 选择。
- `@OrmQuery` 支持位置或命名参数，返回实体、首列标量、`List` 或 `Optional`。单条查无记录返回 `null`，选包装类型或 `Optional`。禁止拼接用户输入。原生 SQL 和联表须显式限定各表的租户与逻辑删除条件。
- 创建代理时依次绑定内置 CRUD、默认方法、按 Spring 排序的 `OrmMethodResolver`、`@OrmQuery`。解析器不支持时返回 `null`，全部未匹配则拒绝创建代理。处理器并发复用，执行时再取连接、参数和用户状态。

为父接口的 `String entityName()` 注册解析器。可用 `method.getAnnotation(...)` 识别注解，使用 `access` 操作对应库。

```java
/**
 * 注册方法解析器。示例方法只读取实体类型，不会访问数据库。
 *
 * @return 可供多个 Mapper 共用的无状态扩展
 */
@org.springframework.context.annotation.Bean
public io.github.lbkones.dbaccess.orm.mapper.OrmMethodResolver entityNameResolver() {
    return (mapper, entity, method, access) -> {
        if (!method.getName().equals("entityName") || method.getParameterCount() != 0
                || method.getReturnType() != String.class) {
            return null;
        }
        return (proxy, called, args) -> entity.getSimpleName();
    };
}
```

## SQL 构造与命名参数

[SQL](src/main/java/io/github/lbkones/dbaccess/jdbc/SQL.java) 离线构造增删改查，每次操作独享实例。[DDL](src/main/java/io/github/lbkones/dbaccess/jdbc/DDL.java) 渲染建表模板和方言约束，应用通过 `DynamicDDL` 自动建表。

用 `IDBAccess access` 按订单编号查询 PostgreSQL 第二页。表名、列名和排序由应用控制，值交给 JDBC 绑定。

```java
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.PageDialect;
import io.github.lbkones.dbaccess.jdbc.SQL;
import java.util.List;
import java.util.Map;

SQL orders = new SQL()
        .SELECT("id", "customer_id", "order_status")
        .FROM("purchase_order")
        .WHERE("customer_id = :customerId", "order_status in (:statuses)")
        .ORDER_BY("id");
String sql = orders.page(PageDialect.of(DbType.POSTGRE_SQL), new Page<>(2, 20));
var rows = access.query(sql, PurchaseOrder.class,
        Map.of("customerId", 7L, "statuses", List.of("PAID", "SHIPPED")));
```

### 参数与分页边界

- `query`、`queryOne`、`queryMapListBySql`、`sql`、`setSql` 每段可选位置参数或一个命名 Map。混用、缺键或传空集合抛 `AccessException`。允许 `null`，Map 须支持空值。集合与数组展开，`byte[]` 按单值绑定。
- 名称可重复，引号、注释与 PostgreSQL `::` 不占参数。缓存至多 256 条模板，不缓存实参。`last` 和脚本只接受可信 SQL，不支持命名绑定。
- 组合多个条件时，`sql("a = :a or b = :b", params).eq("id", id)` 会先给原生条件加括号，确保两个分支都受主键约束。`setIncrBy`、`setDecrBy` 的数值通过 JDBC 参数传递，顺序与 SET 子句一致。
- `@OrmQuery` 接受单个 Map、`@OrmParam("customerId")` 或 `-parameters` 编译保留的名称，注解优先。首列支持基础类型及包装类、字符串、数值、枚举和字节数组。见 [Mapper 测试](src/test/java/io/github/lbkones/dbaccess/orm/OrmNamedSqlTest.java)。
- `PageDialect.of(DbType)` 与 `PageDialect.of(String)` 支持离线分页。H2 用 OFFSET FETCH，Db2 按 11+ 处理。SQL Server 缺少排序时按 id 降序，带参数的排序需 2012+。手工分页只取数，总数用 `queryPage` 或 `queryPageJoin`。
- `queryOne` 和 `exists` 会限制驱动最多返回一行。`exists` 查询常量 1，分组分页按分组数量统计。联表渲染保留原始表项，包装器和条件仍由单次请求独占。
- 普通 `in` 传空集合时不会匹配记录，`notIn` 的空集合会被拒绝，避免删除或更新意外扩大范围。批量写入按首行校验各行列名，JDBC 批处理还要求占位符一致。

## 插件

内置插件按配置开启。没有租户上下文的应用可先只启用写保护、分页限制和超时。

```properties
easy4j.orm.plugins=blockAttackPlugin,pageLimitPlugin,queryTimeoutPlugin
easy4j.orm.max-page-size=1000
easy4j.orm.query-timeout-seconds=30
```

启用租户、逻辑删除和版本检查时替换配置。字段注解位于 `io.github.lbkones.dbaccess.orm.plugin`。提供 `IObtainTenantId` Bean 从请求或任务取租户，禁止在单例插件保存租户。

```properties
easy4j.orm.plugins=tenantIdPlugin,logicDeletePlugin,versionLockPlugin,blockAttackPlugin,pageLimitPlugin,queryTimeoutPlugin
easy4j.orm.global-tenant-id-name=tenant_id
easy4j.orm.max-page-size=500
easy4j.orm.query-timeout-seconds=15
```

| 插件名 | 行为与边界 |
| --- | --- |
| `tenantIdPlugin` | 识别 `@TenantId` 或配置的租户列，插入时填充、校验租户，单表读写附加租户条件。拒绝缺失租户、变更租户列、租户表上的 `setSql` 和清表操作。共享表可配置 `ignore-tenant-id-tables`、`ignore-tenant-id-table-prefix`。 |
| `logicDeletePlugin` | `@LogicDelete(isNumber = true)` 默认使用数字 0 和 1。将实体删除转成更新，单表查询和更新排除已删除记录。不能代替物理清表保护。 |
| `versionLockPlugin` | 实体更新带非空数字 `@Version` 时追加旧版本条件，并写入版本加一。检查更新行数，返回 0 表示未匹配，可重新读取再决定是否重试。构造器更新需要自己指定版本条件和赋值。 |
| `blockAttackPlugin` | 阻止缺少显式业务条件的实体更新、删除和清表。自动附加的租户、逻辑删除条件不能代替业务条件。校验过的批量主键操作允许执行。不会分析任意 SQL 片段的含义。 |
| `pageLimitPlugin` | 拒绝不在 1 到 `max-page-size` 范围内的分页请求，默认上限 1000。普通列表查询不受此限制。 |
| `queryTimeoutPlugin` | 设置 JDBC 语句超时，默认 30 秒，使用事务剩余时间和配置值中的较小值。实际取消行为取决于 JDBC 驱动。 |

### 语句指标

[OrmMetricsPlugin](src/main/java/io/github/lbkones/dbaccess/orm/plugin/impl/OrmMetricsPlugin.java) 默认关闭。Spring 应用将插件注册为 Bean，并在已有 `easy4j.orm.plugins` 中追加 `ormMetricsPlugin`。独立实例可按下面的方式接入。

```java
import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.plugin.impl.OrmMetricsPlugin;

var metrics = new OrmMetricsPlugin();
var access = OrmFactory.getInternal(dataSource, config -> config.addPlugin(metrics));
var counters = metrics.snapshot(OperateType.SELECT);
```

`snapshot()` 按操作累计次数、成功与失败、行数、慢语句数、总耗时和最大耗时（纳秒）。包含语句准备、SQL 生成、驱动执行、结果转换和回调，排除连接借还与事务提交。分页统计与取数分计，批处理计一次。复用毫秒慢查询阈值。指标不保存 SQL、实参或连接，SQL 日志独立控制。

### 自定义插件

Spring Bean 实现 `IPlugin`，将 `getName()` 加入 `easy4j.orm.plugins`。同名去重，未知名称报错，Bean 优先于内置实现。单实例用 `AccessConfig.addPlugin`，全局用 Java SPI。

1. `init` 接收调用参数，`getDataSource` 首个非空结果决定路由。每次操作固定插件列表，嵌套调用结束后恢复外层路由。
2. `contextPrepared` 在生成 SQL 前运行。实体过滤可调用 `context.restrict("department_id", departmentId)`，它会与原条件分组后以 AND 合并。只对能够生成 WHERE 的操作使用。扩展值通过 `putParam` 和 `param` 在本次上下文共享。
3. `beforeExecute` 可检查 SQL，`beforeReturn` 可处理结果。分页统计、取数是两次语句执行。执行阶段异常逆序通知 `onError`，随后每次语句结束均逆序通知 `afterStatement`，已创建的上下文结束时逆序调用 `finish` 并归还连接。初始化阶段尚未建立上下文，插件在该阶段自行管理临时资源。

## 字段类型映射

各数据库的类型枚举实现 [FieldType](src/main/java/io/github/lbkones/dbaccess/dll/FieldType.java)。`getFromDataType(String)` 查 SQL 类型，`getByClass(Class<?>)` 推断字段类型。空值或未知名称返回 `null`。

```java
import io.github.lbkones.dbaccess.dll.DB2FieldType;
import io.github.lbkones.dbaccess.dll.FieldType;
import io.github.lbkones.dbaccess.dll.MySQLFieldType;

FieldType amount = DB2FieldType.getFromDataType("decimal(12,2)");
String sqlName = amount.getFieldType();              // DECIMAL
String template = amount.sqlTemplate();              // DECIMAL({0},{1})
Class<?> valueType = amount.preferredJavaType();     // BigDecimal.class

FieldType title = MySQLFieldType.getByClass(String.class);
String titleTemplate = title.sqlTemplate();          // VARCHAR({0})
```

- `javaTypes()` 按声明顺序返回只读列表，首项是默认反向映射。原有枚举的数组、列表及基本类型和包装类型访问方法继续可用。
- 建表器根据 `FieldType.getParameters()` 区分无参数、长度、精度与小数位、枚举成员。无参数类型的 `sqlTemplate()` 返回类型名。Doris 和 StarRocks 还通过 `isKeyAllowed()` 判断模型键和分桶列资格。
- [FieldTypeDefaults](src/main/java/io/github/lbkones/dbaccess/dll/FieldTypeDefaults.java) 集中维护默认值。常规长度为 255，定点数默认精度为 6、小数位为 4。建表时优先使用 `dataTypeAttr`，再读取 `dataLength` 和 `dataDecimal`，缺省的参数按类型和 `OpConfig` 补齐。例如 `@DDLField(dataType = "DECIMAL", dataTypeAttr = {"12", "0"})` 显式保留零小数位。MySQL 和 MariaDB 的 `ENUM`、`SET` 需通过 `dataTypeAttr` 提供成员。
- 升级时将旧键模型接口的类型引用替换为 `FieldType`，参数枚举改用 `FieldType.Parameters` 并重新编译。自定义候选范围可使用 `FieldType.findByName(types, name)` 或 `FieldType.findByClass(types, javaType)`，两者均按传入顺序匹配。查找完整产品类型时优先使用枚举的索引入口。
- 类型名忽略大小写。Oracle 和 Db2 忽略括号参数，同名时按声明顺序取首项。H2 和 SQL Server 先匹配完整名称，再尝试去掉列修饰符。读取带列宽的 JDBC 元数据时使用方言的 `getJavaClassByTypeNameAndDbType`，例如 MySQL 将 `BIT#1` 映射为 `int`，将 `BIT#8` 映射为 `byte[]`。

## MariaDB 与 SQLite

应用自行引入 JDBC 驱动（模块仅测试时引入），沿用 `DynamicDDL` 和 ORM。

| 数据库 | 驱动依赖 | JDBC 地址示例 |
| --- | --- | --- |
| MariaDB | `org.mariadb.jdbc:mariadb-java-client` | `jdbc:mariadb://localhost:3306/app` |
| SQLite | `org.xerial:sqlite-jdbc` | `jdbc:sqlite:app.db` |

- MariaDB 复用 `MySQLFieldType`。比较元数据时，声明为 `JSON` 的列允许驱动返回 `LONGTEXT`。
- SQLite 使用 `SQLiteFieldType`。多连接场景建议使用文件数据库，普通 `:memory:` 数据库只属于建立它的连接。字符串和 JSON 默认存为 `TEXT`，二进制存为 `BLOB`。单列整数自增主键生成 `INTEGER PRIMARY KEY AUTOINCREMENT`，复合主键不能使用自增。
- SQLite 建表时省略表和列注释。新增普通列可直接执行，已有表新增主键、唯一列或存储生成列需要单独迁移，新增普通非空列需提供默认值。`truncate` 使用 `DELETE FROM`，保留自增序列进度。需要启动脚本的模块应提供 `sqlite.sql`。
- 两种数据库使用 `save` 保存多行并回填自增主键时，会复用预编译语句逐行读取生成键。无需回填时可使用 `batchSave`。

[集成测试](src/test/java/io/github/lbkones/dbaccess/dll/op/MariaDBAndSQLiteTest.java) 默认使用临时 SQLite 文件。设置 `EASY4J_TEST_MARIADB_URL`、`EASY4J_TEST_MARIADB_USER` 和 `EASY4J_TEST_MARIADB_PASSWORD` 可同时验证 MariaDB。请使用没有 `ej_dialect_entry` 表的独立测试库。

## 共享 JDBC 协议的数据库

`DynamicDDL` 和 ORM 按实际连接选择方言。继续使用 MySQL 或 PostgreSQL 驱动，应用无需指定厂商或固定端口。`JdbcHelper.getDatabaseType(connection)` 和 `DialectFactory.get(connection).getDbType()` 返回同一个产品标识。

| JDBC 协议 | 产品标识 | 自动建表和 ORM 行为 |
| --- | --- | --- |
| MySQL | `mariadb` | 沿用 MySQL 建表和分页语法，按 MariaDB 规则比较 JSON 列 |
| MySQL | `doris` | 有主键时使用 `UNIQUE KEY`，单列普通索引使用 `INVERTED` |
| MySQL | `starrocks` | 有主键时使用 `PRIMARY KEY`，单列普通索引使用 `BITMAP` |
| PostgreSQL | `opengauss` | 沿用小写命名、双引号、分页和独立注释，整数自增使用序列类型，清表保留序列进度 |

先查产品名、版本、驱动名。信息不足时，MySQL 协议探测 `SELECT @@version_comment`，PostgreSQL 协议探测 `SELECT version()`。StarRocks 仅返回构建号时再查 `SELECT current_version()`。结果按连接弱引用缓存。证据不足或权限受限时保留基础方言，建表前用 `preview()` 核对。

Doris 和 StarRocks 分别使用 `DorisDialect`、`StarRocksDialect` 及对应的 DDL 实现。列类型、驱动别名和键列资格分别由 `DorisFieldType` 和 `StarRocksFieldType` 维护。`OpenGaussFieldType` 维护 openGauss 的序列类型，其余兼容列沿用 `PgSQLFieldType`。

Doris 和 StarRocks 建表注意事项

- 使用 `ENGINE=OLAP`，键列前置并用于哈希分桶，副本数与桶数沿用集群默认。无主键时首个可排序、可分桶字段作为 `DUPLICATE KEY`，允许重复。按键更新需声明主键。
- 自增列生成 `BIGINT NOT NULL AUTO_INCREMENT`，ORM 不推算生成键。写后立即使用的主键由应用分配。
- 独立唯一约束、检查约束和复合二级索引须另行迁移。索引及列变更可能异步生效。手写 SQL 与事务能力取决于目标库。

启动时先查找同名产品的 SQL 文件。缺少 `mariadb.sql` 时复用 `mysql.sql`，缺少 `opengauss.sql` 时复用 `postgresql.sql`。分析库不直接复用 MySQL 脚本；缺少产品脚本时，若模块的 `SqlFileSpi.models` 提供了对应实体，则使用 `DynamicDDL` 建表或补列，否则记录缺少脚本的告警并跳过。`ej-seed` 为号段表和雪花节点表提供后备实体。

### 接入新的数据库变种

1. 实现 [DatabaseVariant](src/main/java/io/github/lbkones/dbaccess/dialect/DatabaseVariant.java)，提供唯一小写 `dbType()` 和基础方言 `baseType()`。标识可以独立于 `DbType` 枚举。默认按标识忽略大小写匹配产品信息，也可覆盖 `matches`，必要时通过 `matchesServer` 进行只读确认。
2. 在 `META-INF/services/io.github.lbkones.dbaccess.dialect.DatabaseVariant` 中单独一行填写提供者全限定名。提供者按 SPI 顺序在内置规则之后匹配，须无状态且线程安全。
3. 按需覆盖 `createDialect` 定制 ORM 分页、标识符和元数据，覆盖 `createOperation` 返回特定 DDL 操作的新实例。驱动把列类型报告为别名时，可在列约束实现中覆盖 `sameDataType` 以避免预览误报。未覆盖的操作沿用基础方言。自定义 ORM 语句可通过现有 `ISqlDialect` SPI 按 `RuntimeContext.getDbType()` 匹配。确认兼容基础初始化脚本后才启用 `supportsBaseScripts()`。

[测试提供者](src/test/java/io/github/lbkones/dbaccess/dialect/TestDatabaseVariant.java) 演示仅替换表选项。[变种集成测试](src/test/java/io/github/lbkones/dbaccess/dll/op/DatabaseVariantIntegrationTest.java) 可通过环境变量 `EASY4J_VARIANT_TESTS=true` 启用。分别设置 `EASY4J_TEST_DORIS_`、`EASY4J_TEST_STARROCKS_`、`EASY4J_TEST_OPEN_GAUSS_` 前缀的 `URL`、`USER`、`PASSWORD`，URL 填写普通 JDBC 地址。使用独立测试库，确保没有 `ej_variant_entry`、`ej_variant_detail` 和 `ej_variant_generated` 同名表。

```shell
mvn -pl :ej-db-access -am test "-Dtest=DatabaseVariant*Test" -Dsurefire.failIfNoSpecifiedTests=false
```

## 接口对照与升级注意事项

`IDBAccess` 和 `IDBAccessBase<T>` 共同继承 [IDBAccessCommon](src/main/java/io/github/lbkones/dbaccess/orm/IDBAccessCommon.java)。获取连接、执行脚本和按表名查询的签名只在父接口声明。应用仍按原方式注入 `IDBAccess` 或具体 Mapper。通过反射枚举全部操作时使用 `getMethods()`，以包含继承的方法。

实体操作中 `IDBAccess` 接收 `Class<T>`，`IDBAccessBase<T>` 省略类型，`DBAccess<T>` 转发。Maven 编译时由 [OrmAccessContract](src/checks/java/io/github/lbkones/dbaccess/orm/OrmAccessContract.java) 双向检查签名、泛型、可变参数和异常。检查器不随应用发布。IDE 可委托 Maven 或运行 `mvn -pl :ej-db-access -am compile "-Dmaven.test.skip=true"`。

- `dynamicSave`、`dynamicUpdate`、`queryMapJoin` 和 `queryMapListBySql` 仅在 `IDBAccess` 一侧声明方法泛型。为兼容已有实现，两端保留各自的声明，仍由编译检查核对参数和返回值。
- 仅绑定接口保留兼容重载 `update(IUpdateBuild)`，两个入口都支持通过 `IWhere` 传入 `FUpdateBuild<T>`。
- 原生 SQL 参数通过可变参数按原顺序传递。
- `queryById(entity)` 按实体主键查询。复合主键请传完整实体。标量主键批量方法仅接受单列主键，重复值去重，空集合不执行，集合中出现空键则拒绝。
- `batchUpdateByPrimaryKeys` 会保留调用方的过滤条件，再与主键及插件条件组合。`batchSave` 默认每批 200 条。批次应包含相同的写入列。外层事务负责统一提交和回滚，无外层事务且连接自动提交时由批处理管理事务。驱动返回 `SUCCESS_NO_INFO` 时按一条成功命令计数。
- 方言支持生成键回填时在对应字段声明 `@JdbcColumn(autoIncrement = true)` 并使用 `save`。批处理接口返回影响行数。线程路由只对当前线程有效，异步任务应显式建立上下文。

## 验证

### 单独验证一个数据库

在仓库根目录运行以下命令。默认只访问 H2 内存库。可通过 `ddl.database` 选择独立测试实例，优先于 `ddl-docker` 的整组配置。用例会创建、修改、清理表和视图，需使用独立的临时测试库。

| 参数 | JDBC 地址环境变量 | 用户名和密码环境变量 |
| --- | --- | --- |
| `MYSQL` | `EASY4J_TEST_MYSQL_URL` | `EASY4J_TEST_MYSQL_USER`、`EASY4J_TEST_MYSQL_PASSWORD` |
| `POSTGRESQL` | `EASY4J_TEST_POSTGRESQL_URL` | `EASY4J_TEST_POSTGRESQL_USER`、`EASY4J_TEST_POSTGRESQL_PASSWORD` |

```shell
mvn -pl :ej-db-access -am test "-Dddl.database=MYSQL" "-Dtest=DynamicDDLDialectTest,DynamicDDLFieldAnnotationTest,OrmMapperDialectTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

验证 PostgreSQL 时将上面的参数值改为 `POSTGRESQL`。选择单库但缺少对应地址时测试直接失败，防止访问预设的开发库。MySQL 的 ENUM 和 SET 属性测试只在选中 MySQL 时启用。

### 默认回归、开发库和性能样本

在仓库根目录运行。第一条默认使用 H2，第二条复用本地开发库测试夹具，第三条独立执行性能样本。

```shell
mvn -pl :ej-db-access -am test "-Dtest=Orm*Test,AccessUtilsTest,WhereBuilderTest" -Dsurefire.failIfNoSpecifiedTests=false
mvn -pl :ej-db-access -am test -Pddl-docker -Dtest=OrmMapperDialectTest -Dsurefire.failIfNoSpecifiedTests=false
mvn -pl :ej-db-access -am test -Dtest=OrmBatchPerformanceTest -Dorm.benchmark=true -Dsurefire.failIfNoSpecifiedTests=false
```

[跨库测试](src/test/java/io/github/lbkones/dbaccess/dll/op/OrmMapperDialectTest.java) 在 H2、MySQL、PostgreSQL、Oracle、SQL Server、DB2 上建独立测试表，验证 Mapper、生成键、分页、批处理和回滚。仅在开发测试库执行，需要创建和删除测试表的权限。

[性能样本](src/test/java/io/github/lbkones/dbaccess/orm/OrmBatchPerformanceTest.java) 在 H2 写入 3,000 行，每批 200，预热 4 轮，取 9 轮耗时和当前线程分配字节的中位数。需使用支持线程分配统计的 JDK。该样本适合在同一台机器上做改动前后对照。
