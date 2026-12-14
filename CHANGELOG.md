# Changelog

所有版本的重要变更都会记录在此文件中。

# **1.0.0** - 2025-11-18

### 新增

- 新增 ej-spring-boot-starter 传统带数据源单服务模块
- 新增 ej-spring-nd-boot-starter 传统不带数据源单服务模块
- 新增 jpa-spring-boot-starter 传统以jpa为核心的单服务模块
- 新增 dubbo3-spring-boot-starter 微服务以dubbo3+nacos+sentinel为核心的dns体系
- 新增 knife4j-nacos-aggregation-starter knife4j通过nacos聚合微服务文档模块
- 新增 sca-gateway-spring-boot-starter springcloudgateway网关模块
- 新增 sca-spring-boot-starter 以springcloudalibaba为体系的微服务启动包
- 支持 JDK 8及其以上兼容性
- 支持 springboot 2.X
- 新增几十个模块，详情请看 README.md
- 新增系统配置详情请看 var.md
- 新增部分工具类如下

```text
easy4j.infra.base.starter.env.Easy4j            系统参数或者配置中心远程参数获取
easy4j.module.sauth.core.Easy4jAuth             系统权限相关操作，认证、鉴权、获取用户信息等
easy4j.infra.dbaccess.dialect.v2.DialectV2      不同数据库方言相关内容获取
easy4j.infra.dbaccess.dynamic.dll.op.DynamicDDL 动态DDL工具（建表，逆向相关）
easy4j.infra.dbaccess.dynamic.DynamicTableQuery 动态表查询
easy4j.infra.dbaccess.DBAccess                  摆脱上层orm框架，直连其他数据库的orm框架
easy4j.infra.dbaccess.TempDataSource            临时数据源实现，每次都拿取连接
easy4j.infra.common.utils.ThreadPoolUtils       线程池工具
easy4j.infra.common.utils.SP                    字符串常量比如逗号句号什么的
easy4j.infra.common.utils.ServiceLoaderUtils    java拿取SPI工具集合
easy4j.infra.common.utils.ListTs                集合工具集
easy4j.infra.common.utils.EasyMap               Map工具
easy4j.infra.common.utils.BusCode               系统使用的i18n字段
easy4j.infra.common.utils.lambda.EasyLambda     lambda工具集
easy4j.infra.common.utils.json.JacksonUtil      json工具类
easy4j.infra.common.utils.xml.JacksonXmlUtil    xml工具类（之前代码里面的xml工具全部废掉，用这个）
easy4j.infra.common.utils.ObjectHolder          单例类
easy4j.infra.common.header.EasyResult           通用返回实体（带泛型）
easy4j.infra.common.i18n.I18nUtils              i18n工具集
easy4j.infra.common.header.CheckUtils           参数检查工具
easy4j.infra.common.exception.EasyException     通用异常（所有业务异常都抛它i18n也是一样）
easy4j.infra.common.utils.EStopWatch            步进器（StopWatch的改良版本）
easy4j.infra.log.DbLog                          数据库日志工具
easy4j.module.mapstruct.TransferMapper          如果MapStruct不使用 ConversionService 那么就用这个
easy4j.module.redis.RedisCacheWithFallback      redis缓存查询降级
easy4j.module.seed.CommonKey                    雪花算法主键生成器
easy4j.module.mybatisplus.IdGenner              mybatisplus版本的主键生成
easy4j.module.seed.leaf.LeafGenIdService        leaf主键生成器
easy4j.infra.context.api.lock.RedissonLock      redis分布式锁（如果使用了redis的话）
easy4j.infra.context.api.lock.DbLock            数据库分布式锁
easy4j.infra.context.Easy4jContext              上下文获取工具
cn.hutool.extra.spring.SpringUtil               通过代码的形式拿取bean
cn.hutool.core.convert.Convert                  类型转换
cn.hutool.core.date.DateUtil                    时间工具类
cn.hutool.core.util.StrUtil                     字符串处理
easy4j.infra.common.utils.minio.EasyMinio       MinIo工具类
easy4j.infra.common.utils.EasyExcelUtils        Excel工具类
easy4j.infra.common.utils.MonitoredBlockingQueue 阻塞队列监控
easy4j.infra.common.utils.OSUtils               系统信息获取工具类
easy4j.infra.common.utils.ServiceLoaderUtils    SPI缓存工具类
org.springframework.cache.CacheManager          缓存管理器如果要使用缓存就用这个（有Redis和Caffeine版本）
```

