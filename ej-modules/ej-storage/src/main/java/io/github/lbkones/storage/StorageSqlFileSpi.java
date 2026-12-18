package io.github.lbkones.storage;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.dbaccess.SqlFileSpi;

import java.util.List;

/**
 * 将托管文件实体接入主库的 DynamicDDL 建表流程，供 Flyway 前置和普通启动共用。
 * 无状态，不创建客户端或持有数据库连接。
 */
public final class StorageSqlFileSpi implements SqlFileSpi {

    /**
     * 仅在配置了存储且未关闭元数据时选择文件表。
     *
     * @return 当前应用需要的实体组
     */
    @Override
    public List<SqlFileEnums> collect() {
        var storage = Easy4j.getEjSysProperties().getStorage();
        return storage.configured() && storage.isMetadataEnabled() ? List.of(SqlFileEnums.DB_STORAGE) : List.of();
    }

    /**
     * 按请求提供 ORM 实体映射，不干预其他模块建表。
     *
     * @param item 需要初始化的实体组
     * @return 文件表实体或空列表
     */
    @Override
    public List<Class<?>> models(SqlFileEnums item) {
        return item == SqlFileEnums.DB_STORAGE ? List.of(StorageFileRecord.class) : List.of();
    }
}
