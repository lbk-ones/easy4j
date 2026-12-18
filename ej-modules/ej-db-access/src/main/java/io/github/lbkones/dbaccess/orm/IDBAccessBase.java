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
import io.github.lbkones.dbaccess.orm.conditions.IUpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.IWhere;

import java.io.Serializable;
import java.util.List;

/**
 * 绑定实体类型的 ORM 入口，供独立的 {@link DBAccess} 实例和 Spring Mapper 使用。
 * 与 {@link IDBAccess} 按操作一一对应，由绑定对象提供实体类型，保留旧版更新重载。
 * 两端签名完全相同的操作统一声明在 {@link IDBAccessCommon}。
 *
 * @param <T> 创建实例或声明 Mapper 时绑定的实体类型
 * @author bokun.li
 * @version 2.1.5
 * @since 2.1.4
 */
public interface IDBAccessBase<T> extends IDBAccessCommon {

    /**
     * 写入一条数据
     *
     * @param params 要写入的数据
     * @return 写入后的数据
     */
    T save(T params);

    /**
     * 写入多条数据
     *
     * @param params 参数
     * @return 写入后的数据
     */
    List<T> save(Iterable<T> params);

    /**
     * 以jdbcBatch的形式去写入，不带数据库自动回写
     * @param params 参数
     * @param batchSize 批量条数如果不设置则默认200条
     * @return 返回写入的条数
     */
    int batchSave(Iterable<T> params,int batchSize);

    /**
     * 以jdbcBatch的形式去写入，不带数据库自动回写
     * @param params 参数
     * @return 返回写入的条数
     */
    int batchSave(Iterable<T> params);

    /**
     * 根据条件删除
     *
     * @param whereBuild 条件构造器
     * @return 删除的条数
     */
    int delete(IWhere whereBuild);

    /**
     * 删除所有
     *
     * @return
     */
    int deleteAll();


    /**
     * 根据主键删除数据
     *
     * @param params 对象实例
     * @return 删除条数
     */
    int deleteById(T params);

    /**
     * 根据主键删除直接传入主键，只适用于单主键那种表
     *
     * @param primaryKey 主键的值 可以传入 Wd包装类
     * @return 受影响的条数
     */
    int deleteByPrimaryKey(Serializable primaryKey);

    /**
     * 根据主键批量删除
     *
     * @param ids   主键
     * @return 删除的条数
     */
    int deleteByIds(Iterable<T> ids);


    /**
     * 根据主键更新
     *
     * @param params     要更新的参数
     * @param isSkipNull 是否更新null值
     * @param whereBuild 条件构造器
     * @return 更新影响条数
     */
    int update(T params, boolean isSkipNull, IWhere whereBuild);

    /**
     * 使用IWhere进行更新
     *
     * @param updateBuild 更新构造器
     * @return 受影响条数
     */
    int update(IUpdateBuild updateBuild);

    /**
     * 接受与 IDBAccess 相同的更新条件，包括 Lambda 更新构造器。
     * 保留旧实现的二进制兼容性，原有实现可继续处理普通更新构造器。
     *
     * @param updateBuild 带赋值和过滤条件的构造器，为空时不更新
     * @return 受影响行数
     * @throws IllegalArgumentException 条件没有提供更新构造器
     */
    default int update(IWhere updateBuild) {
        if (updateBuild == null) return 0;
        return update(updateBuild.getUpdate()
                .orElseThrow(() -> new IllegalArgumentException("需要包含 SET 字段的更新构造器")));
    }

    /**
     * 根据主键更新
     *
     * @param params     要更新的参数
     * @param isSkipNull 是否更新null值
     * @return 更新影响条数
     */
    int updateById(T params, boolean isSkipNull);


    /**
     * 根据主键批量更新
     *
     * @param params     要更新的集合
     * @param isSkipNull 是否更新null值
     * @return 更新影响条数
     */
    int updateByIds(Iterable<T> params, boolean isSkipNull);


    /**
     * 批量动态更新（循环更新），会跟据主键去更新
     *
     * @param value      map集合
     * @param tableName  tableName
     * @param schema     schema
     * @param isSkipNull 是否更新null值
     * @return int
     */
    int dynamicUpdate(List<EasyMap<String, Object>> value, String tableName, String schema, boolean isSkipNull);


    /**
     * 批量动态写入
     *
     * @param value
     * @param tableName
     * @param schema
     * @return
     */
    int dynamicSave(List<EasyMap<String, Object>> value, String tableName, String schema);

    /**
     * 可以连表的复杂查询
     *
     * @param sql   join条件构造器
     * @return 对象集合
     */
    List<T> queryJoin(SqlWrapper sql);

    /**
     * 可以连表的复杂查询 (分页)
     * 不传page则效果和queryJoin没区别
     *
     * @param sql   join条件构造器
     * @return
     */
    PageRes queryPageJoin(SqlWrapper sql, Page<T> page);


    /**
     * 可以连表的复杂查询
     *
     * @param sql               带占位符的sql
     * @param resultFieldToCame 是否将返回map中的key转为驼峰
     * @return 对象集合
     */
    List<EasyMap<String, Object>> queryMapJoin(SqlWrapper sql, boolean resultFieldToCame);

