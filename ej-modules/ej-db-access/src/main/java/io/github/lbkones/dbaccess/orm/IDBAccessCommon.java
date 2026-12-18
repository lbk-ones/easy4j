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
package io.github.lbkones.dbaccess.orm;

import io.github.lbkones.common.utils.EasyMap;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.orm.conditions.IWhere;

import java.io.IOException;
import java.sql.Connection;
import java.util.List;

/**
 * {@link IDBAccess} 与 {@link IDBAccessBase} 共用的数据库操作。
 * 两个入口签名完全一致且无需绑定实体的操作只在此处声明，连接和事务仍由原入口管理。
 * 依赖实体类型的操作分别声明在两个子接口中，由 {@link DBAccess} 补入实体类型。
 * Maven 编译阶段会检查两个子接口的操作是否同步，跳过测试不影响此检查。
 */
public interface IDBAccessCommon {

    /**
     * 从当前数据源获取连接。启用 Spring 事务时可能复用当前线程绑定的连接。
     *
     * @return 调用方借用的连接，使用后应按获取方式归还，事务连接通过 Spring 释放
     */
    Connection getConnection();

    /**
     * 先执行 SQL 文本，再按顺序执行脚本文件。执行器会尝试开启自动提交，
     * 不应传入需要保留事务状态的连接。
     *
     * @param connection 执行脚本的连接，为空时从当前数据源获取
     * @param ddlSql 可选的 SQL 文本，空白时跳过
     * @param path 脚本路径列表，可为空，每项优先按文件路径查找，再查类路径
     * @param isCloseConnection 是否在执行结束或失败时关闭连接，自动获取连接时应传入 true
     * @throws IOException 读取脚本文件失败
     */
    void runScript(Connection connection, String ddlSql, List<String> path,
                   boolean isCloseConnection) throws IOException;

    /**
     * 按表名查询并取首行。需要查询全表时传入未添加过滤条件的构造器。
     *
     * @param schema 表所属的模式，可为空
     * @param tableName 目标表名，空白时跳过查询
     * @param resultFieldToCame 是否将结果列名转换为小驼峰
     * @param whereBuild 查询条件，为空时跳过查询
     * @param queryRealFields 未指定查询列时，是否从数据库读取真实列名并补入构造器
     * @return 首行的列名和值，未命中时返回 null，跳过查询时返回空映射
     */
    EasyMap<String, Object> queryMapByTableName(String schema, String tableName,
                                                boolean resultFieldToCame, IWhere whereBuild,
                                                boolean queryRealFields);

    /**
     * 按表名分页查询行映射。有分页参数时先统计总数，再读取当前页。
     *
     * @param schema 表所属的模式，可为空
     * @param tableName 目标表名，空白时跳过查询
     * @param resultFieldToCame 是否将结果列名转换为小驼峰
     * @param whereBuild 查询条件，为空时跳过查询
     * @param queryRealFields 未指定查询列时，是否从数据库读取真实列名并补入构造器
     * @param page 页码及每页条数，为空时返回全部匹配记录
     * @return 包含行映射的分页结果，跳过查询时返回空分页对象
     */
    PageRes queryPageByTableName(String schema, String tableName, boolean resultFieldToCame,
                                 IWhere whereBuild, boolean queryRealFields, Page<Object> page);

    /**
     * 按表名查询所有匹配的行。需要查询全表时传入未添加过滤条件的构造器。
     *
     * @param schema 表所属的模式，可为空
     * @param tableName 目标表名
     * @param resultFieldToCame 是否将结果列名转换为小驼峰
     * @param whereBuild 查询条件，为空时跳过查询
     * @param queryRealFields 未指定查询列时，是否从数据库读取真实列名并补入构造器
     * @return 按查询顺序排列的行映射，跳过查询时返回空列表
     */
    List<EasyMap<String, Object>> queryMapListByTableName(String schema, String tableName,
                                                          boolean resultFieldToCame, IWhere whereBuild,
                                                          boolean queryRealFields);
}
