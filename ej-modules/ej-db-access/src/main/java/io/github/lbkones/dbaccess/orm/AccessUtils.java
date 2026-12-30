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

import io.github.lbkones.dbaccess.dialect.DatabaseVariants;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.pure.jdbc.Wrapper;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.utils.EasyMap;
import io.github.lbkones.context.api.seed.Easy4jSeed;
import io.github.lbkones.context.api.seed.MybatisPlusSnowSeed;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.dialect.DialectFactory;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.dialect.AbstractDialect;
import io.github.lbkones.dbaccess.dialect.impl.*;
import io.github.lbkones.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.PrimaryKeyMetadata;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import io.github.lbkones.dbaccess.orm.conditions.*;
import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import io.github.lbkones.dbaccess.orm.conditions.wd.WdFieldInfo;
import io.github.lbkones.dbaccess.orm.handler.TypeHandler;
import io.github.lbkones.dbaccess.orm.plugin.IPlugin;
import io.github.lbkones.dbaccess.orm.plugin.Plugins;
import io.github.lbkones.dbaccess.orm.runner.LogSql;
import io.github.lbkones.dbaccess.orm.runner.PsRes;
import io.github.lbkones.dbaccess.orm.runner.SqlRunner;
import io.github.lbkones.dbaccess.jdbc.SQL;
import io.github.lbkones.dbaccess.orm.sql.SqlFactory;
import io.github.lbkones.dbaccess.orm.vendor.Vendor;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.support.SQLExceptionTranslator;
import org.springframework.jdbc.support.SQLExceptionSubclassTranslator;
import org.springframework.jdbc.support.SQLErrorCodeSQLExceptionTranslator;

import javax.sql.DataSource;
import java.io.Serializable;
import java.lang.reflect.Field;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;

/**
 * 实例仅存放 AccessConfig，实体字段定义采用类级缓存。按调用读取的 ORM 覆盖项不进入缓存。
 */
@Data
@Slf4j
public class AccessUtils implements Serializable {

    // 仅缓存与实体类型有关的字段定义；ClassValue 避免静态 Map 长期持有实体类加载器。
    private static final ClassValue<EntityFields> FIELD_CACHE = new ClassValue<>() {
        @Override
        protected EntityFields computeValue(Class<?> type) {
            Field[] fields = ReflectUtil.getFields(type);
            List<ContextField> contextFields = new ArrayList<>(fields.length);
            for (Field field : fields) {
                if (Vendor.skipColumn(field)) continue;
                contextFields.add(
                    new ContextField(
                            field,
                            Vendor.isPk(field),
                            Vendor.isAutoIncrement(field),
                            Vendor.getColumnName(field),
                            resolveWdField(field)
                    )
                );
            }
            return new EntityFields(fields, List.copyOf(contextFields), new ConcurrentHashMap<>());
        }
    };

    /*
     * Spring 错误码表以 JDBC 产品名作为键。翻译器仅按有限的产品名缓存，避免持有业务数据源。
     */
    private static final Map<String, String> PRODUCTS = Map.of(
            DbType.MYSQL.getDb(), "MySQL", DbType.MARIADB.getDb(), "MariaDB",
            DbType.ORACLE.getDb(), "Oracle", DbType.ORACLE_12C.getDb(), "Oracle",
            DbType.POSTGRE_SQL.getDb(), "PostgreSQL", DbType.SQL_SERVER.getDb(), "Microsoft SQL Server",
            DbType.DB2.getDb(), "DB2", DbType.H2.getDb(), "H2");
    private static final Map<String, SQLExceptionTranslator> TRANSLATORS = new ConcurrentHashMap<>();
    private static final SQLExceptionTranslator STANDARD = new SQLExceptionSubclassTranslator();

    private static final EntityFields EMPTY_FIELDS = new EntityFields(new Field[0], List.of(), new ConcurrentHashMap<>());

    private static final Set<Class<?>> TEMPLATE_DIALECTS = Set.of(MysqlDialect.class, DorisDialect.class,
            StarRocksDialect.class, PostgresqlDialect.class,
            OracleDialect.class, H2Dialect.class, SQLiteDialect.class, DB2Dialect.class, SQLServerDialect.class);

    private AccessConfig accessConfig;

    public AccessUtils(AccessConfig accessConfig) {
        this.accessConfig = accessConfig;
    }


    /**
     * 以选定的数据源获取连接。路由数据源也交给 Spring 管理，防止手工开启自动提交破坏外部事务。
     *
     * @return 本次调用持有的连接
     */
    public Connection getConnection() {
        DataSource dataSource = accessConfig.getDataSource();
        try {
            Assert.notNull(dataSource);
            if (accessConfig.isInTransaction()) {
                return DataSourceUtils.getConnection(dataSource);
            } else {
                Connection connection = dataSource.getConnection();
                try {
                    if (!connection.getAutoCommit()) connection.setAutoCommit(true);
                    return connection;
                } catch (SQLException | RuntimeException failure) {
                    /*
                     * 连接尚未交给运行上下文，初始化失败必须由借用方归还。
                     */
                    try {
                        connection.close();
                    } catch (SQLException closeError) {
                        failure.addSuppressed(closeError);
                    }
                    throw failure;
                }
            }
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("getConnection", null, e);
        }
    }

