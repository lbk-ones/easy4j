package io.github.lbkones.registry;

import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.registry.nacos.NacosRegistryConfig;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SysConstant;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;

import java.util.concurrent.TimeUnit;

/**
 * 路径注册与节点发现共用的运行时配置。默认值沿用统一配置，独立使用时可在创建客户端前设置后端和连接参数。
 * 连接建立后修改配置不会切换当前注册库，需关闭所属工厂后重新创建。
 */
@Getter
@Setter
@EqualsAndHashCode
public class RegistryConfig {
    /**
     * 独立客户端未指定业务命名空间和租期时的默认值。仅影响按名称管理的节点，
     * 与 Nacos 的连接命名空间以及调用方给定的路径无关。
     */
    public static final String DEFAULT_NODE_NAMESPACE = "default";
    public static final long DEFAULT_NODE_TTL_MILLIS = TimeUnit.SECONDS.toMillis(15);

    private RegisterType registerType;

    /**
     * 解析后的地址与分项凭据分开保存，切换地址不会沿用上一个简写里的密码。
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private ConnectionString registryJdbcConnection;
    private String registryJdbcUsername;
    private String registryJdbcPassword;

    /**
     * JDBC 快照轮询间隔，单位毫秒。
     */
    private long registryJdbcCheckPeriod;
    private NacosRegistryConfig registryNacos;

    /**
     * 使用框架的注册默认值创建独立配置，默认后端为 JDBC。
     */
    public RegistryConfig() {
        this(new RpcProperties());
    }

    /**
     * 从统一配置中复制注册中心参数，隔离调用方后续的配置修改。
     *
     * @param properties 非空的统一配置子对象
     * @throws IllegalArgumentException 注册类型或 JDBC 地址无效
     */
    public RegistryConfig(RpcProperties properties) {
        registerType = RegisterType.parse(properties.getRegisterType());
        setRegistryJdbcUrl(properties.getRegistryJdbcUrl());
        registryJdbcUsername = properties.getRegistryJdbcUsername();
        registryJdbcPassword = properties.getRegistryJdbcPassword();
        registryJdbcCheckPeriod = properties.getRegistryJdbcCheckPeriod();
        registryNacos = new NacosRegistryConfig(properties.getRegistryNacos());
    }

    /**
     * 宿主可按需提供主库连接参数。独立使用时默认没有主库，调用方可直接注入连接管理器。
     *
     * @param key 主库的配置键
     * @return 对应的配置值，未提供时为 null
     */
    protected String dataSourceProperty(String key) {
        return null;
    }

    /**
     * 更新独立注册库连接，空白地址恢复为沿用应用数据源。
     *
     * @param registryJdbcUrl JDBC 地址或带凭据的简写，可为空
     * @throws IllegalArgumentException 简写只有凭据而没有地址
     */
    public void setRegistryJdbcUrl(String registryJdbcUrl) {
        this.registryJdbcConnection = ConnectionString.parse(registryJdbcUrl);
    }

    /**
     * 判断是否单独指定了注册库，供注册中心选择连接管理器。
     *
     * @return 已配置独立地址时为 true
     */
    public boolean hasExplicitRegistryJdbcUrl() {
        return registryJdbcConnection.url() != null;
    }

    /**
     * 读取注册库地址，未配置独立注册库时沿用应用数据源。
     *
     * @return 不包含简写凭据的 JDBC 地址
     */
    public String getRegistryJdbcUrl() {
        if (!hasExplicitRegistryJdbcUrl()) {
            return dataSourceProperty(SysConstant.DB_URL_STR);
        }
        return registryJdbcConnection.url();
    }

    /**
     * 根据当前配置读取用户名，兼容绑定后通过 setter 修改独立注册库的用法。
     *
     * @return 注册库用户名，独立地址缺少凭据时不会借用主库账号
     */
    public String getRegistryJdbcUsername() {
        if (hasExplicitRegistryJdbcUrl()) {
            return registryJdbcConnection.username() == null
                    ? registryJdbcUsername : registryJdbcConnection.username();
        }
        return registryJdbcUsername == null
                ? dataSourceProperty(SysConstant.DB_USER_NAME) : registryJdbcUsername;
    }

    /**
     * 读取简写中的注册库密码，显式空密码优先于分项和主库配置。
     *
     * @return 注册库密码，独立注册库未配置密码时返回 null
     */
    public String getRegistryJdbcPassword() {
        if (hasExplicitRegistryJdbcUrl()) {
            return registryJdbcConnection.password() == null
                    ? registryJdbcPassword : registryJdbcConnection.password();
        }
        return registryJdbcPassword == null
                ? dataSourceProperty(SysConstant.DB_USER_PASSWORD) : registryJdbcPassword;
    }
}
