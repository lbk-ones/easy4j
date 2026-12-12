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
package easy4j.infra.flyway;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.system.SystemUtil;
import easy4j.infra.base.properties.DataSourceProperties;
import easy4j.infra.base.properties.DynamicDataSourceProperties;
import easy4j.infra.base.properties.EjSysProperties;
import easy4j.infra.base.starter.env.AbstractEasy4jEnvironment;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.enums.DbType;
import easy4j.infra.common.utils.SqlType;
import io.github.lbkones.pure.system.SysConstant;
import easy4j.infra.dbaccess.OrmInternal;
import easy4j.infra.dbaccess.TempDataSource;
import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;

import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 先为主库准备内置表，再依次修复和执行主库、各动态数据源的迁移脚本。
 *
 * @author bokun.li
 * @date 2025-07-28
 */
@Slf4j
public class Easy4jFlywayMigrationStrategy implements FlywayMigrationStrategy {

    /**
     * 同一 Flyway 配置的数据源负责建表和迁移，避免单独解析 URL 后丢失自定义连接参数。
     * 框架表属于主库，不复制到独立的动态业务库。
     *
     * @param flyway Spring Boot 创建的主库迁移实例
     * @throws IllegalStateException 内置表初始化失败，迁移不会继续执行
     */
    @Override
    public void migrate(Flyway flyway) {
        try {
            long ddlStart = System.nanoTime();
            OrmInternal.exeAll(flyway.getConfiguration().getDataSource());
            log.info(LogUtil.compact("内置 SQL 初始化耗时 {}ms"), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - ddlStart));
            repairAndMigrate(flyway, "primary");

            dynamicDataSourceMigrate();

        } catch (Exception e) {
            log.error("flyway 出现异常",e);
            if (e instanceof FlywayValidateException) {
                boolean checkSumDisabled = Easy4j.getProperty(SysConstant.EASY4J_FLYWAY_CHECKSUM_DISABLED, boolean.class, true);
                /*
                 * 开发环境或显式关闭校验时，仅允许忽略脚本校验和不一致。
                 */
                if (!SystemUtil.getOsInfo().isLinux() || checkSumDisabled) {
                    String message = e.getMessage();
                    if (StrUtil.contains(message, "Migration checksum mismatch")) {
                        Easy4j.error(LogUtil.compact("flyway localhost not checksum"));
                        return;
                    }
                }
            }
            throw e;
        }
    }

    /**
     * 在迁移前修复历史记录，并在异常退出时保留耗时日志。
     *
     * @param flyway 当前目标库的迁移实例
     * @param dataSourceName 日志标识
     */
    private static void repairAndMigrate(Flyway flyway, String dataSourceName) {
        long start = System.nanoTime();
        try {
            flyway.repair();
            flyway.migrate();
        } finally {
            log.info(LogUtil.compact("Flyway 数据源 {} 处理耗时 {}ms"), dataSourceName,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        }
    }

    /**
     * 多数据源flyway迁移方案
     */
    private static void dynamicDataSourceMigrate() {
        EjSysProperties ejSysProperties = Easy4j.getEjSysProperties();
        DynamicDataSourceProperties dynamicDataSource = ejSysProperties.getDynamicDataSource();
        if (dynamicDataSource != null && dynamicDataSource.isEnabled()) {
            log.info(LogUtil.compact("Multi data source migration rules: classpath:db/{datasource-name}/migrate/{datasource-type}/{flyway-sql-version-name}.sql"));
            Map<String, DataSourceProperties> datasource = dynamicDataSource.getDatasource();
            if (ListTs.isEmpty(datasource)) {
                return;
            }
            log.info(LogUtil.compact("dynamic datasource is enabled so begin detect migrate sql files!"));
            for (Map.Entry<String, DataSourceProperties> entry : datasource.entrySet()) {
                String dataSourceName = entry.getKey();
                if (StrUtil.isBlank(dataSourceName)) {
                    continue;
                }
                DataSourceProperties value = entry.getValue();
                if (value == null) continue;
                String oldUrl = value.getUrl();
                String url = AbstractEasy4jEnvironment.getUrl(oldUrl);
                if (StrUtil.isBlank(url)) continue;
                String username = StrUtil.blankToDefault(value.getUsername(), AbstractEasy4jEnvironment.getUsername(oldUrl));
                String password1 = StrUtil.blankToDefault(value.getPassword(), AbstractEasy4jEnvironment.getPassword(oldUrl));
                String dataTypeByUrl = SqlType.getDataTypeByUrl(url);
                String driverClassNameByUrl = SqlType.getDriverClassNameByUrl(url);
                DbType dbType = DbType.getDbType(dataTypeByUrl);
                if (dbType == DbType.OTHER) continue;
                String s = "classpath:db/" + dataSourceName + "/migration/" + dbType.getDb();
                String historyTableName = "sys_flyway_" + dataSourceName + "_history";
                log.info(LogUtil.compact("dynamic datasource 【" + s + "】 begin migrate history table is： " + historyTableName));
                TempDataSource tempDataSource1 = new TempDataSource(driverClassNameByUrl, url, username, password1);
                Flyway load = Flyway.configure()
                        .locations(s)
                        .dataSource(tempDataSource1)
                        .table(historyTableName)
                        .baselineVersion("0")
                        .baselineOnMigrate(true)
                        .validateOnMigrate(false)
                        .outOfOrder(true)
                        .load();
                repairAndMigrate(load, dataSourceName);
            }
        }else{
            log.info(LogUtil.compact("The flyway multi data source migration rule can be enabled, and the value of easy4j.dynamic data-source.enabled needs to be set to true"));
        }
    }
}