    /**
     * 按当前数据源的基础方言先转换下划线，再处理大小写。
     *
     * @param name_ 表名或列名，空白时保留原值
     * @return 与 ORM 当前命名策略一致的名称
     */
    public String fn(String name_) {
        if (StrUtil.isBlank(name_)) return name_;
        String name = name_;
        if (accessConfig.isFieldNameToUnderline()) {
            name = StrUtil.toUnderlineCase(name);
        }
        /*
         * 命名策略按基础方言匹配，运行上下文保留真实产品供专用 SQL 选择。
         */
        String dbType = DatabaseVariants.baseType(accessConfig.getDbType());
        if (accessConfig.isPgAutoLowerCase() && Objects.equals(dbType, DbType.POSTGRE_SQL.getDb())) {
            name = name.toLowerCase(Locale.ROOT);
        }
        if (accessConfig.isOracleAutoUpperCase() && Objects.equals(dbType, DbType.ORACLE.getDb())) {
            name = name.toUpperCase(Locale.ROOT);
        }
        if (accessConfig.isH2AutoUpperCase() && Objects.equals(dbType, DbType.H2.getDb())) {
            name = name.toUpperCase(Locale.ROOT);
        }
        if (accessConfig.isDb2AutoUpperCase() && Objects.equals(dbType, DbType.DB2.getDb())) {
            name = name.toUpperCase(Locale.ROOT);
        }
        return name;
    }

    /**
     * 获取表名 注解里面的表名统一原样返回
     *
     * @param clazz 对象类型
     * @return 表名
     */
    public String getTableName(Class<?> clazz, Dialect dialect) {
        if (clazz == null) return null;
        String tableName = Vendor.getTableName(clazz, true);
        if (StrUtil.isBlank(tableName)) {
            String simpleName = clazz.getSimpleName();
            tableName = sqlNameEscape(fn(simpleName), dialect, false);
        }
        return tableName;
    }

    public boolean isPk(Field field) {
        return Vendor.isPk(field);
    }

    /**
     * 从 ORM 已解析的实体元数据读取唯一主键列，供服务批量查询使用。
     * 保留注解指定的列名或默认属性名，交给当前数据源的条件构造器处理方言和命名规则。
     *
     * @param entityClass 绑定的实体类型
     * @return 单列主键的名称
     * @throws AccessException 实体未声明主键或使用复合主键
     */
    public static String singlePrimaryKeyColumn(Class<?> entityClass) {
        String column = null;
        for (ContextField field : FIELD_CACHE.get(entityClass).contextFields()) {
            if (field.pk()) {
                if (column != null) {
                    throw new AccessException("批量标量主键查询不支持复合主键 " + entityClass.getName());
                }
                column = field.columnName();
            }
        }
        if (StrUtil.isBlank(column)) {
            throw new AccessException("实体未声明主键 " + entityClass.getName());
        }
        return column;
    }

    public List<String> getIdNames(Class<?> clazz) {
        Field[] fields = ReflectUtil.getFields(clazz);
        List<String> idNameList = new ArrayList<>();
        for (Field field : fields) {
            if (skipColumn(field)) {
                continue;
            }
            if (isPk(field)) {
                String columnNameFormField = getColumnNameFormField(field);
                idNameList.add(columnNameFormField);
            }
        }
        return idNameList;
    }

    public boolean isAutoIncrement(Field field) {
        return Vendor.isAutoIncrement(field);
    }


    public String getSchema(Class<?> clazz) {
        if (clazz == null) return "";
        return Vendor.getSchema(clazz);
    }

    public String getColumnNameFormField(Field field) {
        String rn = Vendor.getColumnName(field);
        if (StrUtil.isNotBlank(rn)) {
            return fn(rn);
        }
        return null;
    }

    public boolean skipColumn(Field field) {
        return Vendor.skipColumn(field);
    }

    public void assertNotNull(Object object, String name) {
        if (object == null) throw new AccessException(name + " param is not null");
    }

    /**
     * 一次调用只解析一份插件快照和一次连接元数据。上下文尚未交给执行器前，
     * 任意初始化异常都在这里归还连接并恢复外层路由。
     *
     * @param access 本次调用的实体、参数及操作类型
     * @param <T> 实体类型
     * @return 由调用方负责释放的操作上下文
     */
    public <T> RuntimeContext<T> toContext(Access<T> access) {
        var previous = ContextHolder.current();
        List<IPlugin> plugins = Plugins.chain(accessConfig);
        Connection connection = null;
        DataSource source = null;
        try {
            /*
             * 嵌套调用其他 ORM 时隔离上层插件选择的数据源，外部显式设置的路由仍然生效。
             */
            if (previous != null && previous.owner() != null && previous.owner() != accessConfig) {
                ContextHolder.remove();
            }
            for (var plugin : plugins) plugin.init(access);
            for (var plugin : plugins) {
                DataSource selected = plugin.getDataSource(access);
                if (selected != null) {
                    ContextHolder.set(selected);
                    break;
                }
            }
            source = accessConfig.getDataSource();
            long start = System.currentTimeMillis();
            connection = getConnection();
            long elapsed = System.currentTimeMillis() - start;
            Dialect dialect = DialectFactory.get(connection);
            ContextHolder.restore(new ContextHolder.Route(ContextHolder.getDataSource(), accessConfig, dialect.getDbType()));
            var context = buildContext(access, connection, dialect, start, elapsed);
            context.previousRoute = previous;
            return context.setConnectionSource(source).setPlugins(plugins);
        } catch (RuntimeException | Error failure) {
            try {
                DataSourceUtils.releaseConnection(connection, source);
            } finally {
                ContextHolder.restore(previous);
            }
            throw failure;
        }
    }

