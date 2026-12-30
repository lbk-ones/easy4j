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

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.bean.ReflectUtil;
import java.lang.reflect.Field;
import java.sql.JDBCType;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcIgnore;
import io.github.lbkones.common.utils.EasyMap;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.dialect.DialectFactory;
import io.github.lbkones.dbaccess.dialect.impl.MysqlDialect;
import io.github.lbkones.dbaccess.dialect.impl.SQLServerDialect;
import io.github.lbkones.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import io.github.lbkones.dbaccess.orm.vendor.Vendor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 验证数据库访问工具的字段映射、连接和配置行为，每个用例独立创建访问实例并清理线程状态。
 */
class AccessUtilsTest {
    private AccessConfig config;
    private AccessUtils utils;
    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        ContextHolder.remove();
        config = new AccessConfig();
        config.setIgnoreEscape(true);
        connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn("MySQL");
        utils = spy(new AccessUtils(config));
        doReturn(connection).when(utils).getConnection();
    }

    @AfterEach
    void tearDown() {
        ContextHolder.remove();
    }

    /**
     * 未设置时不产生覆盖项，配置异常可回退，修复后同一个访问实例应读取到最新值。
     */
    @Test
    void reloadsOnlyOrmOverrides() {
        var environment = new StandardEnvironment();
        var sources = environment.getPropertySources();
        try (var ignored = Easy4j.useEnvironment(environment)) {
            assertNull(utils.getSpringOrmProperties());
            sources.addFirst(new MapPropertySource("orm", Map.of("easy4j.orm.slow-sql-time", "invalid")));
            assertNull(utils.getSpringOrmProperties());
            /*
             * 故意保留不合法的无关配置，确保 ORM 不触发全局绑定。
             */
            sources.replace("orm", new MapPropertySource("orm", Map.of(
                    "easy4j.orm.slow-sql-time", 25, "easy4j.server-port", "invalid")));
            assertEquals(25L, utils.getSpringOrmProperties().getSlowSqlTime());
            sources.remove("orm");
            assertNull(utils.getSpringOrmProperties());
        }
    }

    /**
     * 验证订单与投影拥有同名同类型字段时，各自保留主键、自增、列名和忽略配置。
     * 使用框架的 SPI 入口覆盖 JDBC 和 MyBatis-Plus 两种字段声明。
     */
    @Test
    void keepsFieldMappingsSeparateAcrossEntities() {
        Field orderId = ReflectUtil.getField(OrderFieldMappings.class, "orderRef");
        Field projectionId = ReflectUtil.getField(ProjectionFieldMappings.class, "orderRef");
        assertTrue(Vendor.isPk(orderId));
        assertFalse(Vendor.isPk(projectionId));
        assertTrue(Vendor.isAutoIncrement(orderId));
        assertFalse(Vendor.isAutoIncrement(projectionId));
        assertEquals("order_id", Vendor.getColumnName(orderId));
        assertEquals("order_ref", Vendor.getColumnName(projectionId));
        assertTrue(Vendor.skipColumn(ReflectUtil.getField(OrderFieldMappings.class, "deliveryInfo")));
        assertFalse(Vendor.skipColumn(ReflectUtil.getField(ProjectionFieldMappings.class, "deliveryInfo")));

        Field generatedId = ReflectUtil.getField(OrderFieldMappings.class, "sequence");
        Field assignedId = ReflectUtil.getField(ProjectionFieldMappings.class, "sequence");
        assertTrue(Vendor.isAutoIncrement(generatedId));
        assertFalse(Vendor.isAutoIncrement(assignedId));
        Field orderState = ReflectUtil.getField(OrderFieldMappings.class, "deliveryState");
        Field projectionState = ReflectUtil.getField(ProjectionFieldMappings.class, "deliveryState");
        assertEquals("order_state", Vendor.getColumnName(orderState));
        assertEquals("projection_state", Vendor.getColumnName(projectionState));
        assertTrue(Vendor.skipColumn(orderState));
        assertFalse(Vendor.skipColumn(projectionState));
    }

    /**
     * 订单字段声明，包含由数据库生成的主键和无需映射的字段。
     */
    private static class OrderFieldMappings {
        @JdbcColumn(name = "order_id", isPrimaryKey = true, autoIncrement = true)
        private Long orderRef;
        @JdbcIgnore
        private String deliveryInfo;
        @TableId(type = IdType.AUTO)
        private Long sequence;
        @TableField(value = "order_state", exist = false)
        private String deliveryState;
    }

    /**
     * 投影字段声明，使用相同的 Java 字段名和类型，以及独立的映射规则。
     */
    private static class ProjectionFieldMappings {
        @JdbcColumn(name = "order_ref")
        private Long orderRef;
        private String deliveryInfo;
        @TableId(type = IdType.INPUT)
        private Long sequence;
        @TableField("projection_state")
        private String deliveryState;
    }

    @Test
    void batchInsertPreservesOrderNullFilteringAndColumnMetadata() {
        BatchRow first = new BatchRow(null, "first");
        BatchRow second = new BatchRow(7L, "second");
        // 一个只能遍历一次的 Iterable，同时覆盖 param 与 params 合并和 null 过滤。
        AtomicBoolean iterated = new AtomicBoolean();
        Iterable<BatchRow> params = () -> {
            assertFalse(iterated.getAndSet(true));
            return Arrays.asList(null, second, null).iterator();
        };
        Access<BatchRow> access = access(OperateType.INSERT)
                .setParam(first).setParams(params);

        RuntimeContext<BatchRow> context = utils.toContext(access);

        assertEquals(List.of(first, second), context.getParams());
        assertEquals(List.of("batch_id", "display_name"), names(context.getColumnInfoList()));
        assertEquals(List.of("display_name", "batch_id", "display_name"), names(context.getInsertFields()));
        assertEquals(List.of(0, 1, 1), groups(context.getInsertFields()));
        assertEquals(List.of(0, 1), groups(context.getIdList()));
        assertNull(Wd.value(context.getIdList().get(0).getColumnValue()));
        assertEquals(7L, Wd.value(context.getIdList().get(1).getColumnValue()));
        assertEquals(1, context.getAutoIncrementList().size());
        assertSame(context.getColumnInfoList().get(0), context.getAutoIncrementList().get(0));
        for (AccessField field : context.getInsertFields()) {
            if ("display_name".equals(field.getColumnName())) {
                assertEquals("upper(?)", field.getPlaceHolder());
                assertEquals("label", field.getAlias());
                assertEquals(JDBCType.VARCHAR, ((Wd<?>) field.getColumnValue()).getJdbcType());
            }
        }
    }

    @Test
    void batchUpdatePreservesSkipNullAndGroups() {
        Access<BatchRow> access = access(OperateType.UPDATE).setSkipNullIs(true)
                .setParams(List.of(new BatchRow(1L, null), new BatchRow(2L, "second")));

        RuntimeContext<BatchRow> context = utils.toContext(access);

        assertEquals(List.of("display_name"), names(context.getUpdateFields()));
        assertEquals(List.of(1), groups(context.getUpdateFields()));
        assertEquals("second", Wd.value(context.getUpdateFields().get(0).getColumnValue()));
        assertEquals(List.of(0, 1), groups(context.getIdList()));
        assertTrue(context.getInsertFields().isEmpty());

        context = utils.toContext(access.setSkipNullIs(false));
        assertEquals(List.of(0, 1), groups(context.getUpdateFields()));
        assertNull(context.getUpdateFields().get(0).getColumnValue());
    }

    @Test
    void noParamsPreservesPrimaryKeysAndColumnMetadata() {
        RuntimeContext<BatchRow> context = utils.toContext(access(OperateType.SELECT)
                .setParams(Arrays.asList(null, null)).setPrimaryKeys(List.of(3L, 4L)));

        assertTrue(context.getParams().isEmpty());
        assertEquals(List.of("batch_id", "display_name"), names(context.getColumnInfoList()));
        assertEquals(List.of(3L, 4L), context.getIdList().stream()
                .map(field -> Wd.value(field.getColumnValue())).toList());
        assertEquals(List.of(0, 0), groups(context.getIdList()));
        assertTrue(context.getInsertFields().isEmpty());
        assertTrue(context.getUpdateFields().isEmpty());
    }

    @Test
    void cachedMetadataStillUsesCurrentConfiguration() {
        Access<BatchRow> access = access(OperateType.INSERT)
                .setParams(List.of(new BatchRow(1L, "first"), new BatchRow(2L, "second")));
        assertEquals(List.of("batch_id", "display_name"), names(utils.toContext(access).getColumnInfoList()));
        config.setFieldNameToUnderline(false);
        assertEquals(List.of("batchId", "displayName"), names(utils.toContext(access).getColumnInfoList()));
    }

    @Test
    void allIgnoredFieldsStillPreserveParams() {
        IgnoredRow first = new IgnoredRow();
        IgnoredRow second = new IgnoredRow();
        RuntimeContext<IgnoredRow> context = utils.toContext(new Access<IgnoredRow>()
                .setClazz(IgnoredRow.class).setOperateType(OperateType.INSERT).setParams(List.of(first, second)));
        assertEquals(List.of(first, second), context.getParams());
        assertTrue(context.getColumnInfoList().isEmpty());
        assertTrue(context.getInsertFields().isEmpty());
    }

    @Test
    void fieldMetadataIsSharedAcrossCallsAndAccessUtilsInstances() throws Exception {
        Access<CachedRow> access = new Access<CachedRow>().setClazz(CachedRow.class)
                .setOperateType(OperateType.INSERT).setParam(new CachedRow("first"));
        try (MockedStatic<Vendor> vendor = mockStatic(Vendor.class, CALLS_REAL_METHODS);
             MockedStatic<AccessUtils> staticUtils = mockStatic(AccessUtils.class, CALLS_REAL_METHODS)) {
            RuntimeContext<CachedRow> first = utils.toContext(access);
            // 修改返回上下文不能污染缓存，也不能串入下一次调用。
            first.getColumnInfoList().get(0).setColumnName("modified");
            AccessUtils another = spy(new AccessUtils(config));
            doReturn(connection).when(another).getConnection();
            RuntimeContext<CachedRow> second = another.toContext(access.setParam(new CachedRow("second")));
            RuntimeContext<CachedRow> empty = another.toContext(access.setParam(null));
            assertEquals(List.of("cached_value"), names(second.getColumnInfoList()));
            assertEquals("second", Wd.value(second.getInsertFields().get(0).getColumnValue()));
            assertEquals(List.of("cached_value"), names(empty.getColumnInfoList()));
            assertNull(empty.getColumnInfoList().get(0).getColumnValue());
            assertNotSame(first.getColumnInfoList().get(0), second.getColumnInfoList().get(0));
            assertNotSame(first.getInsertFields().get(0), second.getInsertFields().get(0));
            Field field = ReflectUtil.getField(CachedRow.class, "cachedValue");
            vendor.verify(() -> Vendor.skipColumn(field), times(1));
            vendor.verify(() -> Vendor.isPk(field), times(1));
            vendor.verify(() -> Vendor.isAutoIncrement(field), times(1));
            vendor.verify(() -> Vendor.getColumnName(field), times(1));
            staticUtils.verify(() -> AccessUtils.resolveWdField(field), times(1));
        }
    }

    @Test
    void dynamicMapMetadataIsReadOnEveryCall() throws Exception {
        Dialect dialect = mock(Dialect.class);
        when(dialect.getDbType()).thenReturn("mysql");
        DatabaseColumnMetadata firstColumn = new DatabaseColumnMetadata();
        firstColumn.setColumnName("first_column");
        DatabaseColumnMetadata secondColumn = new DatabaseColumnMetadata();
        secondColumn.setColumnName("second_column");
        when(dialect.getColumns(null, null, "dynamic_table"))
                .thenReturn(List.of(firstColumn), List.of(secondColumn));
        when(dialect.getPrimaryKes(null, null, "dynamic_table")).thenReturn(List.of());
        Access<Object> access = new Access<>().setReturnMap(true).setTableName("dynamic_table")
                .setOperateType(OperateType.INSERT)
                .setMapParams(List.of(EasyMap.of("first_column", "first")));
        try (MockedStatic<DialectFactory> factory = mockStatic(DialectFactory.class)) {
            factory.when(() -> DialectFactory.get(connection)).thenReturn(dialect);
            RuntimeContext<Object> first = utils.toContext(access);
            RuntimeContext<Object> second = utils.toContext(access
                    .setMapParams(List.of(EasyMap.of("second_column", "second"))));
            assertEquals(List.of("first_column"), names(first.getColumnInfoList()));
            assertEquals(List.of("second_column"), names(second.getColumnInfoList()));
            assertEquals("first", Wd.value(first.getInsertFields().get(0).getColumnValue()));
            assertEquals("second", Wd.value(second.getInsertFields().get(0).getColumnValue()));
            verify(dialect, times(2)).getColumns(null, null, "dynamic_table");
            verify(dialect, times(2)).getPrimaryKes(null, null, "dynamic_table");
        }
    }

    @Test
    void patchTemplatesAreReusedWithoutSharingMutableFields() {
        Access<BatchRow> access = access(OperateType.SELECT);
        RuntimeContext<BatchRow> first = utils.toContext(access);
        AccessField id = first.getColumnInfoList().get(0);
        id.setColumnName("modified");
        id.setEscapeColumnName("modified_escape");
        id.setColumnValue(99L);
        id.setGroup(7);
        id.setPkIs(false);
        id.setAutoIncrementIs(false);
        id.setSkipPsSet(true);
        AccessField name = first.getColumnInfoList().get(1);
        name.setAlias("modified_alias");
        name.setPlaceHolder("modified_placeholder");
        clearInvocations(utils);

        RuntimeContext<BatchRow> second = utils.toContext(access);

        assertEquals(List.of("batch_id", "display_name"), names(second.getColumnInfoList()));
        AccessField secondId = second.getColumnInfoList().get(0);
        assertNotSame(id, secondId);
        assertEquals("batch_id", secondId.getEscapeColumnName());
        assertNull(secondId.getColumnValue());
        assertEquals(0, secondId.getGroup());
        assertTrue(secondId.isPkIs());
        assertTrue(secondId.isAutoIncrementIs());
        assertFalse(secondId.isSkipPsSet());
        assertSame(secondId, second.getAutoIncrementList().get(0));
        assertEquals("label", second.getColumnInfoList().get(1).getAlias());
        assertEquals("upper(?)", second.getColumnInfoList().get(1).getPlaceHolder());
        verify(utils, never()).fn("batchId");
        verify(utils, never()).fn("displayName");
        verify(utils, never()).sqlNameEscape(eq("batch_id"), any(Dialect.class), eq(false));
        verify(utils, never()).sqlNameEscape(eq("display_name"), any(Dialect.class), eq(false));
    }

    @Test
    void templateCacheUsesCurrentDialectAndEscapeConfiguration() {
        Access<ReservedRow> access = new Access<ReservedRow>().setClazz(ReservedRow.class)
                .setOperateType(OperateType.SELECT);
        try (MockedStatic<DialectFactory> factory = mockStatic(DialectFactory.class)) {
            factory.when(() -> DialectFactory.get(connection)).thenReturn(new MysqlDialect(connection));
            assertEquals("order", utils.toContext(access).getColumnInfoList().get(0).getEscapeColumnName());
            config.setIgnoreEscape(false);
            assertEquals("`order`", utils.toContext(access).getColumnInfoList().get(0).getEscapeColumnName());
            SQLServerDialect sqlServer = spy(new SQLServerDialect(connection));
            doReturn(DbType.SQL_SERVER.getDb()).when(sqlServer).getDbType();
            factory.when(() -> DialectFactory.get(connection)).thenReturn(sqlServer);
            assertEquals("[order]", utils.toContext(access).getColumnInfoList().get(0).getEscapeColumnName());
            config.setIgnoreEscape(true);
            assertEquals("order", utils.toContext(access).getColumnInfoList().get(0).getEscapeColumnName());
        }
    }

    @Test
    void customDialectTemplatesAreNotCached() {
        Access<ReservedRow> access = new Access<ReservedRow>().setClazz(ReservedRow.class)
                .setOperateType(OperateType.SELECT);
        config.setIgnoreEscape(false);
        Dialect dialect = mock(Dialect.class);
        when(dialect.getDbType()).thenReturn("mysql");
        when(dialect.escape("order")).thenReturn("first_escape", "second_escape");
        try (MockedStatic<DialectFactory> factory = mockStatic(DialectFactory.class)) {
            factory.when(() -> DialectFactory.get(connection)).thenReturn(dialect);
            assertEquals("first_escape", utils.toContext(access).getColumnInfoList().get(0).getEscapeColumnName());
            assertEquals("second_escape", utils.toContext(access).getColumnInfoList().get(0).getEscapeColumnName());
        }
    }

    private Access<BatchRow> access(OperateType type) {
        return new Access<BatchRow>().setClazz(BatchRow.class).setOperateType(type);
    }

    private List<String> names(List<AccessField> fields) {
        return fields.stream().map(AccessField::getColumnName).toList();
    }

    private List<Integer> groups(List<AccessField> fields) {
        return fields.stream().map(AccessField::getGroup).toList();
    }

    static class BatchRow {
        @JdbcColumn(name = "batchId", isPrimaryKey = true, autoIncrement = true)
        Long batchId;

        @JdbcIgnore
        String ignored = "ignored";

        @JdbcColumn(name = "displayName", alias = "label", placeHolder = "upper(?)", jdbcType = JDBCType.VARCHAR)
        String displayName;

        BatchRow(Long batchId, String displayName) {
            this.batchId = batchId;
            this.displayName = displayName;
        }
    }

    static class IgnoredRow {
        @JdbcIgnore
        String ignored;
    }

    static class CachedRow {
        @JdbcColumn(name = "cachedValue")
        String cachedValue;

        CachedRow(String value) {
            cachedValue = value;
        }
    }

    static class ReservedRow {
        @JdbcColumn(name = "order")
        String order;
    }
}
