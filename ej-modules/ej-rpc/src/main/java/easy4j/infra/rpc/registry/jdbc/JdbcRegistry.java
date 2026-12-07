package easy4j.infra.rpc.registry.jdbc;

import easy4j.infra.dbaccess.helper.DDlHelper;
import easy4j.infra.dbaccess.orm.conditions.IWhereBuild;
import easy4j.infra.dbaccess.orm.conditions.WhereBuild;
import easy4j.infra.rpc.exception.RegistryException;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import easy4j.infra.rpc.registry.PollingRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 基于 ej-db-access ORM 的注册中心，沿用 sys_e4j_jdbc_reg_data 表。
 * 注册数据以路径为键，订阅按路径及其后代查询。临时写入会记录数据库返回的更新时间，以便关闭时有条件地清理。
 */
@Slf4j
public class JdbcRegistry extends PollingRegistry {
    private static final Class<SysE4jJdbcRegData> ROW = SysE4jJdbcRegData.class;
    private final JdbcOperate jdbc;
    private final Map<String, Date> ephemeral = new LinkedHashMap<>();

    public JdbcRegistry(JdbcOperate jdbc) {
        this(jdbc, IntegratedFactory.getConfig().getRegistryJdbcCheckPeriod());
    }

    public JdbcRegistry(JdbcOperate jdbc, long periodMillis) {
        super(periodMillis);
        this.jdbc = jdbc;
    }

    @Override
    public synchronized void start() {
        if (!isConnected()) {
            initializeSchema();
            checkTable();
        }
        super.start();
    }

    private void initializeSchema() {
        Connection connection = jdbc.getConnection();
        try {
            String product = connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT);
            String dialect = product.startsWith("db2") ? "db2" : product.replace("microsoft sql server", "sqlserver");
            String resource = "/db/registry/" + dialect + ".sql";
            try (InputStream stream = getClass().getResourceAsStream(resource)) {
                if (stream == null) {
                    throw new RegistryException("Unsupported JDBC registry database: " + product);
                }
                DDlHelper.execDDL(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8), null, false);
            }
        } catch (Exception e) {
            // Another provider may have created the table after our first probe.
            if (!isConnected()) {
                throw new RegistryException("Cannot initialize the JDBC registry schema", e);
            }
        } finally {
            jdbc.releaseConnection(connection);
        }
    }

    @Override
    public boolean isConnected() {
        try {
            checkTable();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void checkTable() {
        jdbc.orm().exists(WhereBuild.get().sql("1 = 0"), ROW);
    }

    @Override
    public String get(String key) {
        SysE4jJdbcRegData row = jdbc.orm().queryOne(key(key), ROW);
        return row == null ? null : row.getDataValue();
    }

    @Override
    public boolean exists(String key) {
        return jdbc.orm().exists(key(key), ROW);
    }

    @Override
    /**
     * 先更新已有记录，未命中时插入。唯一键冲突说明可能有其他写入者刚完成插入，此时再执行更新。
     */
    public synchronized void put(String key, String value, boolean deleteOnDisconnect) {
        Objects.requireNonNull(value, "value");
        SysE4jJdbcRegData row = new SysE4jJdbcRegData();
        row.setDataValue(value);
        row.setDataType(deleteOnDisconnect ? "0" : "1");
        Date now = new Date();
        row.setLastUpdateDate(now);
        if (jdbc.orm().update(row, true, key(key), ROW) == 0) {
            row.setDataKey(key);
            row.setCreateDate(now);
            try {
                jdbc.orm().save(row, ROW);
            } catch (DuplicateKeyException e) {
                row.setCreateDate(null);
                jdbc.orm().update(row, true, key(key), ROW);
            }
        }
        if (deleteOnDisconnect) {
            // Read the stored timestamp to account for database timestamp precision.
            SysE4jJdbcRegData stored = jdbc.orm().queryOne(key(key), ROW);
            if (stored != null && "0".equals(stored.getDataType()) && value.equals(stored.getDataValue())) {
                ephemeral.put(key, stored.getLastUpdateDate());
            }
        } else {
            ephemeral.remove(key);
        }
    }

    @Override
    public synchronized void delete(String key) {
        jdbc.orm().delete(key(key), ROW);
        ephemeral.remove(key);
    }

    @Override
    /**
     * 使用参数化查询加载精确路径及其后代，转义路径中的 LIKE 通配符。返回前再次核对路径边界。
     */
    protected Map<String, String> snapshot(String path) {
        String prefix = prefix(path);
        String pattern = prefix.replace("!", "!!").replace("%", "!%").replace("_", "!_").replace("[", "![") + "%";
        IWhereBuild where = WhereBuild.get().sql("(data_key = ? or data_key like ? escape '!')", path, pattern)
                .select("data_key", "data_value");
        Map<String, String> values = new LinkedHashMap<>();
        for (SysE4jJdbcRegData row : jdbc.orm().query(where, ROW)) {
            String key = row.getDataKey();
            if (key.equals(path) || key.startsWith(prefix)) {
                values.put(key, row.getDataValue());
            }
        }
        return values;
    }

    private static IWhereBuild key(String key) {
        return WhereBuild.get().eq("data_key", Objects.requireNonNull(key, "key"));
    }

    @Override
    public synchronized void close() throws IOException {
        super.close();
        ephemeral.forEach((key, timestamp) -> {
            try {
                jdbc.orm().delete(key(key).eq("data_type", "0").eq("last_update_date", timestamp), ROW);
            } catch (RuntimeException e) {
                log.warn("Cannot remove JDBC registry key {}", key, e);
            }
        });
        ephemeral.clear();
    }
}