    /**
     * 使用实际连接方言构造本次请求的字段副本，不在实体缓存中保存参数值。
     *
     * @param access 请求输入
     * @param connection 已获取的连接
     * @param dialect 当前连接方言
     * @param bt 开始获取连接的毫秒时间戳
     * @param getConnectionTime 获取连接耗时，单位毫秒
     * @param <T> 实体类型
     * @return 已填充列信息和 SQL 构建参数的上下文
     */
    private <T> RuntimeContext<T> buildContext(Access<T> access, Connection connection, Dialect dialect,
                                              long bt, long getConnectionTime) {
        Class<T> clazz = access.getClazz();
        if (!access.isReturnMap() && access.getMapParams() == null) {
            assertNotNull(clazz, "clazz");
        }
        T params = access.getParam();
        Iterable<T> params2 = access.getParams();
        OperateType operateType = access.getOperateType();
        List<T> p = new ArrayList<>();
        ListTs.add(p, params);
        // 直接收集非空参数，避免 addAll 内部的临时列表和二次拷贝。
        if (params2 != null) {
            for (T param : params2) {
                if (param != null) p.add(param);
            }
        }
        // obtain datasource connection

        String dbType = dialect.getDbType();
        List<AccessField> columnInfoList = new ArrayList<>();
        List<AccessField> updateList = new ArrayList<>();
        // 写入的字段，如果主键没有指定值，则不应该纳入写入字段里面
        List<AccessField> insertList = new ArrayList<>();
        List<AccessField> idlist = new ArrayList<>();
        List<AccessField> autoIncrementsList = new ArrayList<>();
        long l2 = System.currentTimeMillis();
        /*
         * 只有原生查询可以显式传入标量结果类型，避免把 JDK 内部字段当作数据库列反射。
         */
        boolean scalar = StrUtil.isNotBlank(access.getSql()) && clazz != null
                && (ListTs.isBasicType(clazz) || clazz == String.class || clazz == byte[].class
                || Number.class.isAssignableFrom(clazz) || clazz.isEnum());
        EntityFields entityFields = clazz == null || scalar ? EMPTY_FIELDS : FIELD_CACHE.get(clazz);
        List<ContextField> contextFields = entityFields.contextFields();
        // 缓存模板始终留在缓存内部；上下文持有独立副本，供插件和主键处理修改。
        List<AccessField> columnTemplates = getColumnTemplates(entityFields, dialect, dbType);
        int index = 0;
        // 如果没有参数则只记录字段信息 字段信息的值是null
        if (p.isEmpty()) {
            for (AccessField template : columnTemplates) {
                AccessField accessField = copyColumnTemplate(template, columnInfoList, autoIncrementsList);
                // feat: 新增按主键值查询的功能
                // fix: 修正多主键或者主键in这种可能
                Iterable<? extends Serializable> primaryKeys = access.getPrimaryKeys();
                if (accessField.isPkIs() && primaryKeys != null) {
                    for (Serializable key : primaryKeys) {
                        if (key == null) throw new AccessException("主键集合包含空值");
                        AccessField accessField1 = accessField.cloneNew();
                        if (key instanceof Wd<?> wd) {
                            Object value = wd.getValue();
                            if (ObjectUtil.isEmpty(value)) {
                                throw new AccessException("primaryKey value is empty!");
                            }
                        }
                        /*
                         * 标量键只允许绑定实体元数据中的主键列，不允许通过包装参数改写目标列。
                         */
                        String name = Wd.name(key);
                        if (StrUtil.isNotBlank(name) && !StrUtil.equalsIgnoreCase(fn(name), accessField.getColumnName())) {
                            throw new AccessException("指定列不是实体主键 " + name);
                        }
                        accessField1.setPlaceHolder(Wd.place(key));
                        accessField1.setAlias(Wd.alias(key));
                        Wd.setNewValue(accessField1, Wd.value(key));
                        idlist.add(accessField1);
                    }
                }
            }
            // 动态解析
            this.dynamicParse(access, entityFields.fields(), connection, dialect, index, columnInfoList, autoIncrementsList, idlist, operateType, updateList, insertList);
        } else {
            for (T t : p) {
                for (int fieldIndex = 0; fieldIndex < contextFields.size(); fieldIndex++) {
                    ContextField contextField = contextFields.get(fieldIndex);
                    Field field = contextField.field();
                    String columnField;
                    if (index == 0) {
                        AccessField columnInfo = copyColumnTemplate(columnTemplates.get(fieldIndex), columnInfoList, autoIncrementsList);
                        columnField = columnInfo.getColumnName();
                    } else {
                        columnField = columnInfoList.get(fieldIndex).getColumnName();
                    }
                    refreshParam(
                            o -> ReflectUtil.setFieldValue(t, field, o),
                            ReflectUtil.getFieldValue(t, field),
                            field,
                            contextField.wdFieldInfo(),
                            columnField,
                            dialect,
                            index,
                            contextField.pk(),
                            contextField.autoIncrement(),
                            idlist,
                            operateType,
                            access.isSkipNullIs(),
                            updateList,
                            insertList
                    );
                }
                index++;
            }
        }
        String schema = access.getSchema();
        RuntimeContext<T> tRuntimeContext = new RuntimeContext<T>()
                .setSqlWrapper(access.getSqlWrapper())
                .setSql(access.getSql())
                .setScalarResult(scalar)
                .setPage(access.getPage())
                .setAccess(access)
                .setBatchIs(access.isBatchMode())
                .setBatchSize(access.getBatchSize())
                .setAccessUtils(this)
                .setClazz(clazz)
                .setDbType(dbType)
                .setReturnMap(access.isReturnMap())
                .setParams(p)
                .setResultFieldToCamel(access.isResultFieldToCame())
                .setConnection(connection)
                .setOperateType(operateType)
                .setUpdateFields(updateList)
                .setColumnInfoList(columnInfoList)
                .setIdList(idlist)
                .setAutoIncrementList(autoIncrementsList)
                .setInsertFields(insertList)
                .setDialect(dialect)
                .setTableName(StrUtil.blankToDefault(sqlNameEscape(fn(access.getTableName()), dialect, false), getTableName(clazz, dialect)))
                .setSchema(sqlNameEscape(StrUtil.blankToDefault(getSchema(clazz), schema), dialect, false));
        long l3 = System.currentTimeMillis() - l2;
        LogSql.init(tRuntimeContext, bt, getConnectionTime, l3);
        return tRuntimeContext;

    }

