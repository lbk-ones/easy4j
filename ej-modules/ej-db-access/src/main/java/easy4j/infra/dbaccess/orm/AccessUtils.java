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
package easy4j.infra.dbaccess.orm;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.jdbc.Wrapper;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.enums.DbType;
import easy4j.infra.common.utils.EasyMap;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.context.DataSourceContextHolder;
import easy4j.infra.context.api.seed.Easy4jSeed;
import easy4j.infra.context.api.seed.MybatisPlusSnowSeed;
import easy4j.infra.dbaccess.annotations.JdbcColumn;
import easy4j.infra.dbaccess.dialect.DialectFactory;
import easy4j.infra.dbaccess.dialect.Dialect;
import easy4j.infra.dbaccess.dialect.AbstractDialect;
import easy4j.infra.dbaccess.dialect.impl.*;
import easy4j.infra.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import easy4j.infra.dbaccess.dll.op.meta.PrimaryKeyMetadata;
import easy4j.infra.dbaccess.helper.JdbcHelper;
import easy4j.infra.dbaccess.orm.conditions.*;
import easy4j.infra.dbaccess.orm.conditions.wd.Wd;
import easy4j.infra.dbaccess.orm.conditions.wd.WdFieldInfo;
import easy4j.infra.dbaccess.orm.handler.TypeHandler;
import easy4j.infra.dbaccess.orm.plugin.IPlugin;
import easy4j.infra.dbaccess.orm.plugin.Plugins;
import easy4j.infra.dbaccess.orm.runner.LogSql;
import easy4j.infra.dbaccess.orm.runner.PsRes;
import easy4j.infra.dbaccess.orm.runner.SqlRunner;
import easy4j.infra.dbaccess.orm.sql.SqlFactory;
import easy4j.infra.dbaccess.orm.vendor.Vendor;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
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
 * 实例仅存放 AccessConfig，实体字段定义采用类级缓存。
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

    private static final EntityFields EMPTY_FIELDS = new EntityFields(new Field[0], List.of(), new ConcurrentHashMap<>());

    private static final Set<Class<?>> TEMPLATE_DIALECTS = Set.of(MysqlDialect.class, PostgresqlDialect.class,
            OracleDialect.class, H2Dialect.class, DB2Dialect.class, SQLServerDialect.class);

    private AccessConfig accessConfig;

    public AccessUtils(AccessConfig accessConfig) {
        this.accessConfig = accessConfig;
    }


    public Connection getConnection() {
        DataSource dataSource = accessConfig.getDataSource();
        try {
            Assert.notNull(dataSource);
            if (this.accessConfig.isInTransaction()) {
                String dataSourceKey = DataSourceContextHolder.getDataSourceKey();
                // 说明有指定的多数据库
                if (!StrUtil.equals(DataSourceContextHolder.DEFAULT_KEY, dataSourceKey) && dataSource instanceof AbstractRoutingDataSource) {
                    if (log.isDebugEnabled()) {
                        log.debug("db-access 数据源切换到  {}", dataSourceKey);
                    }
                    Connection connection = dataSource.getConnection();
                    connection.setAutoCommit(true);
                    return connection;
                }
                return DataSourceUtils.getConnection(dataSource);
            } else {
                Connection connection = dataSource.getConnection();
                connection.setAutoCommit(true);
                return connection;
            }
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("getConnection", null, e);
        }
    }

    /**
     * 根据配置，来决定是否要转下划线
     *
     * @param name_ 字段/表 的名称
     * @return
     */
    public String fn(String name_) {
        if (StrUtil.isBlank(name_)) return name_;
        String name = name_;
        if (accessConfig.isFieldNameToUnderline()) {
            name = StrUtil.toUnderlineCase(name);
        }
        // 这几种数据库会强制进行大小写转换 以此来优化使用体验
        String dbType = accessConfig.getDbType();
        if (accessConfig.isPgAutoLowerCase() && Objects.equals(dbType, DbType.POSTGRE_SQL.getDb())) {
            name = name.toLowerCase();
        }
        if (accessConfig.isOracleAutoUpperCase() && Objects.equals(dbType, DbType.ORACLE.getDb())) {
            name = name.toUpperCase();
        }
        if (accessConfig.isH2AutoUpperCase() && Objects.equals(dbType, DbType.H2.getDb())) {
            name = name.toUpperCase();
        }
        if (accessConfig.isDb2AutoUpperCase() && Objects.equals(dbType, DbType.DB2.getDb())) {
            name = name.toUpperCase();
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

    // 获取一个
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

    public <T> RuntimeContext<T> toContext(Access<T> access) {
        long bt = System.currentTimeMillis();
        Class<T> clazz = access.getClazz();
        if (!access.isReturnMap()) {
            assertNotNull(clazz, "clazz");
        }
        Plugins.init(access, this.getAccessConfig());
        ContextHolder.set(Plugins.getDataSource(access, this.getAccessConfig()));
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

        long l = System.currentTimeMillis();
        Connection connection = getConnection();
        long getConnectionTime = System.currentTimeMillis() - l;
        Dialect dialect = DialectFactory.get(connection);
        String dbType = dialect.getDbType();
        List<AccessField> columnInfoList = new ArrayList<>();
        List<AccessField> updateList = new LinkedList<>();
        // 写入的字段，如果主键没有指定值，则不应该纳入写入字段里面
        List<AccessField> insertList = new LinkedList<>();
        List<AccessField> idlist = new LinkedList<>();
        List<AccessField> autoIncrementsList = new LinkedList<>();
        long l2 = System.currentTimeMillis();
        EntityFields entityFields = clazz == null ? EMPTY_FIELDS : FIELD_CACHE.get(clazz);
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
                        AccessField accessField1 = accessField.cloneNew();
                        if (key instanceof Wd<?> wd) {
                            Object value = wd.getValue();
                            if (ObjectUtil.isEmpty(value)) {
                                throw new AccessException("primaryKey value is empty!");
                            }
                        }
                        // 如果指定了名称则这里替换name的名称
                        String name = Wd.name(key);
                        if (StrUtil.isNotBlank(name)) {
                            accessField1.setColumnName(name);
                            accessField1.setEscapeColumnName(sqlNameEscape(name, dialect, false));
                        }
                        accessField1.setPlaceHolder(Wd.place(key));
                        accessField1.setAlias(Wd.alias(key));
                        Wd.setNewValue(accessField1, key);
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
        Wrapper wrapper = AbstractDialect.dbVsWrapper.get(dbType);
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
                        boolean isPk = primaryKeyMetadata == null;
                        boolean isAutoincrement = StrUtil.equals("YES", databaseColumnMetadata.getIsAutoincrement());
                        WdFieldInfo wdFieldInfo = new WdFieldInfo();
                        if (index == 0) {
                            patchItem(wdFieldInfo, dialect, columnInfoList, autoIncrementsList, index, null, isPk, isAutoincrement, columnName);
                        }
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
                    index++;
                }
            } catch (SQLException e) {
                throw AccessUtils.translate("dynamic parse error", "", e, accessConfig.getDataSource());
            }
        }
    }

    public <T> void refreshContextByMap(RuntimeContext<T> context, EasyMap<String, Object> param) {
        Dialect dialect = context.getDialect();
        if (param == null) return;
        OperateType operateType = context.getOperateType();
        Access<T> access = context.getAccess();
        Connection connection = context.getConnection();
        List<AccessField> idlist = new LinkedList<>();
        List<AccessField> updateList = new LinkedList<>();
        // 写入的字段，如果主键没有指定值，则不应该纳入写入字段里面
        List<AccessField> insertList = new LinkedList<>();
        List<AccessField> autoIncrementsList = new LinkedList<>();
        String schema1 = access.getSchema();
        String tableName = access.getTableName();
        try {
            String catalog = connection.getCatalog();
            String schema = StrUtil.blankToDefault(schema1, connection.getSchema());
            List<DatabaseColumnMetadata> columns = dialect.getColumns(catalog, schema, tableName);
            List<PrimaryKeyMetadata> primaryKes = dialect.getPrimaryKes(catalog, schema, tableName);
            Map<String, PrimaryKeyMetadata> map = ListTs.toMap(primaryKes, PrimaryKeyMetadata::getColumnName);
            for (DatabaseColumnMetadata databaseColumnMetadata : columns) {
                String columnName = databaseColumnMetadata.getColumnName();
                PrimaryKeyMetadata primaryKeyMetadata = map.get(columnName);
                boolean isPk = primaryKeyMetadata == null;
                boolean isAutoincrement = StrUtil.equals("YES", databaseColumnMetadata.getIsAutoincrement());
                WdFieldInfo wdFieldInfo = new WdFieldInfo();
                Object ignoreCame = param.getIgnoreCame(columnName, true);
                refreshParam(
                        o -> {
                        },
                        ignoreCame,
                        null,
                        wdFieldInfo,
                        columnName,
                        dialect,
                        0,
                        isPk,
                        isAutoincrement,
                        idlist,
                        operateType,
                        access.isSkipNullIs(),
                        updateList,
                        insertList
                );
            }
        } catch (SQLException e) {
            throw AccessUtils.translate("dynamic parse error", "", e, accessConfig.getDataSource());
        }


        context.setSql(null);
        context.setIdList(idlist);
        context.setAutoIncrementList(autoIncrementsList);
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
        Field[] fields = ReflectUtil.getFields(clazz);
        OperateType operateType = context.getOperateType();
        Access<T> access = context.getAccess();
        List<AccessField> idlist = new LinkedList<>();
        List<AccessField> updateList = new LinkedList<>();
        // 写入的字段，如果主键没有指定值，则不应该纳入写入字段里面
        List<AccessField> insertList = new LinkedList<>();
        List<AccessField> autoIncrementsList = new LinkedList<>();
        for (Field field : fields) {
            if (skipColumn(field)) continue;
            boolean pk = isPk(field);
            boolean isAutoIncrement = isAutoIncrement(field);
            String columnField = getColumnNameFormField(field);
            WdFieldInfo wdFieldInfo = resolveWdField(field);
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
        // 解析where条件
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
     * 解析sql并执行
     *
     * @param context      上下文
     * @param skipParseSql 是否跳过解析sql,因为有些sql是从外部传进来的 有必要做这个判断
     * @param <T>          泛型
     */
    public <T> void resolveContext(RuntimeContext<T> context, boolean skipParseSql) {
        context.setSkipParseSql(skipParseSql);
        List<IPlugin> plugins = Plugins.list(context);
        for (IPlugin plugin : plugins) {
            plugin.contextPrepared(context);
        }
        Access<T> access = context.getAccess();
        if (access != null) {
            IWhere where = access.getWhere();
            if (where != null) this.parseWhere(where, context);
            IWhere update = access.getUpdate();
            if (update != null) this.parseUpdate(update, context);
        }
        if (!skipParseSql) SqlFactory.parse(context);
        String sql = context.getSql();
        if (StrUtil.isBlank(sql)) {
            throw new AccessException("sql is not be empty!");
        }

        SqlRunner sqlRunner = new SqlRunner();
        sqlRunner.run(context);
        for (IPlugin plugin : plugins) {
            plugin.beforeReturn(context);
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
     * 释放连接
     *
     * @param context
     * @param <T>
     */
    public <T> void releaseConnection(RuntimeContext<T> context) {
        ContextHolder.remove();
        Plugins.finish(context);
        if (context != null) {
            Connection connection = context.getConnection();
            DataSourceUtils.releaseConnection(connection, context.getConfig().getDataSource());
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

    private static final SQLErrorCodeSQLExceptionTranslator sqlErrorCodeSQLExceptionTranslator = new SQLErrorCodeSQLExceptionTranslator();


    public static DataAccessException translate(String task, String sql, SQLException sqlException, DataSource dataSource) {
        DataAccessException translate = null;
        try {
            sqlErrorCodeSQLExceptionTranslator.setDataSource(dataSource);
            translate = sqlErrorCodeSQLExceptionTranslator.translate(task, sql, sqlException);
        } catch (Exception ignored) {
        }
        if (translate == null) {
            throw new AccessException(sqlException);
        }
        return translate;
    }

    /**
     * 拼接 where 语句
     *
     * @param prefix   前缀
     * @param whereTxt where条件字符串
     * @return 拼接之后的词
     */
    public String appendWhere(String prefix, String whereTxt) {
        String TEMP = prefix;
        if (!StrUtil.endWith(TEMP, SP.SPACE)) {
            TEMP += SP.SPACE;
        }
        if (StrUtil.isNotBlank(whereTxt)) {
            String trim = whereTxt.trim();
            if (StrUtil.startWithIgnoreCase(trim, "order by") || StrUtil.startWithIgnoreCase(trim, "group by")) {
                TEMP += whereTxt;
            } else {
                TEMP += "where" + SP.SPACE + whereTxt;
            }
        }
        return TEMP;
    }

    /**
     * 使用当前绑定的 Easy4j 环境绑定 ORM 配置。
     *
     * @return 已绑定或回退的 ORM 配置对象
     */
    public SpringOrmProperties getSpringOrmProperties() {
        try {
            var options = Easy4j.getEjSysProperties().getOrm();
            return options == null ? null : new SpringOrmProperties(options);
        } catch (Exception ignored) {

        }
        return null;
    }
}