    /**
     * 使用预编译 SQL 查询结果列表。命名参数允许重复引用，非空集合或数组按元素展开，字节数组按单个值绑定。
     *
     * @param sql 由应用控制的查询语句，在同一条语句中只使用问号或 {@code :name} 中的一种
     * @param args 按问号顺序传入的值，或包含全部命名参数的单个 Map，允许显式传入空值
     * @return 按查询顺序排列的结果，无记录时返回空列表
     * @throws AccessException 命名参数缺失、集合为空或混用两种占位符
     */
    List<T> query(String sql, Object... args);

    /**
     * 使用预编译 SQL 读取首行。命名参数允许重复引用，非空集合或数组按元素展开，字节数组按单个值绑定。
     *
     * @param sql 由应用控制的查询语句，在同一条语句中只使用问号或 {@code :name} 中的一种
     * @param args 按问号顺序传入的值，或包含全部命名参数的单个 Map，允许显式传入空值
     * @return 首行的映射结果，无记录时返回 null
     * @throws AccessException 命名参数缺失、集合为空或混用两种占位符
     */
    T queryOne(String sql, Object... args);

    /**
     * 使用预编译 SQL 查询列名到值的映射。命名参数允许重复引用，非空集合或数组按元素展开，字节数组按单个值绑定。
     *
     * @param sql 由应用控制的查询语句，在同一条语句中只使用问号或 {@code :name} 中的一种
     * @param resultFieldToCame 为真时将结果键转换为驼峰命名
     * @param args 按问号顺序传入的值，或包含全部命名参数的单个 Map，允许显式传入空值
     * @return 按行排列的映射列表，无记录时返回空列表
     * @throws AccessException 命名参数缺失、集合为空或混用两种占位符
     */
    List<EasyMap<String, Object>> queryMapListBySql(String sql, boolean resultFieldToCame, Object... args);

    /**
     * 根据条件构造器来查询结果集合
     *
     * @param whereBuild 条件构造器
     * @return 对象集合
     */
    List<T> query(IWhere whereBuild);

    /**
     * 查询所有
     *
     * @return
     */
    List<T> queryAll();


    /**
     * 根据条件构造器来查询单个结果
     *
     * @param whereBuild 条件构造器
     * @return T
     */
    T queryOne(IWhere whereBuild);

    /**
     * 查询数量
     *
     * @param whereBuild 条件构造器
     * @return 总数
     */
    long count(IWhere whereBuild);

    /**
     * 是否存在
     *
     * @param whereBuild 条件构造器
     * @return boolean
     */
    boolean exists(IWhere whereBuild);

    /**
     * 根据条件构造器来查询单个结果,以map形式返回
     *
     * @param whereBuild 条件构造器
     * @param toCamel    是否转为驼峰
     * @return T
     */
    EasyMap<String, Object> queryOneMap(IWhere whereBuild, boolean toCamel);

    /**
     * 根据条件构造器来分页查询结果集合
     *
     * @param whereBuild 条件构造器
     * @param page       分页传参
     * @return T
     */
    PageRes queryPage(IWhere whereBuild, Page<T> page);

    /**
     * 根据ID查询
     *
     * @param param
     * @return 返回结果
     */
    T queryById(T param);

    /**
     * 根据ID的值查询 只适用于单主键那种表
     *
     * @param primaryKey 可以传入 Wd包装类
     * @return 返回结果
     */
    T queryByPrimaryKey(Serializable primaryKey);

    /**
     * 截断表
     * @return 返回受影响条数
     */
    int truncate();


    /**
     * 根据主键批量删除 (使用jdbc Batch 模式来删除)
     *
     * @param primaryKeys 主键
     * @return 删除的条数
     */
    int batchDeleteByPrimaryKeys(Iterable<? extends Serializable> primaryKeys);

    /**
     * 根据主键批量删除 (使用jdbc Batch 模式来删除)
     *
     * @param primaryKeys 主键
     * @param batchSize   批处理大小
     * @return 删除的条数
     */
    int batchDeleteByPrimaryKeys(Iterable<? extends Serializable> primaryKeys, int batchSize);

    /**
     * 以单列主键分批执行相同的更新。保留调用方过滤条件，按 AND 合并主键及插件约束。
     * 驱动未提供精确行数时，按每条成功命令影响一行计数。
     *
     * @param updateBuild 包含赋值和可选过滤条件的更新构造器
     * @param primaryKeys 主键集合，按值去重，元素不能为空
     * @return 累计更新条数
     * @throws AccessException 主键定义、键值或批次大小不合法
     */
    int batchUpdateByPrimaryKeys(IWhere updateBuild, Iterable<? extends Serializable> primaryKeys);

    /**
     * 以单列主键分批执行相同的更新。保留调用方过滤条件，按 AND 合并主键及插件约束。
     * 驱动未提供精确行数时，按每条成功命令影响一行计数。
     *
     * @param updateBuild 包含赋值和可选过滤条件的更新构造器
     * @param primaryKeys 主键集合，按值去重，元素不能为空
     * @param batchSize 每批最大命令数，必须大于零
     * @return 累计更新条数
     * @throws AccessException 主键定义、键值或批次大小不合法
     */
    int batchUpdateByPrimaryKeys(IWhere updateBuild, Iterable<? extends Serializable> primaryKeys, int batchSize);

}
