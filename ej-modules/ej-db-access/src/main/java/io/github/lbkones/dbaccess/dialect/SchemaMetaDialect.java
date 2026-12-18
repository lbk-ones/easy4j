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
package io.github.lbkones.dbaccess.dialect;

import io.github.lbkones.dbaccess.dll.op.meta.*;

import jakarta.annotation.Nullable;
import java.sql.SQLException;
import java.util.List;

public interface SchemaMetaDialect {

    /**
     * 主要版本号
     *
     * @return
     */
    int getMajorVersion();

    /**
     * 获取当前连接对应的实际数据库产品。
     *
     * @return 包括变种在内的产品标识，复用通用语法时可通过 DatabaseVariants 获取基础类型
     */
    String getDbType();

    /**
     * 次要版本号
     *
     * @return
     */
    int getMinorVersion();

    /**
     * 版本号 可能有版本的详细描述信息
     *
     * @return
     */
    String getProductVersion();

    /**
     * 获取所有 表/视图 结构
     *
     * @return
     */
    List<TableMetadata> getAllTableInfo();

    /**
     * 根据tableType来查询表 TABLE/VIEW
     *
     * @param tableNamePattern 可以为空
     * @param tableType        表类型 说明：典型的类型包括"TABLE"（表）、"VIEW"（视图）、"SYSTEM TABLE"（系统表）、 "GLOBAL TEMPORARY"（全局临时表）、"LOCAL TEMPORARY"（本地临时表）、 "ALIAS"（别名）、"SYNONYM"（同义词）等
     * @return
     */
    List<TableMetadata> getAllTableInfoByTableType(@Nullable String tableNamePattern, String[] tableType);

    List<TableMetadata> getAllTableInfoByTableTypeNoCache(@Nullable String tableNamePattern, String[] tableType);

    /**
     * 根据表名称获取 表/视图 信息
     *
     * @param tableNamePattern
     * @return
     */
    List<TableMetadata> getTableInfos(String tableNamePattern);

    /**
     * 根据数据库名称，schema名称，表名称，表类型 获取 表/视图 信息
     *
     * @param catLog           catlog
     * @param schema           schema
     * @param tableNamePattern 表名
     * @param isCache          是否缓存
     * @param tableType        表类型 说明：典型的类型包括"TABLE"（表）、"VIEW"（视图）、"SYSTEM TABLE"（系统表）、 "GLOBAL TEMPORARY"（全局临时表）、"LOCAL TEMPORARY"（本地临时表）、 "ALIAS"（别名）、"SYNONYM"（同义词）等
     * @return List<io.github.lbkones.dbaccess.dynamic.dll.op.meta.TableMetadata>
     */
    List<TableMetadata> getAllTableInfo(String catLog,String schema, String tableNamePattern, boolean isCache, String[] tableType);

    /**
     * 根据表名称获取 表/视图 中的字段信息
     *
     * @author bokun.li
     * @date 2025/8/23
     */
    List<DatabaseColumnMetadata> getColumns(String catLog, String schema, String tableName);

    /**
     * 查字段信息，不查缓存，直查
     *
     * @param catLog
     * @param schema
     * @param tableName
     * @return
     * @throws SQLException
     */
    List<DatabaseColumnMetadata> getColumnsNoCache(String catLog, String schema, String tableName) throws SQLException;

    /**
     * 查字段信息，不查缓存，直查
     *
     * @param catLog
     * @param schema
     * @param tableName
     * @return
     * @throws SQLException
     */
    List<DatabaseColumnMetadata> getColumnsNoCacheQuiet(String catLog, String schema, String tableName);

    /**
     * 根据表名称获取 表/视图 中的主键信息
     *
     * @author bokun.li
     * @date 2025/8/23
     */
    List<PrimaryKeyMetadata> getPrimaryKes(String catLog, String schema, String tableName);

    /**
     * 读取表结构快照所需的主键。已有第三方方言默认使用原查询入口，内置方言跳过缓存。
     *
     * @param catalog JDBC 目录，可为空
     * @param schema 模式名，可为空
     * @param tableName 已去除标识符引号的实际表名
     * @return 按键列元数据记录的主键，无主键时返回空列表
     * @throws SQLException 当前连接读取失败
     */
    default List<PrimaryKeyMetadata> getPrimaryKeysNoCache(String catalog, String schema, String tableName)
            throws SQLException {
        return getPrimaryKes(catalog, schema, tableName);
    }

    /**
     * 获取表索引信息
     *
     * @param catLog
     * @param schema
     * @param tableName
     * @return
     */
    List<IndexInfoMetaInfo> getIndexInfos(String catLog, String schema, String tableName);

    /**
     * 为结构预览和复制读取索引，已有方言默认使用原有查询入口。
     *
     * @param catalog JDBC 目录，可为空
     * @param schema 模式名，可为空
     * @param tableName 已去除标识符引号的实际表名
     * @return 当前表的索引信息，无索引时为空列表
     * @throws SQLException 索引信息不可读取
     */
    default List<IndexInfoMetaInfo> getIndexInfosNoCache(String catalog, String schema, String tableName)
            throws SQLException {
        return getIndexInfos(catalog, schema, tableName);
    }

    /**
     * 预览及复制表结构时，允许兼容协议的驱动补足缺失的元数据，默认保留 JDBC 原值。
     *
     * @param table 本次查询新建的普通表元数据，可原地补充
     * @param columns 当前快照的列，可更新其中的列属性
     * @throws SQLException 厂商特有的元数据读取失败
     */
    default void completeTableMetadata(TableMetadata table, List<DatabaseColumnMetadata> columns) throws SQLException {
    }

    /**
     * 获取所有的数据库，有些数据库能否完全获取所有数据库，取决于获取连接的用户权限
     *
     * @return
     */
    List<CatalogMetadata> getCataLogs();

    /**
     * 获取当前数据库的schema信息，如果catlog为空代表查询所有的
     *
     * @return
     */
    List<SchemaMetadata> getSchemas(String catLog);

    /**
     * SchemaMetaDialect里面的方法 执行完毕之后是否关闭连接
     *
     * @param flag
     */
    void setCloseConnection(boolean flag);

}