    private record ContextField(Field field, boolean pk, boolean autoIncrement,
                                String columnName, WdFieldInfo wdFieldInfo) {
    }

    private record EntityFields(Field[] fields, List<ContextField> contextFields,
                                ConcurrentMap<ColumnTemplateKey, List<AccessField>> columnTemplates) {
    }

    private record ColumnTemplateKey(Class<?> dialectClass, String dialectDbType, String namingDbType,
                                     boolean underline, boolean pgLower, boolean oracleUpper,
                                     boolean h2Upper, boolean db2Upper, boolean ignoreEscape, Locale locale,
                                     Character preWrapQuote, Character sufWrapQuote) {
    }

    private List<AccessField> getColumnTemplates(EntityFields entityFields, Dialect dialect, String dbType) {
        if (entityFields.contextFields().isEmpty()) return List.of();
        // 自定义工具/方言可能带有实例状态，不能仅凭类型判断转义结果。
        if (getClass() != AccessUtils.class || !TEMPLATE_DIALECTS.contains(dialect.getClass())) {
            return buildColumnTemplates(entityFields, dialect);
        }
        Wrapper wrapper = AbstractDialect.dbVsWrapper.get(DatabaseVariants.baseType(dbType));
        ColumnTemplateKey key = new ColumnTemplateKey(
                dialect.getClass(),
                dbType,
                accessConfig.getDbType(),
                accessConfig.isFieldNameToUnderline(),
                accessConfig.isPgAutoLowerCase(),
                accessConfig.isOracleAutoUpperCase(),
                accessConfig.isH2AutoUpperCase(),
                accessConfig.isDb2AutoUpperCase(),
                accessConfig.isIgnoreEscape(),
                Locale.getDefault(),
                wrapper == null ? null : wrapper.getPreWrapQuote(), wrapper == null ? null : wrapper.getSufWrapQuote()
        );
        return entityFields.columnTemplates().computeIfAbsent(key, ignored -> buildColumnTemplates(entityFields, dialect));
    }

    private List<AccessField> buildColumnTemplates(EntityFields entityFields, Dialect dialect) {
        List<AccessField> templates = new ArrayList<>(entityFields.contextFields().size());
        List<AccessField> autoIncrements = new ArrayList<>();
        for (ContextField contextField : entityFields.contextFields()) {
            String columnName = StrUtil.isNotBlank(contextField.columnName()) ? fn(contextField.columnName()) : null;
            patchItem(contextField.wdFieldInfo(), dialect, templates, autoIncrements, 0,
                    contextField.field(), contextField.pk(), contextField.autoIncrement(), columnName);
        }
        return List.copyOf(templates);
    }

    private AccessField copyColumnTemplate(AccessField template, List<AccessField> columnInfoList,
                                           List<AccessField> autoIncrementsList) {
        AccessField columnInfo = template.cloneNew();
        columnInfoList.add(columnInfo);
        if (columnInfo.isAutoIncrementIs()) autoIncrementsList.add(columnInfo);
        return columnInfo;
    }

