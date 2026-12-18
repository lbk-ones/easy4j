package io.github.lbkones.dbaccess.dialect.impl;

import io.github.lbkones.dbaccess.dll.StarRocksFieldType;

import java.sql.Connection;

/**
 * 将 StarRocks 的原生字段类型接入 MySQL 协议的 ORM 和元数据适配。
 * 方言与一次操作借用的连接绑定，由调用者归还连接。
 */
public class StarRocksDialect extends AbstractDistributedMysqlDialect {

    /**
     * 使用指定连接和 StarRocks 类型枚举创建方言。
     *
     * @param connection 当前 JDBC 连接，由调用方管理
     */
    public StarRocksDialect(Connection connection) {
        super(connection, StarRocksFieldType::getFromDataType);
    }
}
