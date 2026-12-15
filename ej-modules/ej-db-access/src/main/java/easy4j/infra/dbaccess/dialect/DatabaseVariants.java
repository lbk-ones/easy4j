package easy4j.infra.dbaccess.dialect;

import easy4j.infra.common.enums.DbType;
import io.github.lbkones.pure.collection.WeakKeyValueConcurrentMap;
import io.github.lbkones.pure.system.ServiceLoaderUtil;
import io.github.lbkones.pure.text.StrUtil;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * 统一 JDBC 产品识别和基础方言查找。内置及 SPI 规则只在类初始化时加载一次。
 * 以连接弱引用隔离不同数据源，避免相同 URL 的代理服务共用识别结果，也不延长连接寿命。
 */
public final class DatabaseVariants {

    private static final Properties PRODUCTS = productMappings();
    /**
     * 在同一方言包内共享只读注册表，以便按基础类型初始化标识符定界符。
     */
    static final Map<String, DatabaseVariant> VARIANTS = loadVariants();
    private static final WeakKeyValueConcurrentMap<Connection, String> TYPES = new WeakKeyValueConcurrentMap<>();

    /**
     * 只提供共享的识别入口，不创建注册表实例。
     */
    private DatabaseVariants() {
    }

    /**
     * 构造产品名映射，保留已有驱动返回的别名。
     *
     * @return 可独立修改的映射
     */
    static Properties productMappings() {
        Properties databaseTypeMappings = new Properties();
        databaseTypeMappings.setProperty("H2", DbType.H2.getDb());
        databaseTypeMappings.setProperty("MariaDB", DbType.MARIADB.getDb());
        databaseTypeMappings.setProperty("SQLite", DbType.SQLITE.getDb());
        databaseTypeMappings.setProperty("MySQL", DbType.MYSQL.getDb());
        databaseTypeMappings.setProperty("Oracle", DbType.ORACLE.getDb());
        databaseTypeMappings.setProperty("PostgreSQL", DbType.POSTGRE_SQL.getDb());
        databaseTypeMappings.setProperty("Microsoft SQL Server", DbType.SQL_SERVER.getDb());
        databaseTypeMappings.setProperty("DB2", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/NT", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/NT64", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2 UDP", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/LINUX", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/LINUX390", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/LINUXX8664", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/LINUXZ64", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/400 SQL", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/6000", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2 UDB iSeries", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/AIX64", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/HPUX", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/HP64", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/SUN", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/SUN64", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/PTX", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/2", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("Doris", DbType.DORIS.getDb());
        databaseTypeMappings.setProperty("Apache Doris", DbType.DORIS.getDb());
        databaseTypeMappings.setProperty("StarRocks", DbType.STARROCKS.getDb());
        databaseTypeMappings.setProperty("openGauss", DbType.OPEN_GAUSS.getDb());
        return databaseTypeMappings;
    }

    /**
     * 按固定的内置顺序及 SPI 发现顺序注册产品，拒绝覆盖同名规则。
     *
     * @return 初始化后只读的提供者映射
     * @throws IllegalArgumentException 产品标识重复或与基础类型冲突
     */
    private static Map<String, DatabaseVariant> loadVariants() {
        Map<String, DatabaseVariant> variants = new LinkedHashMap<>();
        var providers = ServiceLoaderUtil.loadList(DatabaseVariant.class);
        providers.addAll(0, List.of(BuiltinVariant.values()));
        for (DatabaseVariant provider : providers) {
            String type = provider.dbType();
            boolean reserved = !(provider instanceof BuiltinVariant) && type != null && PRODUCTS.containsValue(type);
            if (reserved || StrUtil.isBlank(type) || !type.matches("[a-z][a-z0-9_-]*")
                    || provider.baseType() == null
                    || variants.putIfAbsent(type, provider) != null) {
                throw new IllegalArgumentException("无效或重复的数据库变种标识 " + type);
            }
        }
        return Collections.unmodifiableMap(variants);
    }

    /**
     * 按上下文中的实际标识查找变种实现。
     *
     * @param dbType 产品标识，可为空
     * @return 变种的共享提供者，基础或未知类型返回空值
     */
    public static DatabaseVariant get(String dbType) {
        return VARIANTS.get(dbType);
    }

    /**
     * 在需要复用通用语法的地方取基础类型，保留上下文中的实际标识供专用规则判断。
     *
     * @param dbType 当前产品标识，可为空
     * @return 对应的基础方言标识，没有变种声明时原样返回
     */
    public static String baseType(String dbType) {
        DatabaseVariant variant = get(dbType);
        return variant == null ? dbType : variant.baseType().getDb();
    }

    /**
     * 按连接确定数据库产品。先读取产品名，只有共享协议的驱动才需要额外检查版本信息。
     * 尽量使用连接池暴露的物理连接作为缓存键，所有 JDBC 操作仍通过传入的连接执行。
     *
     * @param connection 非空的当前连接，调用方负责释放
     * @return 实际产品标识，无法识别的产品返回空值
     * @throws SQLException 必需的 JDBC 产品名读取失败
     */
    public static String resolve(Connection connection) throws SQLException {
        Connection key = connection;
        try {
            Connection physical = connection.unwrap(Connection.class);
            if (physical != null) key = physical;
        } catch (SQLException | UnsupportedOperationException ignored) {
            /*
             * 不支持解包的驱动仅在本次借用的连接上复用识别结果。
             */
        }
        String cached = TYPES.get(key);
        if (cached != null) return cached;

        DatabaseMetaData metadata = connection.getMetaData();
        String product = metadata.getDatabaseProductName();
        if (product == null) return null;
        String type = PRODUCTS.getProperty(product);
        if (type == null) {
            type = switch (product.toLowerCase(Locale.ROOT)) {
                case "mysql" -> DbType.MYSQL.getDb();
                case "sqlite" -> DbType.SQLITE.getDb();
                case "postgresql" -> DbType.POSTGRE_SQL.getDb();
                default -> match(null, product);
            };
        }
        if (type == null) return null;
        if (DbType.MYSQL.getDb().equals(type) || DbType.POSTGRE_SQL.getDb().equals(type)) {
            type = identify(connection, metadata, type);
        }
        TYPES.put(key, type);
        return type;
    }

    /**
     * 优先使用驱动已有信息。MySQL 协议的握手版本可能仅为兼容版本，读取服务端版本注释。
     * PostgreSQL 协议使用标准版本函数，避免执行在原生数据库中不存在的厂商函数。
     *
     * @param connection 正在使用的连接，不切换事务状态
     * @param metadata 当前连接的元数据
     * @param base 驱动报告的基础产品标识
     * @return 识别出的产品，探测受限或无明确特征时保留基础方言
     */
    private static String identify(Connection connection, DatabaseMetaData metadata, String base) {
        try {
            String type = match(base, metadata.getDatabaseProductVersion());
            if (type != null) return type;
        } catch (SQLException | UnsupportedOperationException ignored) {
            /*
             * 代理驱动可能无法提供握手版本，仍应独立检查驱动名。
             */
        }
        try {
            String type = match(base, metadata.getDriverName());
            /*
             * MariaDB 驱动也可以连接原生 MySQL，此时必须由服务端版本确认产品，
             * 避免将原生 MySQL 识别为 MariaDB。
             */
            if (type != null && !DbType.MARIADB.getDb().equals(type)) return type;
        } catch (SQLException | UnsupportedOperationException ignored) {
            /*
             * 缺少驱动名时继续通过当前连接查询服务端信息。
             */
        }
        String sql = DbType.MYSQL.getDb().equals(base) ? "SELECT @@version_comment" : "SELECT version()";
        String version;
        try (Statement statement = connection.createStatement()) {
            if (statement == null) return base;
            try (ResultSet result = statement.executeQuery(sql)) {
                version = result != null && result.next() ? result.getString(1) : null;
            }
        } catch (SQLException | UnsupportedOperationException ignored) {
            /*
             * 版本探测属于可选能力，禁止读取系统变量时仍允许按已有基础类型访问。
             */
            return base;
        }
        String type = match(base, version);
        if (type != null) return type;
        for (DatabaseVariant variant : VARIANTS.values()) {
            if (!variant.baseType().getDb().equals(base)) continue;
            try {
                if (variant.matchesServer(connection, version)) return variant.dbType();
            } catch (SQLException | UnsupportedOperationException ignored) {
                /*
                 * 某个厂商特有的只读探测不可用时，保留后续提供者确认自身产品的机会。
                 */
            }
        }
        return base;
    }

    /**
     * 在协议范围内匹配产品特征。直接读取产品名时尚无协议限制。
     *
     * @param base 基础方言标识，仅产品名匹配时可为空
     * @param signature 驱动或服务端返回的单项信息，可为空
     * @return 首个匹配的产品标识，未命中时为空
     */
    private static String match(String base, String signature) {
        if (StrUtil.isBlank(signature)) return null;
        for (DatabaseVariant variant : VARIANTS.values()) {
            if ((base == null || variant.baseType().getDb().equals(base)) && variant.matches(signature)) {
                return variant.dbType();
            }
        }
        return null;
    }
}
