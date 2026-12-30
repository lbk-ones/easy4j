# 更新日志

[Spring Boot 4 升级与回退](.agents/skills/easy4j/references/boot4.md) · [配置索引](var.md) · [历史版本 1.0.0](#100---2025-11-18)

## 3.0.5 - 2026-12-30

### 修复

- 修复[动态数据源](ej-modules/ej-datasource/readme.md)切库后仍可能使用外层事务连接的问题。外层已有事务时，内层仅声明 `@DataSource` 或同时使用默认的 `@Transactional`（`REQUIRED`），同库复用当前事务，跨库挂起外层事务并在目标库开启独立事务。内层声明的超时、隔离级别、只读和回滚规则仍生效。
- 修复开启动态路由后 JPA 写入缺少活动事务的问题。使用 Hibernate 时，切库会同时挂起和恢复 `EntityManager` 与 JDBC 连接。Easy4j ORM、MyBatis、MyBatis-Plus 和 Spring Data JPA 使用同一路由数据源和本地事务管理器时遵循相同的切库规则。

### 新增

- [常用工具](.agents/skills/easy4j/references/utilities.md#迁移已有工具调用)新增 `StrUtil.equalsAny`、`isBlankText`、`hasBlankText`、`isAllBlank`、`blankTextToDefault`、`trimBlank` 和 `trimBlankToNull`。文本判空与裁剪支持不间断空格和历史数据中的不可见占位符。
- `BeanUtil.CopyOptions.IGNORE_NULL_VALUES` 支持局部更新，跳过 `null` 值，保留空字符串写入。`HttpUtil.Request.form(name, value)` 可逐项设置表单字段，重复设置同名字段时更新值并保留首次插入顺序。

### 升级说明

- **启用动态路由后，未注册的库名会抛出 `IllegalStateException`。** 原先依赖错误库名回退到主库的代码，请改用 `@DataSource` 或 `@DataSource("")`。单库环境关闭或省略 `easy4j.dynamic-data-source.enabled` 即可忽略切库注解，沿用主库和 Spring 原有事务规则。
- **跨库事务独立提交和回滚。** 主库 → 报表库 → 主库时，最内层会另借主库连接，最外层回滚无法撤销最内层已提交的写入。请按并发量和嵌套深度核对连接池容量。跨库调用中 `MANDATORY`、`NESTED` 和 `NEVER` 的限制见[事务传播说明](ej-modules/ej-datasource/readme.md#事务传播)。

## 3.0.4 - 2026-12-30

### 修复

- 修复 [Redis 会话](ej-modules/ej-sauth/README.md#会话与-cookie)在令牌仍有效时因缓存键提前到期而中断的问题。登录时按会话到期时间设置键的 TTL。鉴权时，只要会话剩余时间或键的 TTL 进入续期窗口，就同步延长两者的有效期。永久键仅按会话到期时间判断。
- 续期改用单键 Lua 脚本原子更新会话和 TTL，避免并发请求覆盖新的续期结果或在注销后重建会话。已过期或已撤销的会话无法续期。

### 升级说明

- 使用内置 Redis 会话时，升级认证端的 `ej-sauth`，确认 Redis 允许执行 `EVAL`、`GET`、`PTTL`、`TIME` 和 `SET`。自定义 `RedisCacheWriter` 需支持 `execute`。客户端继续使用原令牌，默认有效期仍为 3 小时，续期窗口仍为 10 分钟。
- 如需让某个终端退出，请注销对应会话。只缩短 Redis 键的 TTL 可能在下次鉴权时触发续期。

## 3.0.3 - 2026-12-30

### 升级说明

- 移除 `ej-bom-slim`。Starter 默认不再传递 H2、PostgreSQL、MySQL、Oracle、SQL Server、DB2 驱动以及 EasyExcel 和 POI。升级时删除旧 BOM 导入，在使用这些功能的模块中[直接声明所需依赖](.agents/skills/easy4j/references/boot4.md#精简-spring-boot-4-应用的运行依赖)。初始化器按模板添加驱动，Cloud 项目继续导入 `ej-bom-springboot`。

### 新增

- 固定账号支持单独设置 [`easy4j.sauth.accounts[0].disabled=true`](ej-modules/ej-sauth/README.md#动态更新固定账号)，默认 `false`。禁用期间登录返回 `A00055`（账号已禁用），已有令牌也无法通过鉴权。

### 修复

- 修复认证端只使用启动时的固定账号列表，导致配置刷新后新增账号无法登录的问题。应用环境更新后，新增、移除、改密和启停在下次认证时生效。

### 性能优化

- 认证与授权、请求日志、接口加解密、控制台分页、代码生成、ORM 和 RPC 在请求中[按模块读取配置](ej-modules/ej-base/readme.md#按模块读取运行时配置)，避免重复绑定完整的 `EjSysProperties`。应用环境刷新后，下次读取即可取得新值。

## 3.0.2 - 2026-12-30

### 新增

- `ej-sauth` 支持通过 [`easy4j.sauth.accounts`](ej-modules/ej-sauth/README.md#固定账号登录) 配置一个或多个固定账号。配置列表后默认启用本地认证、关闭 Nacos 注册，每次登录创建独立会话，各终端可分别退出。
- 新增 [JVM 内存会话](ej-modules/ej-sauth/README.md#会话与-cookie)（`session-storage-type=jvm-memory`）。固定账号默认使用此方式，无需创建认证表。每个实例默认最多保留 1024 条会话，可用 `session-memory-max-size` 调整。达到上限时淘汰最近最少使用的会话，重启后需重新登录。
- [`easy4j.sauth.api-prefix`](ej-modules/ej-sauth/README.md#业务接口前缀) 可为身份和租户接口添加路径前缀。管理端调试和下载的 OpenAPI 文档同步使用新路径。默认仍为 `/sauth/...`，OAuth2、控制台和内部接口路径不变。

### 修复

- [独立 Nacos 配置客户端](ej-modules/ej-spring-cloud/ej-spring-cloud-pure-nacos/readme.md) 在启用 Spring Cloud bootstrap 时跳过临时父容器，等主应用挂载父上下文后再加载配置和订阅。推送更新主应用环境，主容器关闭时释放连接。
- 内置身份、租户和远程会话接口按控制器类型执行登录检查，不再受业务扫描包范围影响。直接调用登录服务时也会执行已启用的安全挑战。
- 邮箱验证码与密码混用时，在消耗验证码或累计密码错误前拒绝请求。按指定标识登录时只匹配对应字段，已删除账号不再干扰匹配。
- 运维控制台在使用固定账号或 JVM 内存会话时跳过对应的数据库表，避免展示切换存储前的历史记录。

### 升级说明

- **原单账号配置需要迁移。** 将 `easy4j.sauth` 下的 `username`、`username-cn`、`password` 移到 `accounts[0]` 下，环境变量写法由 `$PASSWORD` 改为 `${PASSWORD}`。调用 `LoadUserApi.getSimpleUser()` 的代码需传入包含登录名的 `ISecurityEasy4jUser`。详见[迁移与账号来源](ej-modules/ej-sauth/README.md#迁移与账号来源)。
- 本地固定账号模式拒绝空列表，不能与内置 RBAC、增强登录策略或自定义用户加载器同时启用。使用用户池或外部加载器时请省略整个 `accounts` 列表，原有默认值保持不变。
- 固定账号未指定 `jwt-secret` 时，框架按应用环境生成随机密钥。跨实例或跨重启验签需[显式配置相同密钥](ej-modules/ej-sauth/README.md#jwt-签名密钥与会话)。多实例共享会话还需选用数据库或 Redis。
- 启用接口前缀后，仅注册带前缀的业务路径。请同步更新调用地址，并为 Nacos HTTP 客户端和认证端配置相同前缀。

## 3.0.1 - 2026-12-28

### 新增

- 控制台新增[文件存储管理](ej-modules/ej-console/README.md#文件存储管理)和[全局用户池](ej-modules/ej-sauth-admin/README.md#用户池管理)。
- 普通登录与单点登录支持[多标识、邮箱验证码、密码规则和安全挑战](ej-modules/ej-sauth/LOGIN.md)，应用可[定制登录页](ej-modules/ej-sauth/PORTAL.md)。
- `ej-pure` 新增 `Lists`、`Maps`、`Sets`，提供 Guava 风格的常用工厂、集合运算、筛选和转换入口。
- 新增 `TreeUtil`，支持从扁平数据建树、遍历、查找、筛选、按深度截断和映射输出。构建时检测重复标识和父子环。
- 新增 `io.github.lbkones.pure.crypto` 加解密工具，覆盖对称加密、RSA、签名、摘要、HMAC 和密钥派生，并提供可选的 Bouncy Castle 国密支持。
- `ej-base` 为常见启动失败提供原因和处理建议。[独立 Nacos 配置客户端](ej-modules/ej-spring-cloud/ej-spring-cloud-pure-nacos/readme.md) 支持 Java 8，启动时可重试加载缺失的配置。

### 变更

- 3.0 系列基于 Java 17、Spring Boot 4.2.0 和 Spring Framework 7.1。同步 HTTP 改为 `RestClient`，JSON、XML、缓存和 RPC 改用 Jackson 3。JPA 由 Hibernate 识别内置方言。
- [ej-storage](ej-modules/ej-storage/README.md) 支持本地、NFS 和多种 S3 兼容存储并用，保留 EasyMinio，新增托管文件、元信息表与固定地址。
- [Sauth](ej-modules/ej-sauth/OAUTH2.md) 新增单点登录、应用工作台、授权码与令牌内省。管理页支持应用图标、客户端密钥及组织、授权和用户查询调试。
- 公共工具按职责归入 `io.github.lbkones.pure` 的子包。集合工具使用 `collection`，Bean 拷贝、反射和类型转换使用 `bean`，字符串工具使用 `text`，日期工具使用 `time`。
- 扩展 `DateUtil`、`LocalDateTimeUtil`、`BeanUtil`、`ReflectUtil`、`SpringUtil` 和 `SystemUtil` 的常用 API。`ServiceLoaderUtil` 按服务类型和类加载器缓存 SPI 发现结果，每次加载返回独立的列表。
- 仓库源码和生成模板改用 `ej-pure` 工具，字符串常量统一使用 `SP`。补齐 Java 源文件和 Java 生成模板的 Apache 2.0 版权声明。
- Commons Lang 由 BOM 和 Starter 父 POM 统一管理为 `3.21.0`，升级时移除 `3.18.0` 覆盖。

### 修复

- `ej-db-access` 在未引入 PostgreSQL 驱动时也能记录其他数据库的 SQL，Mapper 代理使用实际接口名记录日志。
- 独立 Nacos 配置客户端保留启动时的连接配置，刷新失败时回滚属性变更。

### 移除

- 移除 Hutool、Jodd、Commons DbUtils、Guava、RxJava、Disruptor 和 Commons Lang 的直接依赖。Hutool 和 Jodd 的 BOM 版本管理保留，Knife4j 聚合仍传递引入 Hutool，Redisson 仍传递引入 Jodd。

### 升级说明

- Java 包统一按[模块坐标](README.md#java-包名)命名。升级时更新导入、扫描路径、SPI 与反射类名，重新编译调用方。
- `ej-pure` 移除旧包兼容层。工具直接从 `io.github.lbkones.pure` 的职责子包导入，泛型解析用 `bean.Convert`，正则转义用 `text.StrUtil.escapeRegex`。[工具包列表](./ej-modules/ej-pure/readme.md#工具包)

## 2.1.7 - 2026-12-08

### 新增

- `ej-db-access` 新增 `@OrmMapperScan`、`IService<T>` 和 `ServiceImpl<M, T>`，支持通过 Mapper 代理复用增删改查、批量写入、分页和联表查询。服务层的条件更新和删除会拒绝空过滤条件。[接入指南](./ej-modules/ej-db-access/readme.md#通用业务服务)
- 完善 [Easy4j Skill](./.agents/skills/easy4j/SKILL.md) 和[应用编码约定](./docs/ai/application-agents.md)，补充启动类、增删改查、幂等与请求日志示例，统一请求和返回模型、MapStruct 映射及中英文消息规范。
- `@RpcProxy` 支持指定协议、序列化方式和服务版本，服务端按版本分发。新增 RPC URL 调用工具、`injvm` 本地调用和服务级 `echo` 探活。
- 虚拟线程默认关闭。应用配置 `easy4j.virtual-threads.enable=true` 映射到 `spring.threads.virtual.enabled=true`。`ej-pure` 另需 JDK 21+ 和 `-Deasy4j.virtual-threads.enable=true`。JDK 17 和 Netty I/O 始终使用平台线程。RPC、广播 Feign、日志和 Nacos 共用线程入口，保留并发上限、队列及拒绝策略。
- `easy4j.boot.debug=true` 会输出首份生效的本地配置文件路径和正文，含明文配置。占位符仅按本地引导环境解析，缺值时保留原文或用默认值。
- `DynamicDDL` 新增统一表结构模型和只读差异预览，可查看变更风险及对应 SQL。实际自动建表或补列时，以 INFO 级别记录数据库类型、表名和执行的 SQL。
- `ej-db-access` 支持通过 MySQL 驱动识别 Doris、StarRocks，通过 PostgreSQL 驱动识别 openGauss，并为 ORM 和 DDL 选择对应的实现。Doris 和 StarRocks 分别维护方言、表键模型、索引和列类型枚举。openGauss 使用专用枚举处理整数自增序列。其他共用协议的数据库可通过 `DatabaseVariant` SPI 接入。[数据库兼容说明](./ej-modules/ej-db-access/readme.md#共享-jdbc-协议的数据库)
- `ej-rpc-monitor` 展示实例快照和双端调用趋势。控制台在新标签页打开 RPC 监控和内网工具，沿用原认证。[监控配置](./ej-modules/ej-rpc-monitor/README.md)
- 新增 `ej-rpc-monitor-spring-boot-starter`，支持独立部署监控端，入口为 `/e4j/rpc-monitor/`。采集端和查询端可分别配置数据源及凭证，查询端可使用只读账号。[部署文档](./ej-starter/ej-rpc-monitor-spring-boot-starter/README.md)
- 新增 `ej-rpc-example-main` 演示子模块，使用 H2 展示 Easy4j 和 HTTP 调用、实例快照及客户端超时趋势。[运行示例](./ej-texample/ej-rpc-example/README.md)

### 优化

- `ej-rpc` 升级到 Nacos 3.2.2，使用 Naming 推送更新节点快照，重连后补拉。JDBC 批量轮询活跃服务。
- 服务发现调用确认请求未发送时，可在原超时预算内切换一次实例。已发送的请求不会自动重放。
- 本地压测 P99 为 Nacos 发现 605 ms、JDBC 1 秒轮询发现 954 ms、提供方宕机切换 39 ms、建连黑洞切换 508 ms。[压测详情](./ej-modules/ej-rpc/service-discovery.md#本地压测)
- Gateway 模块迁移至 `ej-modules/ej-spring-cloud/ej-spring-cloud-gateway`，Maven 坐标改为 `io.github.lbk-ones:ej-spring-cloud-gateway`。Gateway Starter 已更新模块依赖。
- SCA Starter 改用拆分后的 Spring Cloud 模块，SCA Starter 和 TCC 示例统一使用 `ej-spring-cloud-seata`。直连与 Nacos 注册方式见 [Seata 配置说明](./ej-modules/ej-spring-cloud/readme.md#seata-分布式事务)。
- 本地配置预加载复用 Spring Boot Config Data 的 Profile 和导入规则。远程导入在正式加载阶段执行，Easy4j 在正式配置到位后重新计算派生属性。
- 统一内置环境处理器名称为 `easy4j-module-xxx`。`EjSysProperties` 补齐 `easy4j.boot.debug`、`easy4j.disabled.env.inject`、`easy4j.disabled.db.autoddl`、`easy4j.security-old-school-enable` 和 `easy4j.flyway.checksum.disabled` 的绑定，并对齐 `easy4j.nacos-namespace` 的配置名称。
- RPC、监控、ORM、MyBatis-Plus、接口加解密、Nacos HTTP 版本及虚拟线程等 `easy4j.*` 配置归入 `ej-base` 的 `EjSysProperties`。项目规范明确统一使用 `Easy4jThreads` 创建线程和执行器，集合操作优先复用 `ListTs`，参数及业务前置条件校验优先复用 `CheckUtils`。
- `ej-db-access` 的 Lambda 查询和更新构造器支持在 `select`、`groupBy`、`asc` 和 `desc` 的链式调用中直接传入多个字段方法引用，消除 `Unchecked generics array creation for varargs parameter` 警告。
- 启用 RPC 监控采集后，默认每 15 秒封窗并批量写入关系库。原始、分钟和五分钟窗口分别保留 7 天、30 天和 90 天，采集间隔和各级保留期均可配置。`DynamicDDL` 根据实体建表，`ej-db-access` ORM 根据连接选择方言并执行读写。自定义 `RpcMetricStore` 可将不可变批次写入 Elasticsearch、MongoDB 等后端。
- 控制台和 RPC 监控的结构化响应统一使用普通 Java 类，保留前端使用的 JSON 字段名。
- 优化 ORM 和 Flyway 启动阶段对数据源连接的使用，并在启动日志中输出环境准备、容器初始化和启动回调的分段耗时。

### 修复

- `DynamicDDL` 使用独立连接执行 DDL，修复 schema 匹配、批量复制、连接释放、复合主键和 SQL 转义问题。
- RPC 监控的内置 JDBC 写入端在 Spring 启动时初始化监控表，首轮采集前也能正常查询。示例应用关闭预设超时产生的底层错误日志，超时仍计入客户端趋势。
- ORM 批量操作加入现有事务时由调用方提交和回滚，确保 RPC 原始窗口、汇总数据和实例快照可以一并回滚。
- 修复 ORM 查询未按显式列名回填实体属性，以及联表仅有 `ON` 条件时遗漏绑定参数的问题。
- 修复 Spring Boot 自动配置数据源时幂等组件可能未注册的问题。
- `easy4j.disabled.db.autoddl=true` 时跳过数据库幂等、`@RequestLog` 和 `@OperateLog`。`@WebIdempotent` 选用 Redis 时仍可防重，支持无数据源的应用。
- 修复 `easy4j.disabled.db.autoddl=true` 时部分框架表仍会自动创建或被后台轮询的问题。`ej-seed` 跳过 `sys_work_ip` 读写和 `sys_leaf_alloc` 预加载及定时扫描。

### 升级说明

- 禁用自动建表后，使用 Leaf 号段需预建号段表，多实例部署建议为各实例配置不同的 `easy4j.seed-worker-id`（0 至 31）。禁用自动建表且未指定节点号，或数据库无法分配节点号时，`CommonKey` 根据网卡和进程信息推算工作节点号。
- 自定义模块配置文件需改用新文件名。`datasource.properties` 改为 `easy4j-module-datasource.properties`，`feign.yml` 改为 `easy4j-module-openfeign.yml`，`sentinel.properties` 改为 `easy4j-module-sentinel.properties`，`seata-easy4j.properties` 改为 `easy4j-module-seata.properties`。
- `IFWhereBuild` 和 `IFUpdateBuild` 改为抽象类。升级后需重新编译下游项目，自定义实现需从 `implements` 改为 `extends`。

### 移除

- 移除 Easy4j 旧请求和响应帧，V1 统一使用携带调用元数据的报文。
- 移除旧 `ej-sca` 和 `ej-sca-seata` 模块，同步清理旧 SCA 启动钩子、`@EnableSca`、Feign 请求签名、流程 SDK 及对应配置。

## 2.1.6 - 2026-12-07

### 新增

- 新增 `ej-console` 嵌入式运维控制台，支持只读查询请求与操作日志、幂等记录、数据库锁、Quartz 任务、RPC 注册信息、Redis 状态、动态数据源、运行指标、权限数据及 Flyway 迁移记录。[使用文档](./ej-modules/ej-console/README.md)
- `ej-log` 支持请求日志异步批量入库、采样和按规则记录。数据库写入模式默认为 `async`，可通过 `easy4j.request-log.write-mode=sync` 切回同步模式。异步模式下，失败、异常和慢请求记录不参与采样。
- 扩展 Servlet MVC 的路由、请求参数绑定和视图渲染能力。

### 优化

- 完善 `ej-rpc` 的协议扩展、客户端超时与重试、心跳和服务发现机制，区分请求未发送与调用结果未知的异常。
- 完善 `ej-db-access` 的条件构造、联表分页和 JDBC 批处理，补充 Oracle 和 DB2 兼容性验证。
- 调整动态数据源路由与注解拦截逻辑，完善 Redis 配置解析和 Seata 集成。
- 重构 `EasyResult`，保留 `EasyResultV1`，并补充 SAuth 网关过滤工具。
- Nacos 服务调用对象增加 `origin` 字段。

### 修复

- 修复数据库批量执行问题。
- 修复 `ej-config-api` 和 `ej-spring-cloud-pure-nacos` 的配置刷新问题。
- 修复代码生成问题，包括 MapStruct 模板生成错误。

## 2.1.5 - 2026-08-04

- 重构 `WhereBuild`，清理过时代码。调整参数加载顺序，修复远端配置无法覆盖本地值和自动建表异常。
- 新增 `easy4j.disabled.db.autoddl`、`easy4j.disabled.env.inject`、`easy4j.boot.debug`。设为 `true` 分别禁用自动建表、禁用参数注入、开启启动调试。
- 此版本仅读取命令行、`-D`、环境变量，优先级依次降低，不读取 Spring 配置文件。

## 2.1.4 - 2026-07-21

- 重构 `ej-db-access` ORM，弃用原 `DBAccess`。优化请求日志、异常处理和权限系统，新增验证码认证。启用 Redis 后自动用于幂等。
- 优化 Nacos 配置与注册模块，支持脱离配置中心部署。`NamingServerInvoker`、`NacosEventListener` 从 SCA 迁至 `registry-nacos`。

## 2.1.3 - 2026-07-17

完善 `ej-config-api` 对接 Spring Cloud 配置中心的能力，修复 `ej-spring-cloud-pure-nacos` 的 `@RefreshScope` 支持及配置解析。

## 2.1.2 - 2026-06-25

- 新增多数据源 Flyway 迁移（`io.github.lbkones.flyway.Easy4jFlywayMigrationStrategy.dynamicDataSourceMigrate`）、`ListTs.doLoop`、`@OperateLog` 和[加解密与脱敏](ej-modules/ej-encryption/README.md)。
- 代码生成支持切库刷新表、统一路径后缀。修复 Controller 包名、MapperStruct 实现类更名和 MySQL 无符号类型识别。
- 修复 Boot 3 动态数据源和 `@RequestLog` 请求体记录。升级 Hutool，补充 [Starter 文档](ej-starter/ej-spring-boot-starter/README.md)。
- `ej-spring-cloud` 提供 5 个按需引入的子模块。`ej-spring-cloud-pure-nacos` 支持独立升级 Nacos。

## 2.1.1 - 2026-06-15

补充文档，更新部分高危依赖。内部脚本改在 Flyway 迁移前执行。

## 2.1.0 - 2026-06-11

- 配置中心支持额外文件和 Spring Boot 配置扩展。适配 Spring Boot Admin 3.5.11，处理 POM 循环依赖和 Knife4j 兼容问题。
- SAuth 支持 Cookie 认证、`UserContext.roleCodeList`、`Authentication` 的 `userAgent` 和 `deviceId`。重构 `AccessTokenAuthentication.queryDbUser` 及权限缓存。
- 新增 `DelayExecutor`、Sentinel 默认降级和 RPC 本地注入。优化 `RedisCacheWithFallback` 与清理规则，修复 Sentinel 控制台、Redis 端口混淆和 RPC 代理调用。
- 更新代码生成界面和 npm 依赖，整合 SAuth 与 DBAccess。修复 MySQL 生成、密码含 `@`、MyBatis-Plus 依赖和 DDL 大小写问题。

## 2.0.0 - 2025-11-18

升级到 Java 17+、Spring Boot 3.x，结束 Java 8 支持。

## 1.0.1 - 2025-11-18

- 拆分依赖模块，增加独立 RPC、多数据源、表与视图检索、代码生成界面和 Servlet MVC。优化会话刷新。
- 修复 Quartz 异常后无限重试，以及 SQL Server、PostgreSQL 自动脚本查找失败。

## 1.0.0 - 2025-11-18

支持 JDK 8+、Spring Boot 2.x。提供带数据源、无数据源、JPA、Dubbo 3、Knife4j 聚合、Gateway 和 Spring Cloud Alibaba 七个 Starter。详见[模块导航](README.md#模块导航)。

<details>
<summary>1.0.0 常用类及完整包名</summary>

```text
io.github.lbkones.base.starter.env.Easy4j            系统参数与远端配置
io.github.lbkones.sauth.core.Easy4jAuth             认证、鉴权和用户信息
io.github.lbkones.dbaccess.dialect.v2.DialectV2      数据库方言
io.github.lbkones.dbaccess.dynamic.dll.op.DynamicDDL 建表与逆向工程
io.github.lbkones.dbaccess.dynamic.DynamicTableQuery 动态表查询
io.github.lbkones.dbaccess.DBAccess                  直连数据库的 ORM
io.github.lbkones.dbaccess.TempDataSource            临时数据源，每次获取新连接
io.github.lbkones.common.utils.ThreadPoolUtils       线程池
io.github.lbkones.pure.text.SP                    字符串常量
io.github.lbkones.common.utils.ServiceLoaderUtils    SPI 加载与缓存
io.github.lbkones.pure.collection.ListTs                集合操作
io.github.lbkones.common.utils.EasyMap               Map 操作
io.github.lbkones.pure.core.BusCode               国际化消息码
io.github.lbkones.common.utils.lambda.EasyLambda     Lambda 工具
io.github.lbkones.common.utils.json.JacksonUtil      JSON 处理
io.github.lbkones.common.utils.xml.JacksonXmlUtil    XML 处理，替代旧工具
io.github.lbkones.pure.concurrent.ObjectHolder          单例持有器
io.github.lbkones.common.header.EasyResult           泛型响应
io.github.lbkones.common.i18n.I18nUtils              国际化
io.github.lbkones.common.header.CheckUtils           参数校验
io.github.lbkones.common.exception.EasyException     业务与国际化异常
io.github.lbkones.pure.time.EStopWatch            分段计时
io.github.lbkones.log.DbLog                          数据库日志
io.github.lbkones.mapstruct.TransferMapper          不使用 ConversionService 时的 MapStruct 映射
io.github.lbkones.redis.RedisCacheWithFallback      Redis 查询降级
io.github.lbkones.seed.CommonKey                    雪花 ID
io.github.lbkones.mybatisplus.IdGenner              MyBatis-Plus 主键
io.github.lbkones.seed.leaf.LeafGenIdService        Leaf 主键
io.github.lbkones.context.api.lock.RedissonLock      Redis 分布式锁
io.github.lbkones.context.api.lock.DbLock            数据库分布式锁
io.github.lbkones.context.Easy4jContext              框架上下文
cn.hutool.extra.spring.SpringUtil               获取 Spring Bean
cn.hutool.core.convert.Convert                  类型转换
cn.hutool.core.date.DateUtil                    日期时间
cn.hutool.core.util.StrUtil                     字符串处理
io.github.lbkones.storage.minio.EasyMinio       MinIO
io.github.lbkones.common.utils.EasyExcelUtils        Excel
io.github.lbkones.pure.concurrent.MonitoredBlockingQueue阻塞队列监控
io.github.lbkones.common.utils.OSUtils               系统信息
org.springframework.cache.CacheManager          Redis 或 Caffeine 缓存管理
```

</details>