    /**
     * 从数据库中解析字段信息
     *
     * @param access             传参
     * @param fields             字段列表（这里会为空）
     * @param connection         连接信息
     * @param dialect            方言
     * @param index              序号
     * @param columnInfoList     字段信息集合
     * @param autoIncrementsList 递增集合
     * @param idlist             主键集合
     * @param operateType        操作类型
     * @param updateList         更新集合
     * @param insertList         写入集合
     * @param <T>                反向约束
     */
    private <T> void dynamicParse(
            Access<T> access,
            Field[] fields,
            Connection connection,
            Dialect dialect,
            int index,
            List<AccessField> columnInfoList,
            List<AccessField> autoIncrementsList,
            List<AccessField> idlist,
            OperateType operateType,
            List<AccessField> updateList,
            List<AccessField> insertList
    ) {
        String tableName = access.getTableName();
        String schema1 = access.getSchema();
        List<EasyMap<String, Object>> mapParams = access.getMapParams();
        if (fields.length == 0 && StrUtil.isNotBlank(tableName) && ListTs.isNotEmpty(mapParams)) {
            try {
                String catalog = connection.getCatalog();
                String schema = StrUtil.blankToDefault(schema1, connection.getSchema());
                List<DatabaseColumnMetadata> columns = dialect.getColumns(catalog, schema, tableName);
                List<PrimaryKeyMetadata> primaryKes = dialect.getPrimaryKes(catalog, schema, tableName);
                Map<String, PrimaryKeyMetadata> map = ListTs.toMap(primaryKes, PrimaryKeyMetadata::getColumnName);
                for (EasyMap<String, Object> mapParam : mapParams) {
                    for (DatabaseColumnMetadata databaseColumnMetadata : columns) {
                        String columnName = databaseColumnMetadata.getColumnName();
                        PrimaryKeyMetadata primaryKeyMetadata = map.get(columnName);
                        boolean isPk = primaryKeyMetadata != null;
                        boolean isAutoincrement = StrUtil.equals("YES", databaseColumnMetadata.getIsAutoincrement());
                        WdFieldInfo wdFieldInfo = new WdFieldInfo();
                        if (index == 0) {
                            patchItem(wdFieldInfo, dialect, columnInfoList, autoIncrementsList, index, null, isPk, isAutoincrement, columnName);
                        }
                        if (operateType == OperateType.UPDATE) continue;
                        Object ignoreCame = mapParam.getIgnoreCame(columnName, true);
                        refreshParam(
                                new Consumer<Object>() {
                                    @Override
                                    public void accept(Object o) {
                                        mapParam.put(columnName, o);
                                    }
                                },
                                ignoreCame,
                                null,
                                wdFieldInfo,
                                columnName,
                                dialect,
                                index,
                                isPk,
                                isAutoincrement,
                                idlist,
                                operateType,
                                access.isSkipNullIs(),
                                updateList,
                                insertList
                        );
                    }
                    if (operateType == OperateType.UPDATE) break;
                    index++;
                }
            } catch (SQLException e) {
                throw AccessUtils.translate("dynamic parse error", "", e, accessConfig.getDataSource());
            }
        }
    }

    /**
     * 在动态表更新中复用同一批次的字段元数据，不保留上一行的参数。
     *
     * @param context 已识别表结构的上下文
     * @param param 当前行的字段映射
     * @param <T> 结果行类型
     */
    public <T> void refreshContextByMap(RuntimeContext<T> context, EasyMap<String, Object> param) {
        Dialect dialect = context.getDialect();
        if (param == null) return;
        OperateType operateType = context.getOperateType();
        Access<T> access = context.getAccess();
        List<AccessField> idlist = new ArrayList<>();
        List<AccessField> updateList = new ArrayList<>();
        List<AccessField> insertList = new ArrayList<>();
        /*
         * dynamicParse 已在同一连接上取得本批的列和主键，只重新读取当前行的参数。
         */
        for (var column : context.getColumnInfoList()) {
            String name = column.getColumnName();
            refreshParam(value -> param.put(name, value), param.getIgnoreCame(name, true),
                    null, new WdFieldInfo(), name, dialect, 0, column.isPkIs(), column.isAutoIncrementIs(),
                    idlist, operateType, access.isSkipNullIs(), updateList, insertList);
        }
        context.setSql(null);
        context.setIdList(idlist);
        context.setUpdateFields(updateList);
        context.setInsertFields(insertList);

    }


    private AccessField patchItem(WdFieldInfo wdFieldInfo, Dialect dialect, List<AccessField> columnInfoList, List<AccessField> autoIncrementsList, int index, Field field, boolean pk, boolean isAutoIncrement, String columnField) {

        AccessField columnInfo = new AccessField();
        columnInfo.setColumnName(columnField);
        columnInfo.setEscapeColumnName(sqlNameEscape(columnField, dialect, false));
        columnInfo.setColumnValue(null);
        columnInfo.setField(field);
        columnInfo.setGroup(index);
        columnInfo.setPkIs(pk);
        columnInfo.setAutoIncrementIs(isAutoIncrement);
        columnInfo.setAlias(wdFieldInfo.getAlias());
        columnInfo.setPlaceHolder(wdFieldInfo.getPlaceHolder());
        columnInfoList.add(columnInfo);
        if (isAutoIncrement) {
            autoIncrementsList.add(columnInfo);
        }
        return columnInfo;
    }