### 修复


### 移除


# **1.0.1** - 2025-11-18

### 新增
- 将依赖模块从modules模块抽离
- 新增可独立运行的RPC调用模块
- 优化权限session刷新流程
- 新增根据数据库名称、模式名称、表名和表类型检索表/视图信息的api接口
- 添加多数据源的功能
- 新增基于easy4j的全套代码生成功能，以及操作界面
- 新增处理servlet的mvc小框架
### 修复
- 修复quartzJob出现异常无限重试的问题
- 修复自动执行sql脚本sqlserver和postgresql找不到的问题
### 移除


# **1.0.1** - 2025-11-18

### 新增
- 将依赖模块从modules模块抽离
- 新增可独立运行的RPC调用模块
- 优化权限session刷新流程
- 新增根据数据库名称、模式名称、表名和表类型检索表/视图信息的api接口
- 添加多数据源的功能
- 新增基于easy4j的全套代码生成功能，以及操作界面
- 新增处理servlet的mvc小框架
### 修复
- 修复quartzJob出现异常无限重试的问题
- 修复自动执行sql脚本sqlserver和postgresql找不到的问题
### 移除

# **2.0.0** - 2025-11-18
### 新增
支持java17及其以上
支持springboot3.X
### 修复
### 移除
移除对java8的支持


# **2.1.0** - 2026-06-11
### ✨ 新增功能

本版本主要增强了配置中心、认证体系、缓存能力与代码生成体系：

#### 🧩 配置与配置中心
- 新增配置模块能力（config module）
- 支持额外配置文件解析（additional file parse）
- 支持 Spring Boot 配置属性文件扩展解析
- 新增配置中心整体能力增强（config module improve）
#### 🔐 认证与安全（SAuth / AccessToken）
- UserContext 扩展支持 roleCodeList
- Authentication 增加 userAgent、deviceId 参数
- AccessTokenAuthentication 重构 queryDbUser 方法
- 新增 Cookie 工具类（CookieUtil）及 Cookie 认证支持
- 默认增加 Sentinel fallback 实现
#### 🧠 缓存与中间件增强
- Redis 相关 fallback 机制优化（RedisCacheWithFallback）
- 新增延迟执行器（DelayExecutor）
- SAuth 缓存机制优化
- Redis / Sentinel 功能增强与扩展支持
#### ⚙️ 代码生成（CodeGen）
- codegen 页面优化与增强
- codegen 页面 npm 依赖升级
- codegen 与 dbaccess / sauth 联动重构优化
#### 🧱 RPC 与系统能力
- EJ-RPC 新增本地注入能力（local inject feature）
#### 📘 文档与兼容性
- 更新 README
- 支持 Spring Boot Admin 3.5.11 版本适配

### 🛠️ 修复问题（Fixes）

- 本版本修复了多个稳定性与兼容性问题：

#### 🔧 配置与中间件问题修复
- 修复 config center 模块问题
- 修复 Sentinel 控制台访问问题
- 修复 Redis server.port 等属性混淆问题
- 修复 MySQL codegen 相关问题
#### 🗄️ 数据库与 SQL
- 修复 datasource password 包含 @ 导致解析错误问题
- 修复 MyBatis Plus 版本与依赖问题
- 修复 ddl 大小写问题
#### 🔐 安全与认证
- 修复 sauth 多个 bug
- 修复 RPC proxy invoke 调用异常
- 修复从 1.0.1 → 2.0.1 合并遗留 bug
#### ⚙️ 配置与依赖问题
- 修复 pom 循环依赖问题
- 修复 Knife4j 不兼容问题及其他调整
### ⚡ 优化

- 本版本对多个核心模块进行了系统性优化：

