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

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.common.utils.EasyMap;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.jdbc.BoundSql;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import io.github.lbkones.dbaccess.helper.DDlHelper;
import io.github.lbkones.dbaccess.orm.conditions.*;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import lombok.Getter;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.Serializable;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;

public class DBAccessImpl implements IDBAccess {

    @Getter
    private final AccessUtils accessUtils;

    public DBAccessImpl(AccessConfig accessConfig) {
        this.accessUtils = new AccessUtils(accessConfig);
        DataSource dataSource = accessConfig.getDataSource();
        if (dataSource == null) {
            throw new AccessException("datasource is not allow null!");
        }
    }


    @Override
    public Connection getConnection() {
        return accessUtils.getConnection();
    }

    @Override
    public void runScript(Connection connection, String ddlSql, List<String> path, boolean isCloseConnection) throws IOException {
        DDlHelper.execDDL(connection == null ? getConnection() : connection, ddlSql, path, isCloseConnection);
    }

    @Override
    public <T> T save(T params, Class<T> clazz) {
        if (params == null) return null;
        if (clazz == null) return null;
        Access<T> tAccess = new Access<T>()
                .setParam(params)
                .setClazz(clazz)
                .setOperateType(OperateType.INSERT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            accessUtils.resolveContext(e, false);
            return ListTs.get(e.getParams(), 0);
        });
    }

    private <T, R> R exeCallback(RuntimeContext<T> access, Function<RuntimeContext<T>, R> function) {
        try {
            return function.apply(access);
        } finally {
            accessUtils.releaseConnection(access);
        }
    }

    @Override
    public <T> List<T> save(Iterable<T> params, Class<T> clazz) {
        List<T> empty = new ArrayList<>();
        if (ListTs.isEmpty(params)) return empty;
        if (clazz == null) return empty;
        Access<T> tAccess = new Access<T>()
                .setParams(params)
                .setClazz(clazz)
                .setOperateType(OperateType.INSERT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            accessUtils.resolveContext(e, false);
            return e.getParams();
        });
    }

    @Override
    public <T> int batchSave(Iterable<T> params, Class<T> clazz, int batchSize) {
        if (ListTs.isEmpty(params)) return 0;
        if (clazz == null) return 0;
        if (batchSize < 1) throw new AccessException("batchSize 必须为正整数");
        Access<T> tAccess = new Access<T>()
                .setParams(params)
                .setBatchMode(true)
                .setBatchSize(batchSize)
                .setClazz(clazz)
                .setOperateType(OperateType.INSERT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            accessUtils.resolveContext(e, false);
            return e.getEffectRows();
        });
    }

    @Override
    public <T> int batchSave(Iterable<T> params, Class<T> clazz) {
        return batchSave(params, clazz, 200);
    }

    @Override
    public <T> int deleteAll(Class<T> clazz) {
        if (clazz == null) return 0;
        Access<T> tAccess = new Access<T>()
                .setClazz(clazz)
                .setWhere(WhereBuild.get())
                .setOperateType(OperateType.DELETE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            accessUtils.resolveContext(e, false);
            return e.getEffectRows();
        });
    }

    @Override
    public <T> int delete(IWhere whereBuild, Class<T> clazz) {
        if (whereBuild == null) return 0;
        if (clazz == null) return 0;
        Access<T> tAccess = new Access<T>()
                .setWhere(whereBuild)
                .setClazz(clazz)
                .setOperateType(OperateType.DELETE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {

            accessUtils.resolveContext(e, false);
            return e.getEffectRows();
        });

    }

    @Override
    public <T> int deleteById(T param, Class<T> clazz) {
        if (param == null) return 0;
        if (clazz == null) return 0;
        Access<T> tAccess = new Access<T>()
                .setParam(param)
                .setClazz(clazz)
                .setOperateType(OperateType.DELETE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            if (idEqOrIn(e) == null) return 0;
            accessUtils.resolveContext(e, false);
            return e.getEffectRows();
        });

    }

    @Override
    public <T> int deleteByPrimaryKey(Serializable key, Class<T> clazz) {
        if (key == null) return 0;
        if (clazz == null) return 0;
        Access<T> tAccess = new Access<T>()
                .setPrimaryKeys(ListTs.asList(key))
                .setClazz(clazz)
                .setOperateType(OperateType.DELETE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            if (idEqOrIn(e) == null) return 0;
            accessUtils.resolveContext(e, false);
            return e.getEffectRows();
        });
    }


    @Override
    public <T> int batchDeleteByPrimaryKeys(Iterable<? extends Serializable> primaryKeys, Class<T> clazz) {
        return batchDeleteByPrimaryKeys(primaryKeys, clazz, 200);
    }

    @Override
    public <T> int batchDeleteByPrimaryKeys(Iterable<? extends Serializable> primaryKeys, Class<T> clazz, int batchSize) {
        if (primaryKeys == null) return 0;
        if (clazz == null) return 0;
        if (batchSize < 1) throw new AccessException("batchSize 必须为正整数");
        Access<T> tAccess = new Access<T>()
                .setPrimaryKeys(primaryKeys)
                .setBatchSize(batchSize)
                .setBatchMode(true)
                .setClazz(clazz)
                .setOperateType(OperateType.DELETE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return executeKeyBatch(context);
    }

    /**
     * 批量主键直接作为每次执行的独立参数。调用方附加的条件及插件约束保持原样，
     * 不生成巨大的 IN 表达式，也不修改调用方的更新构造器。
     *
     * @param context 已绑定一组主键的上下文
     * @param <T> 实体类型
     * @return 实际影响的记录数，空主键集合返回零
     * @throws AccessException 标量主键接口用于复合主键或缺少主键
     */
    private <T> int executeKeyBatch(RuntimeContext<T> context) {
        return exeCallback(context, current -> {
            if (current.getColumnInfoList().stream().filter(AccessField::isPkIs).count() != 1) {
                throw new AccessException("批量标量主键操作要求实体只有一个主键");
            }
            if (current.getIdList().isEmpty()) return 0;
            var keys = new java.util.LinkedHashMap<Object, AccessField>();
            for (var field : current.getIdList()) {
                Object value = Wd.value(field.getColumnValue());
                if (value == null) throw new AccessException("主键集合包含空值");
                keys.putIfAbsent(value, field);
            }
            current.setIdList(new ArrayList<>(keys.values()));
            if (current.getOperateType() == OperateType.DELETE) current.getAccess().setWhere(WhereBuild.get());
            accessUtils.resolveContext(current, false);
            return current.getEffectRows();
        });
    }

    /**
     * 为按实体或标量主键操作生成精确条件。缺少任意主键值时禁止退化为全表操作。
     *
     * @param context 已解析列定义及主键值的上下文
     * @param <T> 实体类型
     * @return 完整的主键条件，主键不完整时返回空
     */
    public <T> IWhere idEqOrIn(RuntimeContext<T> context) {
        List<AccessField> columnInfoList = context.getIdList();
        if (ListTs.isEmpty(columnInfoList)) return null;
        if (context.getAccess().getPrimaryKeys() != null && columnInfoList.size() != 1) {
            throw new AccessException("标量主键操作不支持复合主键，请传入完整实体");
        }
        for (var key : columnInfoList) {
            if (Wd.value(key.getColumnValue()) == null) return null;
        }
        /*
         * 每次只处理一个实体或一个标量键，复合主键的各列必须一起匹配。
         * 批量标量入口独立使用 JDBC 批处理，避免在此生成笛卡尔组合的 IN 条件。
         */
        var where = WhereBuild.get();
        for (var key : columnInfoList) {
            where.eq(key.getColumnName(), Wd.value(key.getColumnValue()));
        }
        context.getAccess().setWhere(where);
        return where;
    }

    @Override
    public <T> int deleteByIds(Iterable<T> params, Class<T> clazz) {
        if (ListTs.isEmpty(params)) return 0;
        if (clazz == null) return 0;
        Access<T> tAccess = new Access<T>()
                .setClazz(clazz)
                .setOperateType(OperateType.DELETE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        try {
            Iterator<T> iterator = params.iterator();
            int i = 0;
            while (iterator.hasNext()) {
                T next = iterator.next();
                if (next == null) continue;
                context.setParams(ListTs.asList(next));
                accessUtils.refreshContextByParam(context, next);
                IWhere whereBuild = idEqOrIn(context);
                if (whereBuild == null) continue;
                accessUtils.resolveContext(context, false);
                i += context.getEffectRows();
            }
            return i;
        } finally {
            accessUtils.releaseConnection(context);
        }
    }

    @Override
    public <T> int updateById(T param, boolean isSkipNull, Class<T> clazz) {
        if (param == null) return 0;
        if (clazz == null) return 0;
        Access<T> tAccess = new Access<T>()
                .setParam(param)
                .setSkipNullIs(isSkipNull)
                .setClazz(clazz)
                .setOperateType(OperateType.UPDATE);

        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            if (idEqOrIn(e) == null) return 0;
            accessUtils.resolveContext(e, false);
            return e.getEffectRows();
        });

    }


    @Override
    public <T> int dynamicUpdate(List<EasyMap<String, Object>> value, String tableName, String schema, boolean isSkipNull) {
        if (ListTs.isEmpty(value)) return 0;
        if (StrUtil.isBlank(tableName)) return 0;
        Access<T> tAccess = new Access<T>()
                .setMapParams(value)
                .setTableName(tableName)
                .setSchema(schema)
                .setSkipNullIs(isSkipNull)
                .setOperateType(OperateType.UPDATE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        try {
            int i = 0;
            for (EasyMap<String, Object> param : value) {
                if (param == null) continue;
                accessUtils.refreshContextByMap(context, param);
                IWhere whereBuild = idEqOrIn(context);
                if (whereBuild == null) continue;
                accessUtils.resolveContext(context, false);
                i += context.getEffectRows();
            }
            return i;
        } finally {
            accessUtils.releaseConnection(context);
        }
    }

    @Override
    public <T> int dynamicSave(List<EasyMap<String, Object>> value, String tableName, String schema) {
        if (ListTs.isEmpty(value)) return 0;
        if (StrUtil.isBlank(tableName)) return 0;
        Access<T> tAccess = new Access<T>()
                .setMapParams(value)
                .setTableName(tableName)
                .setSchema(schema)
                .setOperateType(OperateType.INSERT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            accessUtils.resolveContext(e, false);
            return e.getEffectRows();
        });
    }

    // 为了简单批量直接循环
    @Override
    public <T> int updateByIds(Iterable<T> params, boolean isSkipNull, Class<T> clazz) {
        if (ListTs.isEmpty(params)) return 0;
        if (clazz == null) return 0;
        Access<T> tAccess = new Access<T>()
                .setSkipNullIs(isSkipNull)
                .setClazz(clazz)
                .setOperateType(OperateType.UPDATE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        try {
            int i = 0;
            for (T param : params) {
                if (param == null) continue;
                context.setParams(ListTs.asList(param));
                accessUtils.refreshContextByParam(context, param);
                IWhere whereBuild = idEqOrIn(context);
                if (whereBuild == null) continue;
                accessUtils.resolveContext(context, false);
                i += context.getEffectRows();
            }
            return i;
        } finally {
            accessUtils.releaseConnection(context);
        }
    }

    @Override
    public <T> int update(T params, boolean isSkipNull, IWhere whereBuild, Class<T> clazz) {
        if (params == null) return 0;
        if (clazz == null) return 0;
        if (whereBuild == null) return 0;
        Access<T> tAccess = new Access<T>()
                .setParam(params)
                .setWhere(whereBuild)
                .setSkipNullIs(isSkipNull)
                .setClazz(clazz)
                .setOperateType(OperateType.UPDATE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {

            accessUtils.resolveContext(e, false);
            return e.getEffectRows();
        });

    }

    @Override
    public <T> int update(IWhere updateBuild, Class<T> clazz) {
        if (updateBuild == null) return 0;
        if (clazz == null) return 0;
        Access<T> tAccess = new Access<T>()
                .setUpdate(updateBuild)
                .setClazz(clazz)
                .setOperateType(OperateType.UPDATE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            accessUtils.resolveContext(e, false);
            return e.getEffectRows();
        });
    }

    @Override
    public <T> int batchUpdateByPrimaryKeys(IWhere updateBuild, Iterable<? extends Serializable> primaryKeys, Class<T> clazz) {
        return batchUpdateByPrimaryKeys(updateBuild, primaryKeys, clazz, 200);
    }

    @Override
    public <T> int batchUpdateByPrimaryKeys(IWhere updateBuild, Iterable<? extends Serializable> primaryKeys, Class<T> clazz, int batchSize) {
        if (updateBuild == null) return 0;
        if (clazz == null) return 0;
        if (primaryKeys == null) return 0;
        // 清除掉where条件
        if (batchSize < 1) throw new AccessException("batchSize 必须为正整数");
        Access<T> tAccess = new Access<T>()
                .setUpdate(updateBuild)
                .setPrimaryKeys(primaryKeys)
                .setBatchSize(batchSize)
                .setClazz(clazz)
                .setBatchMode(true)
                .setOperateType(OperateType.UPDATE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return executeKeyBatch(context);
    }

    @Override
    public <T> List<T> queryJoin(SqlWrapper sql, Class<T> clazz) {
        List<T> empty = new ArrayList<>();
        if (clazz == null) return empty;
        if (sql == null) return empty;
        Access<T> tAccess = new Access<T>()
                .setSqlWrapper(sql)
                .setClazz(clazz)
                .setOperateType(OperateType.SELECT_JOIN);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            accessUtils.resolveContext(e, false);
            return e.getResultList();
        });
    }

    @Override
    public <T> PageRes queryPageJoin(SqlWrapper sql, Page<T> page, Class<T> clazz) {
        if (clazz == null || sql == null) return PageRes.get();
        Access<T> tAccess = new Access<T>()
                .setSqlWrapper(sql)
                .setPage(page)
                .setClazz(clazz)
                .setOperateType(OperateType.SELECT);
        if (page != null) {
            tAccess.setOperateType(OperateType.SELECT_JOIN_COUNT);
            RuntimeContext<T> context = accessUtils.toContext(tAccess);
            return exeCallback(context, e -> {
                e.setSkipTail(true);
                accessUtils.resolveContext(e, false);
                long count = e.getCount();
                PageRes pageRes = new PageRes();
                pageRes.setPageNo(page.getPageNo());
                pageRes.setPageSize(page.getPageSize());
                if (count <= 0) {
                    return pageRes;
                }
                pageRes.setTotal(count);
                e.setOperateType(OperateType.SELECT_JOIN_PAGE);
                e.setSkipTail(false);
                accessUtils.resolveContext(e, false);
                List<T> resultMapList = e.getResultList();
                pageRes.setRecords(resultMapList);
                return pageRes;
            });
        } else {
            List<T> ts = queryJoin(sql, clazz);
            PageRes pageRes = new PageRes();
            pageRes.setRecords(ts);
            return pageRes;
        }
    }

    @Override
    public <T> List<EasyMap<String, Object>> queryMapJoin(SqlWrapper sql, boolean resultFieldToCame) {
        List<EasyMap<String, Object>> empty = new ArrayList<>();
        if (sql == null) return empty;
        Access<T> tAccess = new Access<T>()
                .setSqlWrapper(sql)
                .setReturnMap(true)
                .setResultFieldToCame(resultFieldToCame)
                .setOperateType(OperateType.SELECT_JOIN);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            accessUtils.resolveContext(e, false);
            return e.getResultMapList();
        });
    }

    /**
     * 在申请连接之前绑定原生查询参数，位置和命名模式共用相同的驱动执行路径。
     *
     * @param sql 原生查询，为空白时不执行
     * @param clazz 每行对应的类型，空时不执行
     * @param args 位置参数或包含全部命名参数的 Map
     * @param <T> 结果类型
     * @return 映射后的结果列表，未执行时返回空列表
     * @throws AccessException 命名参数无效
     */
    @Override
    public <T> List<T> query(String sql, Class<T> clazz, Object... args) {
        if (StrUtil.isBlank(sql) || clazz == null) return new ArrayList<>();
        return queryRows(BoundSql.bind(sql, args), clazz, false);
    }

    /**
     * 执行原生查询时只向驱动请求第一行，避免构造未使用的实体。
     *
     * @param sql 查询文本，空白时不执行
     * @param clazz 结果类型，空时不执行
     * @param args 位置参数或包含全部命名参数的 Map
     * @param <T> 结果类型
     * @return 第一条记录，无匹配或未执行时返回 null
     * @throws AccessException 命名参数无效
     */
    @Override
    public <T> T queryOne(String sql, Class<T> clazz, Object... args) {
        if (StrUtil.isBlank(sql) || clazz == null) return null;
        return ListTs.get(queryRows(BoundSql.bind(sql, args), clazz, true), 0);
    }

    /**
     * 将已绑定的查询交给当前数据源和插件链，完成或失败时由回调统一归还连接。
     *
     * @param bound SQL 和有序参数
     * @param clazz 行映射类型
     * @param firstOnly 是否仅获取首行
     * @param <T> 结果类型
     * @return 按结果集顺序映射的行
     */
    private <T> List<T> queryRows(BoundSql bound, Class<T> clazz, boolean firstOnly) {
        var access = new Access<T>()
                .setSql(bound.sql())
                .setArgs(bound.args())
                .setClazz(clazz)
                .setOperateType(OperateType.SELECT);
        return exeCallback(accessUtils.toContext(access).setFirstOnly(firstOnly), context -> {
            accessUtils.resolveContext(context, true);
            return context.getResultList();
        });
    }

    /**
     * 绑定原生查询的命名或位置参数，并以列名映射返回结果。
     *
     * @param sql 原生查询文本
     * @param resultFieldToCame 是否转换列名为小驼峰
     * @param args 位置参数或包含全部命名参数的 Map
     * @param <T> 保留原有泛型声明以兼容已有调用
     * @return 每行对应一个映射，空白 SQL 仍返回 null
     * @throws AccessException 命名参数无效
     */
    @Override
    public <T> List<EasyMap<String, Object>> queryMapListBySql(String sql, boolean resultFieldToCame,
                                                           Object... args) {
        if (StrUtil.isBlank(sql)) return null;
        var bound = BoundSql.bind(sql, args);
        var access = new Access<T>()
                .setSql(bound.sql())
                .setArgs(bound.args())
                .setResultFieldToCame(resultFieldToCame)
                .setReturnMap(true)
                .setOperateType(OperateType.SELECT);
        return exeCallback(accessUtils.toContext(access), context -> {
            accessUtils.resolveContext(context, true);
            return context.getResultMapList();
        });
    }

    @Override
    public EasyMap<String, Object> queryMapByTableName(String schema, String tableName, boolean resultFieldToCame, IWhere whereBuild, boolean queryRealFields) {
        if (StrUtil.isBlank(tableName)) return EasyMap.get();
        if (whereBuild == null) return EasyMap.get();
        Access<Object> tAccess = new Access<>()
                .setSchema(schema)
                .setTableName(tableName)
                .setResultFieldToCame(resultFieldToCame)
                .setWhere(whereBuild)
                .setReturnMap(true)
                .setOperateType(OperateType.SELECT);
        RuntimeContext<Object> context = accessUtils.toContext(tAccess).setFirstOnly(true);
        return exeCallback(context, e -> {
            List<Condition> selectFields = whereBuild.getSelectFields();
            flushRealFields(schema, tableName, whereBuild, queryRealFields, selectFields, context);

            accessUtils.resolveContext(e, false);
            return ListTs.get(e.getResultMapList(), 0);
        });

    }

    @Override
    public PageRes queryPageByTableName(String schema, String tableName, boolean resultFieldToCame, IWhere whereBuild, boolean queryRealFields, Page<Object> page) {
        if (StrUtil.isBlank(tableName) || whereBuild == null) return new PageRes();
        Access<Object> tAccess = new Access<>()
                .setSchema(schema)
                .setPage(page)
                .setTableName(tableName)
                .setResultFieldToCame(resultFieldToCame)
                .setWhere(whereBuild)
                .setReturnMap(true)
                .setOperateType(OperateType.SELECT);
        if (page != null) {
            tAccess.setOperateType(OperateType.SELECT_COUNT);
            RuntimeContext<Object> context = accessUtils.toContext(tAccess);
            return exeCallback(context, e -> {
                List<Condition> selectFields = whereBuild.getSelectFields();
                flushRealFields(schema, tableName, whereBuild, queryRealFields, selectFields, context);
                e.setSkipTail(true);
                accessUtils.resolveContext(e, false);
                long count = e.getCount();
                PageRes pageRes = new PageRes();
                pageRes.setPageNo(page.getPageNo());
                pageRes.setPageSize(page.getPageSize());
                if (count <= 0) {
                    return pageRes;
                }
                pageRes.setTotal(count);
                e.setOperateType(OperateType.SELECT_PAGE);
                e.setSkipTail(false);

                accessUtils.resolveContext(e, false);
                List<EasyMap<String, Object>> resultMapList = e.getResultMapList();
                pageRes.setRecords(resultMapList);
                return pageRes;
            });
        } else {
            List<EasyMap<String, Object>> stringObjectEasyMap = queryMapListByTableName(schema, tableName, resultFieldToCame, whereBuild, queryRealFields);
            PageRes pageRes = new PageRes();
            pageRes.setRecords(stringObjectEasyMap);
            return pageRes;
        }
    }

    @Override
    public List<EasyMap<String, Object>> queryMapListByTableName(String schema, String tableName, boolean resultFieldToCame, IWhere whereBuild, boolean queryRealFields) {
        List<EasyMap<String, Object>> empty = new ArrayList<>();
        if (whereBuild == null) return empty;
        Access<Object> tAccess = new Access<>()
                .setWhere(whereBuild)
                .setResultFieldToCame(resultFieldToCame)
                .setTableName(tableName)
                .setSchema(schema)
                .setReturnMap(true)
                .setOperateType(OperateType.SELECT);
        RuntimeContext<Object> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            List<Condition> selectFields = whereBuild.getSelectFields();
            flushRealFields(schema, tableName, whereBuild, queryRealFields, selectFields, context);

            accessUtils.resolveContext(e, false);
            return e.getResultMapList();
        });

    }

    private static void flushRealFields(String schema, String tableName, IWhere whereBuild, boolean queryRealFields, List<Condition> selectFields, RuntimeContext<Object> context) {
        // 如果没字段则把字段查出来
        if (selectFields.isEmpty() && queryRealFields) {
            Dialect dialect = context.getDialect();
            Connection connection = context.getConnection();
            String catalog = null;
            try {
                catalog = connection.getCatalog();
            } catch (SQLException ignored) {
            }
            // 不带缓存
            List<DatabaseColumnMetadata> columnsNoCacheQuiet = dialect.getColumnsNoCacheQuiet(catalog, schema, tableName);
            for (DatabaseColumnMetadata databaseColumnMetadata : columnsNoCacheQuiet) {
                whereBuild.getWhere().orElseThrow().select(databaseColumnMetadata.getColumnName());
            }
        }
    }

    @Override
    public <T> List<T> query(IWhere whereBuild, Class<T> clazz) {
        List<T> empty = new ArrayList<>();
        if (clazz == null) return empty;
        if (whereBuild == null) return empty;
        Access<T> tAccess = new Access<T>()
                .setWhere(whereBuild)
                .setClazz(clazz)
                .setOperateType(OperateType.SELECT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {

            accessUtils.resolveContext(e, false);

            return e.getResultList();
        });

    }

    @Override
    public <T> List<T> queryAll(Class<T> clazz) {
        List<T> empty = new ArrayList<>();
        if (clazz == null) return empty;
        Access<T> tAccess = new Access<T>()
                .setWhere(WhereBuild.get())
                .setClazz(clazz)
                .setOperateType(OperateType.SELECT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            accessUtils.resolveContext(e, false);
            return e.getResultList();
        });
    }

    @Override
    public <T> T queryOne(IWhere whereBuild, Class<T> clazz) {
        if (whereBuild == null) return null;
        if (clazz == null) return null;
        Access<T> tAccess = new Access<T>()
                .setWhere(whereBuild)
                .setClazz(clazz)
                .setOperateType(OperateType.SELECT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess).setFirstOnly(true);
        return exeCallback(context, e -> {

            accessUtils.resolveContext(e, false);
            return ListTs.get(e.getResultList(), 0);
        });

    }

    @Override
    public <T> long count(IWhere whereBuild, Class<T> clazz) {
        if (whereBuild == null) return 0;
        if (clazz == null) return 0;
        Access<T> tAccess = new Access<T>()
                .setWhere(whereBuild)
                .setClazz(clazz)
                .setOperateType(OperateType.SELECT_COUNT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {

            accessUtils.resolveContext(e, false);
            return e.getCount();
        });
    }

    @Override
    public <T> boolean exists(IWhere whereBuild, Class<T> clazz) {
        if (whereBuild == null) return false;
        if (clazz == null) return false;
        Access<T> tAccess = new Access<T>()
                .setWhere(whereBuild)
                .setClazz(clazz)
                .setOperateType(OperateType.SELECT_EXIST);
        RuntimeContext<T> context = accessUtils.toContext(tAccess).setFirstOnly(true);
        return exeCallback(context, e -> {

            accessUtils.resolveContext(e, false);
            return e.isExists();
        });
    }

    @Override
    public <T> EasyMap<String, Object> queryOneMap(IWhere whereBuild, Class<T> clazz, boolean resultFieldToCame) {
        if (whereBuild == null) return EasyMap.get();
        if (clazz == null) return EasyMap.get();
        Access<T> tAccess = new Access<T>()
                .setWhere(whereBuild)
                .setClazz(clazz)
                .setReturnMap(true)
                .setResultFieldToCame(resultFieldToCame)
                .setOperateType(OperateType.SELECT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess).setFirstOnly(true);
        return exeCallback(context, e -> {

            accessUtils.resolveContext(e, false);
            return ListTs.get(e.getResultMapList(), 0);
        });

    }

    @Override
    public <T> PageRes queryPage(IWhere whereBuild, Page<T> page, Class<T> clazz) {
        if (whereBuild == null) return new PageRes();
        if (clazz == null) return new PageRes();
        if (page == null) return new PageRes();
        Access<T> tAccess = new Access<T>()
                .setWhere(whereBuild)
                .setClazz(clazz)
                .setPage(page)
                .setOperateType(OperateType.SELECT_COUNT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            e.setSkipTail(true);

            accessUtils.resolveContext(e, false);
            long count = e.getCount();
            PageRes pageRes = new PageRes();
            pageRes.setPageNo(page.getPageNo());
            pageRes.setPageSize(page.getPageSize());
            if (count <= 0) {
                return pageRes;
            }
            pageRes.setTotal(count);
            e.setOperateType(OperateType.SELECT_PAGE);
            e.setSkipTail(false);

            accessUtils.resolveContext(e, false);
            List<T> resultList = e.getResultList();
            pageRes.setRecords(resultList);
            return pageRes;
        });


    }

    /**
     * 使用调用方提供的实体提取主键值，复合主键必须全部给出。
     *
     * @param param 携带主键的实体
     * @param clazz 实体映射类型
     * @param <T> 实体类型
     * @return 对应记录，主键缺失或未匹配时为空
     */
    @Override
    public <T> T queryById(T param, Class<T> clazz) {
        if (param == null) return null;
        if (clazz == null) return null;
        Access<T> tAccess = new Access<T>()
                .setParam(param)
                .setClazz(clazz)
                .setOperateType(OperateType.SELECT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            if (idEqOrIn(e) == null) return null;
            accessUtils.resolveContext(e, false);
            return ListTs.get(e.getResultList(), 0);
        });
    }

    @Override
    public <T> T queryByPrimaryKey(Serializable primaryKey, Class<T> clazz) {
        if (primaryKey == null) return null;
        if (clazz == null) return null;
        Access<T> tAccess = new Access<T>()
                .setPrimaryKeys(ListTs.asList(primaryKey))
                .setClazz(clazz)
                .setOperateType(OperateType.SELECT);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            if (idEqOrIn(e) == null) return null;
            accessUtils.resolveContext(e, false);
            return ListTs.get(e.getResultList(), 0);
        });
    }

    @Override
    public <T> int truncate(Class<T> clazz) {
        if (clazz == null) return 0;
        Access<T> tAccess = new Access<T>()
                .setClazz(clazz)
                .setOperateType(OperateType.TRUNCATE);
        RuntimeContext<T> context = accessUtils.toContext(tAccess);
        return exeCallback(context, e -> {
            accessUtils.resolveContext(e, false);
            return e.getEffectRows();
        });
    }
}