    /**
     * 从注解里面解析出来Wd包装类扩展信息
     *
     * @param field
     * @return
     */
    public static WdFieldInfo resolveWdField(Field field) {
        if (field == null) return null;
        WdFieldInfo wdFieldInfo = new WdFieldInfo();
        if (field.isAnnotationPresent(JdbcColumn.class)) {
            JdbcColumn annotation = field.getAnnotation(JdbcColumn.class);
            String s = annotation.placeHolder();
            Class<? extends TypeHandler<?>> aClass = annotation.typeHandler();
            wdFieldInfo.setPlaceHolder(s);
            wdFieldInfo.setTypeHandler(aClass);
            wdFieldInfo.setJdbcType(annotation.jdbcType());
            wdFieldInfo.setAlias(annotation.alias());
        }
        return wdFieldInfo;
    }

    /**
     * 刷新一个参数
     *
     * @param objSetValue      参数字段重写（给主键默认值）
     * @param fieldValue       参数的值
     * @param parentField      参数的field对象
     * @param columnField      参数的名称
     * @param dialect          方言
     * @param index            第几个参数
     * @param pk               是否主键
     * @param isAutoIncrement  是否自动递增
     * @param idlist           主键列表
     * @param operateType      操作类型
     * @param updateIsSkipNull 传参
     * @param updateList       更新列表
     * @param insertList       写入列表
     * @param <T>              泛型
     */
    private <T> AccessField refreshParam(
            Consumer<Object> objSetValue,
            Object fieldValue,
            Field parentField,
            WdFieldInfo wdFieldInfo,
            String columnField,
            Dialect dialect,
            int index,
            boolean pk,
            boolean isAutoIncrement,
            List<AccessField> idlist,
            OperateType operateType,
            boolean updateIsSkipNull,
            List<AccessField> updateList,
            List<AccessField> insertList) {
        AccessField accessField = new AccessField();
        accessField.setField(parentField);
        accessField.setColumnName(columnField);
        accessField.setEscapeColumnName(sqlNameEscape(columnField, dialect, false));
        Object o = Wd.wrapIf(fieldValue, wdFieldInfo);
        accessField.setColumnValue(o);
        accessField.setPlaceHolder(Wd.place(o));
        accessField.setAlias(Wd.alias(o));
        accessField.setGroup(index);
        accessField.setPkIs(pk);
        accessField.setAutoIncrementIs(isAutoIncrement);
        // 更新
        if (operateType == OperateType.UPDATE && !pk) {
            if (updateIsSkipNull) {
                if (!ObjectUtil.isEmpty(fieldValue)) updateList.add(accessField);
            } else {
                updateList.add(accessField);
            }
        } else if (operateType == OperateType.INSERT) {
            // 写入
            if (isAutoIncrement) {
                if (!ObjectUtil.isEmpty(Wd.value(accessField.getColumnValue()))) {
                    insertList.add(accessField);
                }
            } else {
                // feat: 如果是写入，且这个字段是主键，并且传入的时候没有给值，那么这里会根据字段类型进行赋值，只考虑long类型和String类型，其他无法确认
                if (pk && parentField != null && ObjectUtil.isEmpty(fieldValue)) {
                    Class<?> type = parentField.getType();
                    if (type == Long.class || type == long.class) {
                        Easy4jSeed easy4jSeed = Easy4j.getContext().get(MybatisPlusSnowSeed.class);
                        long l = easy4jSeed.nextIdLong();
                        objSetValue.accept(l);
                        Wd.setNewValue(accessField, l);
                    } else if (type == String.class) {
                        Easy4jSeed easy4jSeed = Easy4j.getContext().get(MybatisPlusSnowSeed.class);
                        String l = easy4jSeed.nextIdStr();
                        objSetValue.accept(l);
                        Wd.setNewValue(accessField, l);
                    }
                }
                insertList.add(accessField);
            }
        }
        if (pk) {
            idlist.add(accessField);
        }
        return accessField;

    }