#### 🔐 SAuth / 权限系统优化
- sauth 模块整体优化
- sauth 缓存机制优化
- auth 模块整体优化
#### 🧠 Redis & 缓存体系
- Redis fallback factory 清理规则优化
- RedisCacheWithFallback 性能与结构优化
#### ⚙️ CodeGen & 工具链
- codegen 页面优化
- sauth + codegen + dbaccess 重构优化
#### 🧩 系统架构优化
- config module 架构优化
- 整体模块结构与依赖关系优化

# **2.1.1** - 2026-06-15
- 文档补充
- 处理部分发现的高危漏洞依赖
- 调整内部脚本的执行顺序，调整到flyway迁移之前执行

# **2.1.2** - 2026-06-25
- 新增flyway多数据源迁移方案 @see easy4j.infra.flyway.Easy4jFlywayMigrationStrategy.dynamicDataSourceMigrate
- 代码生成功能中指定其他数据库地址之后同步刷新表集合
- 代码生成页面加入统一路径后缀修改
- 修复代码生成功能中指定controller包路径之后生成的package错误的问题
- 修复了db-access模块mysql无符号类型无法被识别的缺陷
- 修复代码生成页面修复MapperStruct类名修改，实现类代码中类名无法同步修改的BUG
- 新增使用文档 ej-starter/ej-spring-boot-starter/README.md
- ListTs添加递归循环工具函数doLoop
- 修复动态数据源在springboot3.x下不生效的问题
- 修复@RequestLog注解在boot3.x下无法记录请求体参数的问题
- 升级hutool版本
- 新增加解密和脱敏二合一模块ej-encryption **[`帮助文档`](./ej-modules/ej-encryption/README.md)**
- 新增ej-spring-cloud模块以及下面的5个子模块，子模块未集成到starter里面，只能按需引入模块
- 新增操作日志记录注解@OperateLog
- 添加ej-spring-cloud-pure-nacos用来无缝升级nacos版本

# **2.1.3** - 2026-07-17
- 完善ej-config-api对接spring-cloud-配置中心的能力
- 修复ej-spring-cloud-pure-nacos不支持@RefreshScope注解的问题
- 修复配置文件解析BUG

# **2.1.4** - 2026-07-21
- 完善接口日志写入逻辑，优化全局异常处理
- 重构ej-db-access模块的orm实现逻辑，弃用原先的DBAccess
- 权限系统优化+新增验证码认证方式
- 幂等优化，使用了redis之后自动选择redis
- spring-cloud模块下config-nacos和registry-nacos优化，在使用了nacos当做配置中心之后，可以脱离nacos配置中心部署
- NamingServerInvoker从sca模块迁移到registry-nacos模块下去并优化部分逻辑
- NacosEventListener从sca模块迁移到registry-nacos模块

# **2.1.5** - 2026-08-04
- 重构db-access模块WhereBuild一系列逻辑
- 删除大量db-access模块过时代码
- 新增系统参数easy4j.disabled.db.autoddl设置为true禁用内部DB自动建表行为
- 新增系统参数easy4j.disabled.env.inject设置为true禁用参数自动注入行为
- 新增系统参数easy4j.boot.debug设置为true开启debug模式，可以打印很多启动阶段调试信息，有助于排查问题
- 优化参数系统加载顺序
- 修复有些写在本地的参数，配置中心的值无法覆盖的问题
- 修复自动建表混乱的问题

ps:
> 新增的参数是从命令行参数、-D、env中拿取，不进入spring配置文件，优先级：命令行 > -D > env

# **2.1.6** - 2026-12-07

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

# **2.1.7** - 2026-12-08

### 新增

