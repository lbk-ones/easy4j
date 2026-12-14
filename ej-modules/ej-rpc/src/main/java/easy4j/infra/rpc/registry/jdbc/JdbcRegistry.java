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
package easy4j.infra.rpc.registry.jdbc;

import easy4j.infra.base.starter.env.Easy4j;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.StringJoiner;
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

    /**
     * 在独立启动入口同样遵守全局开关，禁用时连表探测和订阅轮询线程都不启动。
     * 允许时先确认注册表可用，再交给父类调度。
     *
     * @throws RegistryException 注册表初始化失败
     */
    @Override
    public synchronized void start() {
        if (Easy4j.isDbAutoDdlDisabled(null)) return;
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

    /**
     * 同步查询单个服务路径，复用批量查询和路径边界校验。
     */
    @Override
    protected Map<String, String> snapshot(String path) {
        return snapshots(List.of(path)).get(path);
    }

    /**
     * 将活跃订阅分批查询，避免逐服务访问数据库。
     */
    @Override
    protected Map<String, Map<String, String>> snapshots(Collection<String> paths) {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        List<String> ordered = new ArrayList<>(paths);
        for (int from = 0; from < ordered.size(); from += 32) {
            readBatch(ordered.subList(from, Math.min(from + 32, ordered.size())), result);
        }
        return result;
    }

    /**
     * 用参数化路径条件读取批次，并将键归入匹配的订阅。
     */
    private void readBatch(List<String> paths, Map<String, Map<String, String>> result) {
        StringJoiner conditions = new StringJoiner(" or ", "(", ")");
        List<Object> arguments = new ArrayList<>();
        Map<String, String> prefixes = new LinkedHashMap<>();
        for (String path : paths) {
            String prefix = prefix(path);
            prefixes.put(path, prefix);
            result.put(path, new LinkedHashMap<>());
            arguments.add(path);
            arguments.add(prefix.replace("!", "!!").replace("%", "!%").replace("_", "!_").replace("[", "![") + "%");
            conditions.add("(data_key = ? or data_key like ? escape '!')");
        }
        IWhereBuild where = WhereBuild.get().sql(conditions.toString(), arguments.toArray())
                .select("data_key", "data_value");
        for (SysE4jJdbcRegData row : jdbc.orm().query(where, ROW)) {
            String key = row.getDataKey();
            prefixes.forEach((path, prefix) -> {
                if (key.equals(path) || key.startsWith(prefix)) {
                    result.get(path).put(key, row.getDataValue());
                }
            });
        }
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