    /**
     * 根据传入参数重新刷新上下文列表
     *
     * @param context 上下文
     * @param param   参数
     * @param <T>     泛型
     */
    public <T> void refreshContextByParam(RuntimeContext<T> context, T param) {
        Dialect dialect = context.getDialect();
        Class<T> clazz = context.getClazz();
        if (clazz == null || param == null) return;
        var fields = FIELD_CACHE.get(clazz).contextFields();
        OperateType operateType = context.getAccess().getOperateType();
        context.setOperateType(operateType);
        Access<T> access = context.getAccess();
        List<AccessField> idlist = new ArrayList<>();
        List<AccessField> updateList = new ArrayList<>();
        // 写入的字段，如果主键没有指定值，则不应该纳入写入字段里面
        List<AccessField> insertList = new ArrayList<>();
        List<AccessField> autoIncrementsList = new ArrayList<>();
        int columnIndex = 0;
        for (ContextField definition : fields) {
            Field field = definition.field();
            boolean pk = definition.pk();
            boolean isAutoIncrement = definition.autoIncrement();
            String columnField = context.getColumnInfoList().get(columnIndex++).getColumnName();
            WdFieldInfo wdFieldInfo = definition.wdFieldInfo();
            AccessField accessField = refreshParam(
                    new Consumer<Object>() {
                        @Override
                        public void accept(Object o) {
                            ReflectUtil.setFieldValue(param, field, o);
                        }
                    },
                    ReflectUtil.getFieldValue(param, field),
                    field,
                    wdFieldInfo,
                    columnField,
                    dialect,
                    0,
                    pk,
                    isAutoIncrement,
                    idlist,
                    operateType,
                    access.isSkipNullIs(),
                    updateList,
                    insertList
            );
            if (isAutoIncrement) {
                autoIncrementsList.add(accessField);
            }
        }
        context.setSql(null);
        context.setIdList(idlist);
        context.setAutoIncrementList(autoIncrementsList);
        context.setUpdateFields(updateList);
        context.setInsertFields(insertList);

    }


    /**
     * 解析WhereBuild
     *
     * @param where   条件构造器
     * @param context 上下文
     * @param <T>     泛型
     */
    public <T> void parseWhere(IWhere where, RuntimeContext<T> context) {
        List<Object> whereArgs = new ArrayList<>();
        String whereSql = null;
        List<String> selectFieldName = new ArrayList<>();
        if (where != null) {
            context.setPredicateRoot(where.getWhere().orElse(null));
            whereSql = where.buildQuery(whereArgs, context, context.isSkipTail());
            List<Condition> selectFields = where.getSelectFields();
            if (ListTs.isNotEmpty(selectFields)) {
                selectFieldName = selectFields.stream()
                        .filter(e -> StrUtil.isNotBlank(e.getColumn()))
                        .map(e -> fn(e.getColumn()))
                        .toList();
            }

            String last = where.getLast();
            context.setLastSql(last);
        }
        context.setWhereSql(whereSql);
        context.setSelectFields(selectFieldName);
        Dialect dialect = context.getDialect();
        context.setEscapeSelectFields(selectFieldName.stream().map(dialect::escape).toList());
        context.setWhereArgs(whereArgs);
    }

    /**
     * 情况上下文中关于where 解析的值
     *
     * @param context 上下文
     * @param <T>     泛型
     */
    public <T> void clearWhere(RuntimeContext<T> context) {
        context.setWhereSql(null);
        context.setSelectFields(null);
        context.setEscapeSelectFields(null);
        context.setWhereArgs(null);
        context.setArgNamePrefix(null);
    }

    /**
     * 解析UpdateBuild
     *
     * @param update  条件构造器
     * @param context 上下文
     * @param <T>     泛型
     */
    public <T> void parseUpdate(IWhere update, RuntimeContext<T> context) {
        List<Object> whereArgs = new ArrayList<>();
        List<Object> updateArgs = new ArrayList<>();
        List<String> selectFieldName = new ArrayList<>();
        // 解析更新条件
        List<String> sqlSet = update.buildUpdate(updateArgs, context);
        if (ListTs.isEmpty(sqlSet)) throw new AccessException("更新操作至少需要一个 SET 字段");
        // 解析where条件
        context.setPredicateRoot(update.getUpdate().flatMap(IWhere::getWhere).orElse(null));
        String whereSql = update.buildQuery(whereArgs, context, context.isSkipTail());
        List<Condition> selectFields = update.getSelectFields();
        if (ListTs.isNotEmpty(selectFields)) {
            selectFieldName = selectFields.stream()
                    .filter(e -> StrUtil.isNotBlank(e.getColumn()))
                    .map(e -> fn(e.getColumn()))
                    .toList();
        }
        String last = update.getLast();

        context.setLastSql(last);
        context.setSqlSet(sqlSet);
        context.setUpdateArgs(updateArgs);
        context.setWhereSql(whereSql);
        context.setSelectFields(selectFieldName);
        Dialect dialect = context.getDialect();
        context.setEscapeSelectFields(selectFieldName.stream().map(dialect::escape).toList());
        context.setWhereArgs(whereArgs);
    }

