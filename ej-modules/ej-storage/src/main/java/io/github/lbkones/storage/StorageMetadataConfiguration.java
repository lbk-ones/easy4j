package io.github.lbkones.storage;

import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.context.api.storage.FileStorage;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.SqlFileEnums;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcOperations;

import javax.sql.DataSource;
import java.util.List;

/**
 * 有主库时补充文件登记和内部服务。无 JDBC 的轻量应用只装配底层管理器。
 */
@AutoConfiguration(after = StorageAutoConfiguration.class, afterName = {
        "io.github.lbkones.dbaccess.Config",
        "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration"
})
@ConditionalOnClass(JdbcOperations.class)
@ConditionalOnBean({StorageManager.class, DataSource.class})
@ConditionalOnProperty(name = "easy4j.storage.metadata-enabled", havingValue = "true", matchIfMissing = true)
public class StorageMetadataConfiguration {

    /**
     * 使用框架实体组初始化元信息表，Flyway 已提前初始化时由 ORM 去重。
     *
     * @param source 主数据源
     * @param environment 用于检查全局 DDL 开关
     * @return 在普通单例装配完成后执行的建表回调
     */
    @Bean
    public SmartInitializingSingleton storageSchemaInitialization(DataSource source, Environment environment) {
        return () -> {
            if (!Easy4j.isDbAutoDdlDisabled(environment)) {
                OrmInternal.initDb(source, List.of(SqlFileEnums.DB_STORAGE));
            }
        };
    }

    /**
     * 为当前应用创建托管服务，保持自定义实现的优先级。
     *
     * @param stores 本应用存储集合
     * @param source 主数据源
     * @param properties 存储参数
     * @return 将在上下文刷新阶段自动注册的文件服务
     */
    @Bean
    @ConditionalOnMissingBean(FileStorage.class)
    public ManagedFileStorage managedFileStorage(StorageManager stores, DataSource source, EjSysProperties properties) {
        return new ManagedFileStorage(stores, source, properties.getStorage().getRedirectSeconds());
    }
}
