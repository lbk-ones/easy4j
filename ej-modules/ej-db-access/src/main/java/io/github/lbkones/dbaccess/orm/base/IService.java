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
package io.github.lbkones.dbaccess.orm.base;

import io.github.lbkones.common.utils.EasyMap;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.orm.AccessException;
import io.github.lbkones.dbaccess.orm.AccessUtils;
import io.github.lbkones.dbaccess.orm.IDBAccessBase;
import io.github.lbkones.dbaccess.orm.SqlWrapper;
import io.github.lbkones.dbaccess.orm.conditions.FUpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.FWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.IWhere;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.transaction.annotation.Transactional;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;

/**
 * 业务接口继承此契约即可复用类型化 Mapper 的读写能力。单条新增返回回填后的实体，
 * 修改和删除返回影响行数，供业务层判断记录不存在或乐观锁冲突。
 * 每次调用使用独立条件对象，连接、插件和事务参与方式由绑定的 Mapper 管理。
 * 批量写入通过 Spring 事务代理调用时加入当前事务，跨多个方法的原子性由业务入口保证。
 *
 * @param <T> Mapper 绑定的表实体，不能用接口返回模型代替
 */
public interface IService<T> {

    /**
     * 取得当前服务绑定的 Mapper，供业务组合查询复用。
     *
     * @return 非空的类型化 Mapper
     */
    IDBAccessBase<T> getBaseMapper();

    /**
     * 取得实际持久化类型，供构造 Lambda 条件和解析主键使用。
     *
     * @return 已绑定的实体类
     */
    Class<T> getEntityClass();

    /**
     * 创建本次查询独占的条件，使用实体访问器引用字段。
     *
     * @return 未附加任何过滤的查询构造器
     */
    default FWhereBuild<T> lambdaQuery() {
        return FWhereBuild.get(getEntityClass());
    }

    /**
     * 创建本次修改独占的条件，调用方需补充赋值和过滤条件。
     *
     * @return 空的更新构造器
     */
    default FUpdateBuild<T> lambdaUpdate() {
        return FUpdateBuild.get(getEntityClass());
    }

    /**
     * 新增单条记录，沿用 Mapper 的生成键回填规则。
     *
     * @param entity 待写入实体，为空时跳过
     * @return 写入后的实体，输入为空时返回空
     */
    default T save(T entity) {
        return getBaseMapper().save(entity);
    }

    /**
     * 通过 JDBC 批处理插入，不回填自增主键。
     *
     * @param entities 要写入的实体集合
     * @return 影响行数，集合为空时返回零
     */
    @Transactional(rollbackFor = Exception.class)
    default int saveBatch(Iterable<T> entities) {
        return getBaseMapper().batchSave(entities);
    }

    /**
     * 按指定批次插入，不回填生成键。需要逐条回填时调用 Mapper 的集合保存方法。
     *
     * @param entities 要写入的实体集合
     * @param batchSize 每批最大记录数，必须为正数
     * @return 影响行数，集合为空时返回零
     * @throws AccessException 有数据且批次大小非法
     */
    @Transactional(rollbackFor = Exception.class)
    default int saveBatch(Iterable<T> entities, int batchSize) {
        return getBaseMapper().batchSave(entities, batchSize);
    }

    /**
     * 根据单列主键查询，复合主键使用 Mapper 的实体查询入口。
     *
     * @param id 主键值，允许为空
     * @return 匹配实体，未找到或主键为空时返回空
     */
    default T getById(Serializable id) {
        return getBaseMapper().queryByPrimaryKey(id);
    }

    /**
     * 对单列主键执行一次 IN 查询，保留 Mapper 的租户及逻辑删除过滤。
     * 结果由数据库排序，不按输入顺序复制重复记录。
     *
     * @param ids 主键集合，大小需满足数据库的参数上限
     * @return 匹配记录，空集合直接返回空列表
     * @throws AccessException 主键定义不唯一或集合包含空键
     */
    default List<T> listByIds(Collection<? extends Serializable> ids) {
        if (ListTs.isEmpty(ids)) {
            return List.of();
        }
        if (ids.stream().anyMatch(id -> Wd.value(id) == null)) {
            throw new AccessException("主键集合包含空值");
        }
        String column = AccessUtils.singlePrimaryKeyColumn(getEntityClass());
        return list(WhereBuild.get().in(column, ids));
    }

    /**
     * 只取第一条结果，多条匹配时由调用方提供确定的排序。
     *
     * @param where 本次查询的筛选条件
     * @return 匹配实体，条件为空引用或未匹配时返回空
     */
    default T getOne(IWhere where) {
        return getBaseMapper().queryOne(where);
    }

    /**
     * 查询当前插件约束下的所有记录，适合数据量有限的表。
     *
     * @return 可见实体列表
     */
    default List<T> list() {
        return getBaseMapper().queryAll();
    }

    /**
     * 按筛选条件和排序查询。
     *
     * @param where 本次查询的条件，空引用不执行查询
     * @return 匹配实体列表，无匹配时为空列表
     */
    default List<T> list(IWhere where) {
        return getBaseMapper().query(where);
    }

    /**
     * 统计当前插件约束下的全部记录。
     *
     * @return 可见记录总数
     */
    default long count() {
        return count(WhereBuild.get());
    }

    /**
     * 按业务条件统计可见记录。
     *
     * @param where 本次统计的筛选条件
     * @return 匹配数，条件为空引用时返回零
     */
    default long count(IWhere where) {
        return getBaseMapper().count(where);
    }

    /**
     * 检查是否存在匹配记录。
     *
     * @param where 本次查询的筛选条件
     * @return 条件为空引用或没有匹配记录时返回假
     */
    default boolean exists(IWhere where) {
        return getBaseMapper().exists(where);
    }