    /**
     * 单条语句按准备、构建、执行前校验、执行、结果回调的顺序运行。
     * 分页和多条更新可复用连接，插件附加条件与语句耗时仅在当前语句生效。
     *
     * @param context 当前访问上下文
     * @param skipParseSql 直接执行调用方传入的 SQL 时为真
     * @param <T> 实体类型
     */
    public <T> void resolveContext(RuntimeContext<T> context, boolean skipParseSql) {
        context.setSkipParseSql(skipParseSql);
        context.setRestrictions(null);
        context.setUserPredicate(false);
        List<IPlugin> plugins = Plugins.list(context);
        long startedNanos = plugins.isEmpty() ? 0L : SystemClock.nanoTime();
        Throwable statementFailure = null;
        try {
            for (var plugin : plugins) plugin.contextPrepared(context);
            Access<T> access = context.getAccess();
            if (access != null) {
                if (access.getWhere() != null) parseWhere(access.getWhere(), context);
                if (access.getUpdate() != null) parseUpdate(access.getUpdate(), context);
            }
            if (context.getRestrictions() != null) throw new AccessException("条件构造器未应用插件过滤条件");
            if (!skipParseSql) SqlFactory.parse(context);
            if (StrUtil.isBlank(context.getSql())) throw new AccessException("SQL 不能为空");
            for (var plugin : plugins) plugin.beforeExecute(context);
            new SqlRunner().run(context);
            for (var plugin : plugins) plugin.beforeReturn(context);
        } catch (RuntimeException | Error failure) {
            statementFailure = failure;
            for (int index = plugins.size() - 1; index >= 0; index--) {
                try {
                    plugins.get(index).onError(context, failure);
                } catch (RuntimeException other) {
                    if (other != failure) failure.addSuppressed(other);
                }
            }
            throw failure;
        } finally {
            /*
             * 结果插件也可能抛错，等全部结果或异常回调结束后再记录一次最终状态。
             * 无插件时跳过计时和通知，不在可复用的上下文里残留上条语句的状态。
             */
            if (!plugins.isEmpty()) {
                Plugins.afterStatement(plugins, context, SystemClock.nanoTime() - startedNanos, statementFailure);
            }
        }
    }


    /**
     * 转义
     *
     * @author bokun.li
     * @date 2025/9/4
     */
    public String sqlNameEscape(String name, Dialect dialect, boolean forceEscape) {
        if (this.accessConfig.isIgnoreEscape()) {
            return name;
        }
        if (forceEscape) {
            return dialect.forceEscape(name);
        } else {
            return dialect.escape(name);
        }
    }

    /**
     * 先清理插件，再按打开连接时的数据源交还 Spring，最后恢复嵌套调用之前的路由。
     *
     * @param context 已构造的上下文，空值直接跳过
     * @param <T> 实体类型
     */
    public <T> void releaseConnection(RuntimeContext<T> context) {
        if (context == null) return;
        try {
            Plugins.finish(context);
        } finally {
            try {
                DataSourceUtils.releaseConnection(context.getConnection(), context.getConnectionSource());
            } finally {
                ContextHolder.restore(context.previousRoute);
            }
        }
    }

    /**
     * 关闭resultset
     *
     * @param rs
     */
    public void close(ResultSet rs) {
        if (rs != null) {
            try {
                rs.close();
            } catch (Exception ignored) {

            }
        }
    }

    public void close(Connection rs) {
        if (rs != null) {
            try {
                rs.close();
            } catch (Exception ignored) {

            }
        }
    }

    public void close(Statement rs) {
        if (rs != null) {
            try {
                rs.close();
            } catch (Exception ignored) {

            }
        }
    }

    public void close(PsRes psRes) {
        if (psRes == null) {
            return;
        }
        Statement statement = psRes.getStatement();
        ResultSet resultSet = psRes.getResultSet();
        close(resultSet);
        List<ResultSet> resultSet2 = psRes.getResultSets();
        if (ListTs.isNotEmpty(resultSet2)) {
            for (ResultSet set : resultSet2) {
                close(set);
            }
        }

        close(statement);

    }

    /**
     * 按当前连接的异常信息翻译数据库错误，避免在共享翻译器上并发切换数据源和借用第二条连接。
     *
     * @param task 操作名称
     * @param sql 本次 SQL
     * @param sqlException JDBC 原始异常
     * @param dataSource 原调用的数据源，保留调用签名
     * @return Spring 数据访问异常
     */
    public static DataAccessException translate(String task, String sql, SQLException sqlException, DataSource dataSource) {
        var route = ContextHolder.current();
        String product = route == null || route.dbType() == null ? null : PRODUCTS.get(DatabaseVariants.baseType(route.dbType()));
        var translator = product == null ? STANDARD
                : TRANSLATORS.computeIfAbsent(product, SQLErrorCodeSQLExceptionTranslator::new);
        var translated = translator.translate(task, sql, sqlException);
        return translated != null ? translated : new org.springframework.jdbc.UncategorizedSQLException(task, sql, sqlException);
    }

    /**
     * 为扩展方言保留原来的条件拼接入口，与内置构造器共享仅分组、排序时的处理规则。
     *
     * @param prefix 已构建的 SQL 前缀
     * @param whereTxt 不含 WHERE 的条件，可为空
     * @return 完整的 SQL
     */
    public String appendWhere(String prefix, String whereTxt) {
        return SQL.of(prefix).CONDITIONS(whereTxt).toString();
    }

    /**
     * 只读取当前应用的 ORM 覆盖项。未配置或解析失败时沿用操作本身的默认设置。
     *
     * @return ORM 配置对象，无可用覆盖项时返回 null
     */
    public SpringOrmProperties getSpringOrmProperties() {
        try {
            var options = Easy4j.getOrmProperties();
            return options == null ? null : new SpringOrmProperties(options);
        } catch (Exception ignored) {
            /*
             * 沿用可选覆盖项的回退规则，下次调用重新读取，避免修复配置后仍使用旧值。
             */
            return null;
        }
    }
}