- `ej-db-access` 新增 `@OrmMapperScan`、`IService<T>` 和 `ServiceImpl<M, T>`，支持通过 Mapper 代理复用增删改查、批量写入、分页和联表查询。服务层的条件更新和删除会拒绝空过滤条件。[接入指南](./ej-modules/ej-db-access/readme.md#通用业务服务)
- 完善 [Easy4j Skill](./.agents/skills/easy4j/SKILL.md) 和[应用编码约定](./docs/ai/application-agents.md)，补充启动类、增删改查、幂等与请求日志示例，统一请求和返回模型、MapStruct 映射及中英文消息规范。
- `@RpcProxy` 支持指定协议、序列化方式和服务版本，服务端按版本分发。新增 RPC URL 调用工具、`injvm` 本地调用和服务级 `echo` 探活。
- 新增可选的虚拟线程支持。RPC 业务执行、广播 Feign、日志和 Nacos 等模块通过 `ej-pure` 的统一入口创建线程。启用后，有界线程池继续按各自的并发上限、队列容量和拒绝策略执行。Netty I/O EventLoop 使用专用平台线程。
  - 在 `application.properties` 中设置 `easy4j.virtual-threads.enable=true`，会为当前 Spring 应用映射 `spring.threads.virtual.enabled=true`。默认关闭。
  - `ej-pure` 创建虚拟线程需要 JDK 21 或更高版本，并通过 JVM 参数 `-Deasy4j.virtual-threads.enable=true` 启用。JDK 17 使用平台线程。
- 开启 `easy4j.boot.debug=true` 后，本地引导阶段会输出一次最早加载且生效的本地配置文件路径和正文。日志仅用本地引导环境解析 `${...}`，本地缺少值时保留占位符或使用其默认值。文件里的明文配置值也会出现在日志中。
- `DynamicDDL` 新增统一表结构模型和只读差异预览，可查看变更风险及对应 SQL。实际自动建表或补列时，以 INFO 级别记录数据库类型、表名和执行的 SQL。
- `ej-db-access` 支持通过 MySQL 驱动识别 Doris、StarRocks，通过 PostgreSQL 驱动识别 openGauss，并为 ORM 和 DDL 选择对应的实现。Doris 和 StarRocks 分别维护方言、表键模型、索引和列类型枚举。openGauss 使用专用枚举处理整数自增序列。其他共用协议的数据库可通过 `DatabaseVariant` SPI 接入。[数据库兼容说明](./ej-modules/ej-db-access/readme.md#共享-jdbc-协议的数据库)
- 新增 `ej-rpc-monitor` 监控后台，展示服务实例快照和客户端、服务端调用趋势。`ej-console` 集成微服务 RPC 监控和内网工具集入口，点击后在新标签页打开并沿用控制台认证。[监控配置](./ej-modules/ej-rpc-monitor/README.md)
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

# **未发布**

### 新增

- `ej-pure` 新增 `Lists`、`Maps`、`Sets`，提供 Guava 风格的常用工厂、集合运算、筛选和转换入口。
- 新增 `TreeUtil`，支持从扁平数据建树、遍历、查找、筛选、按深度截断和映射输出。构建时检测重复标识和父子环。
- 新增 `io.github.lbkones.pure.crypto` 加解密工具，覆盖对称加密、RSA、签名、摘要、HMAC 和密钥派生，并提供可选的 Bouncy Castle 国密支持。

### 变更

- 公共工具按职责归入 `io.github.lbkones.pure` 的子包。集合工具使用 `collection`，Bean 拷贝、反射和类型转换使用 `bean`，字符串工具使用 `text`，日期工具使用 `time`。
- 扩展 `DateUtil`、`LocalDateTimeUtil`、`BeanUtil`、`ReflectUtil`、`SpringUtil` 和 `SystemUtil` 的常用 API。`ServiceLoaderUtil` 按服务类型和类加载器缓存 SPI 发现结果，每次加载返回独立的列表。
- 仓库源码和生成模板改用 `ej-pure` 工具，字符串常量统一使用 `SP`。补齐 Java 源文件和 Java 生成模板的 Apache 2.0 版权声明。
- Commons Lang 统一解析为 `3.18.0`，由 BOM 和 Starter 父 POM 管理。

### 移除

- 移除 Hutool、Jodd、Commons DbUtils、Guava、RxJava、Disruptor 和 Commons Lang 的直接依赖。Hutool 和 Jodd 的 BOM 版本管理保留，Knife4j 聚合仍传递引入 Hutool，Redisson 仍传递引入 Jodd。

### 升级说明

- 使用旧 `io.github.lbkones.pure.utils.*` 路径的源码需改为 `io.github.lbkones.pure.*` 下对应的职责子包。断言工具使用 `io.github.lbkones.pure.core.Assert`。原 `easy4j.infra.common` 兼容入口继续可用。[工具包列表](./ej-modules/ej-pure/readme.md#工具包)