    /**
     * 按当前可见范围分页，不附加业务筛选。
     *
     * @param page 页码从一开始，每页条数为正数
     * @return 包含总数和当前页记录的分页结果
     */
    default PageRes page(Page<T> page) {
        return page(page, WhereBuild.get());
    }

    /**
     * 先统计匹配行数再查询当前页。跨页读取时应指定稳定排序。
     *
     * @param page 页码从一开始，每页条数为正数
     * @param where 本次查询的条件及排序
     * @return 分页结果，任一参数为空引用时返回空页
     */
    default PageRes page(Page<T> page, IWhere where) {
        return getBaseMapper().queryPage(where, page);
    }

    /**
     * 按完整主键做局部更新，忽略空属性。
     *
     * @param entity 带主键和待更新属性的实体
     * @return 影响行数，主键不完整时返回零
     */
    default int updateById(T entity) {
        return updateById(entity, true);
    }

    /**
     * 按完整主键更新，显式决定是否把空属性写入数据库。
     *
     * @param entity 带主键的实体
     * @param skipNull 为真时跳过空属性，为假时允许清空列
     * @return 影响行数，主键不完整时返回零
     */
    default int updateById(T entity, boolean skipNull) {
        return getBaseMapper().updateById(entity, skipNull);
    }

    /**
     * 逐条按各自的完整主键更新非空属性，跳过空实体和主键缺失的记录。
     *
     * @param entities 携带各自主键和修改内容的实体集合
     * @return 累计影响行数，空集合返回零
     */
    @Transactional(rollbackFor = Exception.class)
    default int updateBatchById(Iterable<T> entities) {
        return getBaseMapper().updateByIds(entities, true);
    }

    /**
     * 用同一实体的非空属性更新满足条件的记录。
     *
     * @param entity 保存赋值内容的实体，主键过滤需要另行声明
     * @param where 本次更新的过滤条件
     * @return 影响行数
     * @throws AccessException 没有提供过滤条件
     */
    default int update(T entity, IWhere where) {
        requireFilter(where);
        return getBaseMapper().update(entity, true, where);
    }

    /**
     * 按更新构造器修改匹配记录，支持普通及 Lambda 形式。
     *
     * @param update 包含赋值及过滤条件的更新构造器
     * @return 影响行数
     * @throws AccessException 缺少更新构造器、赋值或过滤条件
     */
    default int update(IWhere update) {
        requireFilter(update == null ? null : update.getUpdate().orElse(null));
        return getBaseMapper().update(update);
    }

    /**
     * 按单列主键删除，逻辑删除由已启用的插件处理。
     *
     * @param id 主键值
     * @return 影响行数，主键为空或没有匹配时返回零
     */
    default int removeById(Serializable id) {
        return getBaseMapper().deleteByPrimaryKey(id);
    }

    /**
     * 按单列主键批量删除，Mapper 对重复键去重。
     *
     * @param ids 要删除的主键集合
     * @return 累计影响行数，空集合返回零
     * @throws AccessException 主键定义不唯一或集合包含空键
     */
    @Transactional(rollbackFor = Exception.class)
    default int removeByIds(Iterable<? extends Serializable> ids) {
        return getBaseMapper().batchDeleteByPrimaryKeys(ids);
    }

    /**
     * 删除满足业务过滤条件的记录，保留插件约束。
     *
     * @param where 删除条件，不能仅有排序或选择列
     * @return 影响行数
     * @throws AccessException 没有提供过滤条件
     */
    default int remove(IWhere where) {
        requireFilter(where);
        return getBaseMapper().delete(where);
    }

    /**
     * 在调用 Mapper 前拒绝空条件，避免可选过滤项全部跳过后修改整表。
     *
     * @param where 已提取的查询或更新构造器
     * @throws AccessException 条件为空或所有子组均无过滤
     */
    private static void requireFilter(IWhere where) {
        if (!hasFilter(where)) {
            throw new AccessException("条件更新和删除必须提供业务过滤条件");
        }
    }

    /**
     * 递归检查条件组，忽略排序、投影和空的嵌套组。原生表达式的语义由调用方保证。
     *
     * @param where 当前条件组，可为空
     * @return 当前组或任一子组包含非空过滤表达式时返回真
     */
    private static boolean hasFilter(IWhere where) {
        if (where == null) {
            return false;
        }
        return where.getWhere().map(group ->
                group.getConditions().stream().anyMatch(item -> StrUtil.isNotBlank(item.getColumn()))
                        || group.getSubBuilders().stream().anyMatch(IService::hasFilter)
        ).orElse(false);
    }

    /**
     * 联表查询当前实体，关联表的筛选由调用方声明。
     *
     * @param sql 本次调用独占的联表条件
     * @return 按实体字段映射的结果
     */
    default List<T> queryJoin(SqlWrapper sql) {
        return getBaseMapper().queryJoin(sql);
    }

    /**
     * 对联表结果分页并统计关联后的行数。
     *
     * @param sql 本次调用独占的联表条件
     * @param page 页码从一开始的分页参数
     * @return 联表分页结果
     */
    default PageRes queryPageJoin(SqlWrapper sql, Page<T> page) {
        return getBaseMapper().queryPageJoin(sql, page);
    }

    /**
     * 查询跨表投影，重名列需声明唯一别名。
     *
     * @param sql 本次调用独占的联表条件
     * @param toCamel 是否将结果键转为驼峰格式
     * @return 每行对应一个字段映射
     */
    default List<EasyMap<String, Object>> queryMapJoin(SqlWrapper sql, boolean toCamel) {
        return getBaseMapper().queryMapJoin(sql, toCamel);
    }
}
