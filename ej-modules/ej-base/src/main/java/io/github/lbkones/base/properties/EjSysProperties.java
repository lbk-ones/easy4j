/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.base.properties;


import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

/**
 * 驼峰转短横线
 * 这个类的所有前缀都是 easy4j开头的
 * <p>
 * 这些参数有两种配置形式
 * 1、使用注解 注解只能配置一部分并不能完全配置
 * 2、使用配置文件
 * 3、远程配置的参数
 * <p>
 * 优先级如下：
 * 远程配置的参数 > 配置文件 > 注解
 * <p>
 * 如果两个意义一样的参数都在配置文件中存在那么 easy4j开头的参数优先级最高 如果只是配置了但是又没设置值 那还是以原来的配置为准
 */
@ConfigurationProperties(
        prefix = SysConstant.PARAM_PREFIX
)
/**
 * 绑定 Easy4j 的配置项与各模块的默认值。不同环境各自持有配置实例，
 * 同一类型只共享只读的别名元数据，配置刷新时仍从所属环境获取最新值。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Data
public class EjSysProperties implements EnvironmentAware {

    /**
     * 是否是开发环境，如果是开发环境那么有些参数会降低提升应用启动速度
     */
    @SpringVs(desc = "是否是开发环境，如果是开发环境那么有些参数会降低提升应用启动速度")
    private boolean dev = false;

    @NestedConfigurationProperty
    private BootProperties boot = new BootProperties();

    @NestedConfigurationProperty
    private DisabledProperties disabled = new DisabledProperties();

    /**
     * 系统负责人作者
     */
    @SpringVs(desc = "业务模块负责人")
    private String author;

    /**
     * 服务端口 默认8080 等同于server.port
     */
    @SpringVs(
            desc = "服务端口 默认8080 等同于server.port",
            vs = SysConstant.SPRING_SERVER_PORT
    )
    private int serverPort;
    /**
     * 服务名称 等同于 spring.application.name
     */
    @SpringVs(
            desc = "服务名称 等同于 spring.application.name",
            vs = SysConstant.SPRING_SERVER_NAME
    )
    private String serverName;

    /**
     * 服务描述
     */
    @SpringVs(desc = "服务描述"
    )
    private String serverDesc;

    /**
     * 数据源简写
     */
    @SpringVs(
            desc = "数据源简写，例如：“jdbc:postgresql://localhost:5432/postgres@root:123456”",
            vs = SysConstant.DB_URL_STR
    )
    private String dataSourceUrl;

    /**
     * 主库和动态库默认使用 Druid。数据库方言与 Druid 的 SQL 解析不兼容时，
     * 设为 false 并重启应用，统一改用 HikariCP 连接池。
     */
    @SpringVs(desc = "是否启用 Druid 连接池，默认启用，关闭后主库和动态库使用 HikariCP")
    private boolean druidEnable = true;


    /**
     * seed 模块的雪花算法 ip前缀，用于多网卡确定ip的 例如 10. 设置了ip前缀之后会按照ip来分配工作ID 分布式系统则不会主键重复
     */
    @SpringVs(desc = "seed模块的雪花算法 ip前缀，用于多网卡确定ip的 例如 10.“设置了ip前缀之后会按照ip来分配工作ID 分布式系统则不会主键重复”")
    private String seedIpSegment;

    /**
     * 全局禁用建表时可显式分配雪花节点号，取值为 0 至 31。
     * 同一机房的不同进程应使用不同编号，未指定时使用网卡标识和进程号推算。
     */
    @SpringVs(desc = "禁用自动建表时使用的雪花工作节点号，范围 0 至 31，默认按网卡和进程号推算")
    private Integer seedWorkerId;


    /**
     * 是否开启全局允许跨域 默认true 但是可以关闭
     */
    @SpringVs(desc = "是否开启全局允许跨域 默认true 但是可以关闭")
    private String corsRejectEnable;

    /**
     * 跨域允许的domain,多个用逗号隔开
     */
    @SpringVs(desc = "跨域允许的domain,多个用逗号隔开")
    private String corsAllowDomains;

    /**
     * 是否启用h2数据库
     */
    @SpringVs(desc = "是否启用h2数据库"
    )
    private boolean h2Enable = false;

    /**
     * h2 数据库地址
     */
    @SpringVs(
            desc = "h2 数据库地址",
            vs = SysConstant.DB_URL_STR
    )
    private String h2Url = "jdbc:h2:mem:testdb@easy4j:easy4j";


    /**
     * h2控制台用户名 默认 easy4j
     */
    @SpringVs(
            desc = "h2控制台用户名 默认 easy4j",
            vs = SysConstant.DB_USER_NAME
    )
    private String h2ConsoleUsername = "easy4j";
    /**
     * H2 控制台密码 默认 easy4j
     */
    @SpringVs(
            desc = "H2 控制台密码 默认 easy4j",
            vs = SysConstant.DB_USER_PASSWORD
    )
    private String h2ConsolePassword = "easy4j";


    /**
     * 是否启用sca 如果引用了 sca模块的starter那么这个默认是开启的
     */
    @SpringVs(desc = "是否启用sca 如果引用了 sca模块的starter那么这个默认是开启的")
    private boolean enableSca;

    /**
     * 在导入远端配置前选择是否订阅 Spring Cloud Nacos 配置中心。
     * 未设置时沿用原生配置及组件默认值，不控制 Dubbo 的配置订阅。
     */
    @SpringVs(desc = "启用 Spring Cloud Nacos 配置订阅", vs = SysConstant.SPRING_CLOUD_NACOS_CONFIG_ENABLED)
    private Boolean nacosConfigEnable;

    /**
     * 独立控制 Spring Cloud Nacos 服务发现。未设置时沿用原生配置，
     * 开启后是否在本地注册仍由强制注册开关决定。
     */
    @SpringVs(desc = "启用 Spring Cloud Nacos 服务发现", vs = SysConstant.SPRING_CLOUD_NACOS_DISCOVERY_ENABLED)
    private Boolean nacosDiscoveryEnable;

    /**
     * env 类似于 spring.profiles.active 用于在nacos远程配置文件名称加后缀
     */
    @SpringVs(
            desc = "env 类似于 spring.profiles.active 用于在nacos远程配置文件名称加后缀",
            vs = ""
    )
    private String env;

    /**
     * nacos 地址 如果有密码 可以 地址@username:password简写
     */
    @SpringVs(
            desc = "nacos 地址 如果有密码 可以 地址@username:password简写",
            vs = SysConstant.SPRING_CLOUD_NACOS_URL
    )
    private String nacosUrl;
    /**
     * nacos用户名
     */
    @SpringVs(
            desc = "nacos用户名",
            vs = SysConstant.SPRING_CLOUD_NACOS_USERNAME
    )
    private String nacosUsername;
    /**
     * nacos用户密码
     */
    @SpringVs(
            desc = "nacos用户密码",
            vs = SysConstant.SPRING_CLOUD_NACOS_PASSWORD
    )
    private String nacosPassword;

    /**
     * Nacos 配置中心地址，可追加 @用户名:密码
     */
    @SpringVs(
            desc = "Nacos 配置中心地址，可追加 @用户名:密码",
            vs = SysConstant.SPRING_CLOUD_NACOS_CONFIG_URL
    )
    private String nacosConfigUrl;
    /**
     * nacos配置中心用户名
     */
    @SpringVs(
            desc = "nacos配置中心用户名",
            vs = SysConstant.SPRING_CLOUD_NACOS_CONFIG_USERNAME
    )
    private String nacosConfigUsername;
    /**
     * nacos配置中心密码
     */
    @SpringVs(
            desc = "nacos配置中心密码",
            vs = SysConstant.SPRING_CLOUD_NACOS_CONFIG_PASSWORD
    )
    private String nacosConfigPassword;
    /**
     * nacos配置中心group
     */
    @SpringVs(
            desc = "nacos配置中心group",
            vs = SysConstant.SPRING_CLOUD_NACOS_CONFIG_GROUP
    )
    private String nacosConfigGroup;
    /**
     * nacos配置中心命名空间
     */
    @SpringVs(
            desc = "nacos配置中心命名空间",
            vs = SysConstant.SPRING_CLOUD_NACOS_CONFIG_NAMESPACE
    )
    private String nacosConfigNamespace;


    /**
     * nacos配置中心严格模式 默认为false 如果设置为 true 那么配置中心没有该data-id配置会报错
     */
    @SpringVs(
            desc = "nacos配置中心严格模式",
            vs = SysConstant.SPRING_CLOUD_NACOS_CONFIG_NAMESPACE
    )
    private boolean nacosConfigStrict = false;

    /**
     * nacos 远程配置文件后缀默认为 properties
     */
    @SpringVs(
            desc = "nacos 远程配置文件后缀默认为：properties",
            vs = SysConstant.SPRING_CLOUD_NACOS_CONFIG_FILE_EXTENSION
    )
    private String nacosConfigFileExtension = "properties";
    /**
     * Nacos 注册中心地址，可追加 @用户名:密码
     */
    @SpringVs(
            desc = "Nacos 注册中心地址，可追加 @用户名:密码",
            vs = SysConstant.SPRING_CLOUD_NACOS_DISCOVERY_URL
    )
    private String nacosDiscoveryUrl;
    /**
     * nacos 注册中心用户名
     */
    @SpringVs(
            desc = "nacos 注册中心用户名",
            vs = SysConstant.SPRING_CLOUD_NACOS_DISCOVERY_USERNAME
    )
    private String nacosDiscoveryUsername;
    /**
     * nacos 注册中心密码
     */
    @SpringVs(
            desc = "nacos 注册中心密码",
            vs = SysConstant.SPRING_CLOUD_NACOS_DISCOVERY_PASSWORD
    )
    private String nacosDiscoveryPassword;
    /**
     * nacos 注册中心group
     */
    @SpringVs(
            desc = "nacos 注册中心group",
            vs = SysConstant.SPRING_CLOUD_NACOS_DISCOVERY_GROUP
    )
    private String nacosDiscoveryGroup;
    /**
     * nacos 注册中心命名空间
     */
    @SpringVs(
            desc = "nacos 注册中心命名空间",
            vs = SysConstant.SPRING_CLOUD_NACOS_DISCOVERY_NAMESPACE
    )
    private String nacosDiscoveryNamespace;


    /**
     * nacos配置中心data-ids 多个,逗号分割如果属于不同组那么就 data-id?group=XXX_GROUP
     */
    @SpringVs(
            desc = "nacos配置中心data-ids 多个,逗号分割如果属于不同组那么就 data-id?group=XXX_GROUP"
    )
    private String dataIds;

    /**
     * nacos配置中心group，如果设置了这个 则配置中心和注册中心可以不用填group
     */
    @SpringVs(
            desc = "nacos配置中心group，如果设置了这个 则配置中心和注册中心可以不用填group"
    )
    private String nacosGroup = NacosPropetiesParse.DEFAULT_GROUP;

    /**
     * nacos配置中心namespace，如果设置了这个 则配置中心和注册中心可以不用填namespace
     */
    @SpringVs(
            desc = "nacos配置中心namespace，如果设置了这个 则配置中心和注册中心可以不用填namespace"
    )
    private String nacosNamespace = NacosPropetiesParse.DEFAULT_NAMESPACE;

    /**
     * 单服务简单链路追踪，默认未开启，true为开启
     */
    @SpringVs(desc = "单服务简单链路追踪，默认未开启，true为开启")
    private boolean simpleLinkTracking = false;

    /**
     * 是否打印简单的请求日志，默认不打印，true为打印
     */
    @SpringVs(desc = "是否打印简单的请求日志，默认不打印，true为打印")
    private boolean printRequestLog = false;

    @SpringVs(desc = "是否启用传统 Web 登录的 Spring Security 配置，默认关闭")
    private boolean securityOldSchoolEnable;

    /**
     * 是否启用RequestLog注解进行请求日志收集 默认启用,false=关闭
     */
    @SpringVs(desc = "是否启用RequestLog注解进行请求日志收集 默认启用,false=关闭")
    private boolean dbRequestLogEnable = true;

    /**
     * 是否启用RequestLog注解进行请求日志收集 默认启用,false=关闭
     */
    @SpringVs(desc = "是否启用@OperateLog注解进行操作日志收集 默认启用,false=关闭")
    private boolean operateLogEnable = true;

    /**
     * 请求日志采集、写入和清理配置。
     */
    @SpringVs(desc = "请求日志相关配置")
    @NestedConfigurationProperty
    private EjLogProperties requestLog = new EjLogProperties();

    /**
     * 是否开启系统sql日志记录 true 代表开启，默认开启
     */
    @SpringVs(desc = "是否开启系统sql日志记录 true 代表开启，默认开启")
    private boolean enablePrintSysDbSql = true;


    /**
     * 请求体缓存字节流最大大小，默认5M
     */
    @SpringVs(desc = "请求体缓存字节流最大大小，默认5M")
    private int cacheHttpContentLength = 5 * 1024 * 1024;

    /**
     * BootAdmin监控地址,配置了代表自动开启admin-client
     */
    @SpringVs(desc = "BootAdmin监控地址,配置了代表自动开启admin-client", vs = {
            "spring.boot.admin.client.url"
    })
    private String adminServerUrl;

    /**
     * Elasticsearch HTTP 节点列表，可在整个列表末尾追加共享的用户名和密码。
     * 未设置时沿用 Spring Boot 的 Elasticsearch 客户端配置。
     */
    @SpringVs(desc = "Elasticsearch 节点列表，可追加 @用户名:密码")
    private String elasticsearchUrl;


    /**
     * Redis 连接简写，单机和集群可省略用户名，哨兵模式的用户名位置填主节点名
     */
    @SpringVs(desc = "Redis 连接简写，单机和集群可省略用户名，哨兵模式的用户名位置填主节点名")
    private String redisServerUrl = "";

    /**
     * Redis连接方式: Single、Sentinel、Cluster 默认单点
     */
    @SpringVs(desc = "Redis连接方式: Single、Sentinel、Cluster 默认单点")
    private String redisConnectionType = "Single";

    /**
     * Sentinel 自身的认证密码，未配置时使用连接串中的密码。
     */
    @SpringVs(desc = "Sentinel 自身的认证密码，未配置时使用连接串中的密码")
    private String redisSentinelPassword;

    /**
     * 是否启用 Redis 连接配置转换，默认关闭
     */
    @SpringVs(desc = "是否启用 Redis 连接配置转换，默认关闭")
    private boolean redisEnable = false;

    /**
     * redis最小空闲连接数 默认30
     */
    @SpringVs(desc = "redis最小空闲连接数 默认30")
    private int redisMinIdeSize = 30;

    /**
     * redis连接池最大连接数量 默认500
     */
    @SpringVs(desc = "redis连接池最大连接数量 默认500")
    private int redisConnectionPoolSize = 500;

    /**
     * 是否启用flyway默认没启动，但是如果在linux服务器上默认是启用了的，开发环境需要置为true才会生效
     */
    @SpringVs(desc = "是否启用flyway默认没启动，但是如果在linux服务器上默认是启用了的，开发环境需要置为true才会生效")
    private boolean flywayEnable = false;

    /**
     * 是否启用flyway启动时的内容检查，默认禁用，如果不禁用，已执行脚本更改过之后则启动失败
     */
    @SpringVs(desc = "是否启用flyway启动时的内容检查，默认禁用，如果不禁用，已执行脚本更改过之后则启动失败")
    private boolean flywayChecksumDisabled = true;

    @NestedConfigurationProperty
    private FlywayProperties flyway = new FlywayProperties();

    /**
     * spring-cloud-gateway 流控规则
     */
    @SpringVs(desc = "spring-cloud-gateway 流控规则")
    private int scaGatewayFlowQps = 400;

    /**
     * 是否启用seata
     */
    @SpringVs(desc = "是否启用seata", vs = "seata.enabled")
    private boolean seataEnable = false;

    /**
     * 直连当前事务组映射的 TC 集群，多个主机端口使用逗号分隔。
     * 集群名称由事务组映射决定，不能绑定到固定的 default 键。
     */
    @SpringVs(desc = "当前集群的 Seata TC 直连地址，多个地址用逗号分隔")
    private String seataTcUrl;

    /**
     * 按集群名分别指定 TC 地址列表。仅用于 file 注册方式，
     * 同一集群优先使用这里的专用地址，再回退到当前事务组的直连地址。
     */
    @SpringVs(desc = "Seata 直连集群名与 TC 地址列表的映射")
    private Map<String, String> seataGrouplist = MapUtil.newLinkedHashMap();

    /**
     * seata注册中心地址,地址(多个地址用逗号隔开)@用户:密码
     */
    @SpringVs(desc = "seata注册中心地址,地址(多个地址用逗号隔开)@用户:密码")
    private String seataNacosUrl;

    /**
     * seata注册中心集群名称，通常和vgroup-mapping对应起来
     */
    @SpringVs(desc = "seata注册中心集群名称，通常和vgroup-mapping对应起来", vs = "seata.registry.nacos.cluster")
    private String seataNacosCluster = "default";


    /**
     * seata事务组
     */
    @SpringVs(desc = "seata事务组", vs = "seata.tx-service-group")
    private String seataTxGroup = "default_tx_group";


    /**
     * seata注册中心nacos组
     */
    @SpringVs(desc = "seata注册中心nacos组", vs = "seata.registry.nacos.group")
    private String seataNacosGroup = "SEATA_GROUP";

    /**
     * seata注册中心类型
     */
    @SpringVs(desc = "seata注册中心类型", vs = "seata.registry.type")
    private String seataRegistryType;

    /**
     * seata事务日志是否整合到logback（true代表整合false代表不整合），默认不整合
     */
    @SpringVs(desc = "seata事务日志是否整合到logback（true代表整合false代表不整合），默认不整合")
    private boolean seataTxLog = false;

    /**
     * 是否使用xxlJob
     */
    @SpringVs(desc = "是否使用xxlJob")
    private boolean xxlJobEnable = false;

    /**
     * XXL-JOB 调度中心地址列表，可追加 @令牌
     */
    @SpringVs(desc = "XXL-JOB 调度中心地址列表，可追加 @令牌")
    private String xxlJobAdminUrl;

    /**
     * xxlJob的accessToken默认值为default_token
     */
    @SpringVs(desc = "xxlJob的accessToken默认值为default_token")
    private String xxlJobAccessToken = "default_token";

    /**
     * 是否开启sentinel的控制台，默认不开启
     */
    @SpringVs(desc = "是否开启sentinel的控制台，默认不开启")
    private boolean sentinelDashboardEnable = false;

    /**
     * sentinel控制台地址，示例（localhost:8080）
     */
    @SpringVs(desc = "sentinel控制台地址，示例（localhost:8080）", vs = "spring.cloud.sentinel.transport.dashboard")
    private String sentinelDashboardUrl;

    /**
     * (非SCA架构生效)每秒允许通过的请求数
     */
    @SpringVs(desc = "(非SCA架构生效)每秒允许通过的请求数", vs = "")
    private Integer sentinelFlowCount = 100;
    /**
     * (非SCA架构生效)限流模式为 1、QPS 0、THREAD
     */
    @SpringVs(desc = "(非SCA架构生效)限流模式为 1、QPS 0、THREAD", vs = "")
    private Integer sentinelFlowGradeType = 1;
    /**
     * 降级规则 熔断阈值比例，这里表示异常比例阈值为
     */
    @SpringVs(desc = "(非SCA架构生效)降级规则 熔断阈值比例，这里表示异常比例阈值", vs = "")
    private Double sentinelDegradeCount = 0.5;
    /**
     * 降级模式 0：平均响应时间，1：异常比例，2：异常次数
     */
    @SpringVs(desc = "(非SCA架构生效)降级模式 0：平均响应时间，1：异常比例，2：异常次数", vs = "")
    private Integer sentinelDegradeGradeType = 1;
    /**
     * 熔断时长，单位为秒
     */
    @SpringVs(desc = "(非SCA架构生效)熔断时长，单位为秒", vs = "")
    private Integer sentinelDegradeTime = 60;
    /**
     * 本地服务要起哪一个端口和控制台通讯
     */
    @SpringVs(desc = "(非SCA架构生效)本地服务要起哪一个端口和控制台通讯", vs = "")
    private Integer sentinelRuntimePort = 8179;

    /**
     * 是否开启指标采集 默认开启
     */
    @SpringVs(desc = "是否开启指标采集 默认开启")
    private boolean metricsEnable;


    /**
     * 默认i18n,默认中文
     */
    @SpringVs(desc = "默认i18n，默认中文")
    private String defaultI18n = "zh_CN";

    /**
     * 是否不缓存动态表查询的schema信息，默认false也就是要缓存
     */
    @SpringVs(desc = "是否不缓存动态表查询的schema信息，默认false也就是要缓存")
    private boolean dbAccessNotCacheSchema = false;
    /**
     * 日志所在目录,默认程序运行当前目录logs文件夹下面
     */
    @SpringVs(desc = "日志所在目录,默认程序运行当前目录logs文件夹下面")
    private String logPath = "logs";

    /**
     * Logback 在应用启动时读取的输出格式和文件设置，独立于请求日志写库配置。
     */
    @NestedConfigurationProperty
    private LogbackProperties logback = new LogbackProperties();

    /**
     * 文件存储按实例名隔离。连接简写可能含凭据，禁止输出到配置对象日志。
     */
    @NestedConfigurationProperty
    @ToString.Exclude
    private StorageProperties storage = new StorageProperties();

    /**
     * MinIO 端点，可追加 @访问键:密钥
     */
    @SpringVs(desc = "MinIO 端点，可追加 @访问键:密钥")
    private String minioUrl;

    /**
     * minio访问key
     */
    @SpringVs(desc = "minio访问key")
    private String minioAccessKey;

    /**
     * minio访问密钥
     */
    @SpringVs(desc = "minio访问密钥")
    private String minioSecretKey;

    /**
     * 强制将本机服务注册到注册中心
     */
    @SpringVs(desc = "强制将本机服务注册到注册中心,本机启动的服务默认不会注册到中心了")
    private boolean forceRegisterToRegistry = false;

    /**
     * knife4j通过nacos进行聚合，默认不聚合
     */
    @SpringVs(desc = "knife4j通过nacos进行聚合，默认不聚合", valueEnums = {"true", "false"})
    private boolean knife4jNacosAggregation = false;

    @SpringVs(desc = "knife4j要聚合的路由信息，和nacos整合")
    private List<Knife4jRouter> knife4jNacosRouters;

    /**
     * 动态数据源
     */
    @SpringVs(desc = "动态数据源")
    @NestedConfigurationProperty
    private DynamicDataSourceProperties dynamicDataSource;

    /**
     * 动态数据源
     */
    @SpringVs(desc = "代码生成相关配置")
    @NestedConfigurationProperty
    private CodeGenProperties codeGen = new CodeGenProperties();

    /**
     * 内嵌运维控制台配置。
     */
    @SpringVs(desc = "内嵌运维控制台配置")
    @NestedConfigurationProperty
    private ConsoleProperties console = new ConsoleProperties();

    /**
     * 本地消息表和后台投递配置。
     */
    @NestedConfigurationProperty
    private LtlProperties ltl = new LtlProperties();

    /**
     * 认证、会话存储、租户授权和第三方令牌配置。
     */
    @NestedConfigurationProperty
    private SauthProperties sauth = new SauthProperties();

    /**
     * 让 Spring 管理的配置与手动绑定的配置使用同一应用环境下的固定账号签名密钥。
     *
     * @param environment 当前配置所属的应用环境
     */
    @Override
    public void setEnvironment(Environment environment) {
        sauth.setEnvironment(environment);
    }

    /**
     * Redis 实例采样和应用缓存统计设置。
     */
    @NestedConfigurationProperty
    private RedisMonitorProperties redisMonitor = new RedisMonitorProperties();

    /**
     * 任务调度角色、节点租约、分发和执行明细配置。
     */
    @NestedConfigurationProperty
    private ScheduleProperties schedule = new ScheduleProperties();

    /**
     * RPC 运行参数和监控采集配置。
     */
    @NestedConfigurationProperty
    @ToString.Exclude
    private RpcProperties rpc = new RpcProperties();

    /**
     * 内嵌 RPC 监控查询配置，可随控制台独立启用。
     */
    @NestedConfigurationProperty
    @ToString.Exclude
    private RpcMonitorProperties rpcMonitor = new RpcMonitorProperties();

    /**
     * 虚拟线程开关。保留空值以区分未声明与显式关闭。
     */
    @NestedConfigurationProperty
    private VirtualThreadsProperties virtualThreads = new VirtualThreadsProperties();

    /**
     * 数据库访问基准测试参数。普通应用启动时只保留默认模型。
     */
    @NestedConfigurationProperty
    private PerfProperties perf = new PerfProperties();

    /**
     * 数据库访问全局覆盖配置，未声明时由数据库访问模块应用原有默认值。
     */
    @NestedConfigurationProperty
    private OrmProperties orm;

    /**
     * MyBatis-Plus 的租户字段与忽略表配置。
     */
    @NestedConfigurationProperty
    private MybatisProperties mp = new MybatisProperties();

    /**
     * 接口加解密配置。
     */
    @NestedConfigurationProperty
    @ToString.Exclude
    private ApiEncryptionProperties encryption = new ApiEncryptionProperties();

    /**
     * Nacos HTTP 客户端使用的 API 版本，省略时自动识别。
     */
    private String nacosHttpVersion;

    /**
     * 监控界面与只读查询的配置组。
     */
    @Data
    public static class RpcMonitorProperties {
        @NestedConfigurationProperty
        private RpcMonitorQueryProperties query = new RpcMonitorQueryProperties();
    }

    /**
     * 为启动阶段提供虚拟线程配置。
     */
    @Data
    public static class VirtualThreadsProperties {
        private Boolean enable;
    }

    /**
     * 配置数据库基准测试的预热记录数、每轮记录数和轮次。
     */
    @Data
    public static class PerfProperties {
        private int warmup = 100;
        private int records = 1000;
        private int rounds = 3;
    }

    public String getNacosNamespace() {
        return nacosNamespace;
    }

    public void setNacosNamespace(String nacosNamespace) {
        this.nacosNamespace = nacosNamespace;
    }

    public String getNacosNameSpace() {
        return getNacosNamespace();
    }

    public void setNacosNameSpace(String nacosNameSpace) {
        setNacosNamespace(nacosNameSpace);
    }

    @Data
    public static class BootProperties {
        /** 是否输出 Easy4j 启动诊断日志。 */
        @SpringVs(desc = "是否输出 Easy4j 启动诊断日志，默认关闭")
        private boolean debug;
    }

    @Data
    public static class DisabledProperties {
        @NestedConfigurationProperty
        private DatabaseProperties db = new DatabaseProperties();

        @NestedConfigurationProperty
        private EnvironmentProperties env = new EnvironmentProperties();

        @Data
        public static class DatabaseProperties {
            /**
             * 启动时跳过框架自动建表和依赖这些表的后台轮询，显式业务读写仍由调用方负责。
             */
            @SpringVs(desc = "是否禁用 Easy4j 自动建表及相关后台轮询，默认关闭")
            private boolean autoddl;
        }

        @Data
        public static class EnvironmentProperties {
            /** 是否关闭 Easy4j 环境参数自动注入。 */
            @SpringVs(desc = "是否关闭 Easy4j 环境参数自动注入，默认关闭")
            private boolean inject;
        }
    }

    @Data
    public static class FlywayProperties {
        @NestedConfigurationProperty
        private ChecksumProperties checksum = new ChecksumProperties();

        @Data
        public static class ChecksumProperties {
            /** 是否忽略已执行迁移脚本的校验和不匹配。 */
            @SpringVs(desc = "是否忽略已执行迁移脚本的校验和不匹配，默认忽略")
            private boolean disabled = true;
        }
    }

    /**
     * 按当前实例的实际类型查询别名，保留子类扩展与字段遮蔽规则。
     *
     * @param constant 含 easy4j 前缀的短横线配置键，可为空
     * @return 声明顺序的别名数组，未匹配到注解时返回 null
     */
    public String[] getVs(String constant) {
        return getVsWith(getClass(), constant);
    }

    /**
     * 在框架标准配置中查找别名，供环境中缺少配置值时回退使用。
     *
     * @param constant 含 easy4j 前缀的短横线配置键，可为空
     * @return 调用方可修改的别名数组，保留注解默认的空字符串，未匹配到注解时返回 null
     */
    public static String[] getStaticVs(String constant) {
        return getVsWith(EjSysProperties.class, constant);
    }

    /**
     * 复用配置类型的字段索引，避免请求处理中重复遍历字段并转换名称。
     *
     * @param type 非空配置类型
     * @param constant 原始配置键，可为空，严格区分大小写
     * @return 当前注解声明的别名数组，空键或未匹配时返回 null
     */
    private static String[] getVsWith(Class<? extends EjSysProperties> type, String constant) {
        if (StrUtil.isEmpty(constant)) {
            return null;
        }
        /*
         * 仅索引注解，由注解访问器为调用方提供独立数组，避免修改别名影响后续请求。
         */
        SpringVs annotation = AliasIndex.INSTANCE.get(type).get(constant);
        return annotation == null ? null : annotation.vs();
    }

    /**
     * 按配置类惰性建立只读索引，供并发请求共享，随配置类卸载释放。
     * 索引与配置字段分离，避免 getBeanMap 将缓存当作配置值读出。
     */
    private static final class AliasIndex extends ClassValue<Map<String, SpringVs>> {
        private static final AliasIndex INSTANCE = new AliasIndex();

        /**
         * 只收录声明了映射的字段，不保留任何环境或运行期配置值。
         *
         * @param type 需要索引的非空配置类型
         * @return 从标准配置键到注解的只读映射
         */
        @Override
        protected Map<String, SpringVs> computeValue(Class<?> type) {
            Map<String, SpringVs> aliases = MapUtil.newHashMap();
            /*
             * 反射工具按子类到父类的顺序保留同名字段的首个声明。
             * 不同字段转成同一短横线键时，沿用原遍历中首次命中注解的规则。
             */
            for (Field field : ReflectUtil.getFieldMap(type).values()) {
                SpringVs annotation = field.getAnnotation(SpringVs.class);
                if (annotation != null) {
                    String key = SysConstant.PARAM_PREFIX + SP.DOT + StrUtil.replace(
                            StrUtil.toUnderlineCase(field.getName()), SP.UNDERSCORE, SP.DASH
                    ).toLowerCase();
                    aliases.putIfAbsent(key, annotation);
                }
            }
            return Map.copyOf(aliases);
        }
    }

    public static SpringVs getSpringVs(String sysName) {
        Field[] fields = ReflectUtil.getFields(EjSysProperties.class);
        for (Field field : fields) {
            String name = field.getName();
            String lowerCase = SysConstant.PARAM_PREFIX + SP.DOT + StrUtil.replace(
                    StrUtil.toUnderlineCase(name), SP.UNDERSCORE, SP.DASH
            ).toLowerCase();
            if (StrUtil.equals(sysName, lowerCase) || StrUtil.equals(StrUtil.replaceFirst(sysName, SysConstant.PARAM_PREFIX + SP.DOT, ""), name)) {
                if (field.isAnnotationPresent(SpringVs.class)) {
                    return field.getAnnotation(SpringVs.class);
                }
            }
        }
        return null;
    }


    public Map<String, Object> getBeanMap() {
        Map<String, Object> objectMap = MapUtil.newHashMap();
        Class<? extends EjSysProperties> aClass = this.getClass();
        Field[] fields = ReflectUtil.getFields(aClass);
        for (Field field : fields) {
            String ejSysPropertyName = Easy4j.getEjSysPropertyName(field);
            Object fieldValue = ReflectUtil.getFieldValue(this, field);
            objectMap.put(ejSysPropertyName, fieldValue);
        }
        return objectMap;
    }

}
