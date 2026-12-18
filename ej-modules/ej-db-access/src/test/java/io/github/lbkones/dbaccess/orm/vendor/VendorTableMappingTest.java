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
package io.github.lbkones.dbaccess.orm.vendor;

import com.baomidou.mybatisplus.annotation.TableName;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.DDLTable;
import jakarta.persistence.Table;
import org.junit.jupiter.api.Test;
import org.springframework.asm.AnnotationVisitor;
import org.springframework.asm.ClassWriter;
import org.springframework.asm.Opcodes;
import org.springframework.asm.Type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 验证表映射缓存保留各 SPI 的空值、优先级及类加载器隔离规则。
 * 测试实体只提供注解，不需要连接数据库。
 */
class VendorTableMappingTest {
    private final DefaultVendorSpi defaults = new DefaultVendorSpi();
    private final MybatisPlusVendorSpi mybatis = new MybatisPlusVendorSpi();

    /**
     * 重复查询未映射实体时，两个 SPI 保留各自的缺省值，只有聚合入口负责回退到类名。
     */
    @Test
    void preservesMissingMappingAndFallback() {
        for (int i = 0; i < 2; i++) {
            assertNull(defaults.getTableName(Unmapped.class));
            assertNull(defaults.getSchema(Unmapped.class));
            assertEquals("", mybatis.getTableName(Unmapped.class));
            assertEquals("", mybatis.getSchema(Unmapped.class));
            assertNull(Vendor.getSchema(Unmapped.class));
            assertNull(Vendor.getTableName(Unmapped.class, true));
            assertEquals("Unmapped", Vendor.getTableName(Unmapped.class, false));
        }
        assertNull(Vendor.getTableName(null, false));
        assertNull(Vendor.getSchema(null));
    }

    /**
     * 验证 JDBC、JPA、DDL 与 MyBatis-Plus 的优先级，模式名按各自规则独立回退。
     */
    @Test
    void respectsAnnotationPriorityAndBlankNames() {
        assertEquals("jdbc_orders", Vendor.getTableName(JdbcOrder.class, true));
        assertEquals("jdbc_schema", Vendor.getSchema(JdbcOrder.class));
        assertEquals("jpa_orders", Vendor.getTableName(JpaOrder.class, true));
        assertNull(defaults.getSchema(JpaOrder.class));
        assertEquals("mp_schema", Vendor.getSchema(JpaOrder.class));
        assertEquals("ddl_orders", Vendor.getTableName(DdlOrder.class, true));
        assertEquals("", defaults.getTableName(MybatisOrder.class));
        assertEquals("mp_orders", Vendor.getTableName(MybatisOrder.class, true));
    }

    /**
     * 模拟两个应用同时加载全限定名相同的实体。旧缓存以类名拼接键，第二个应用可能误用第一个应用的映射。
     */
    @Test
    void isolatesMappingsForSameNameInDifferentClassLoaders() {
        Class<?> first = new EntityLoader().defineEntity("first");
        Class<?> second = new EntityLoader().defineEntity("second");
        assertEquals(first.getName(), second.getName());
        assertNotSame(first.getClassLoader(), second.getClassLoader());

        for (Class<?> type : new Class<?>[]{first, second, first}) {
            String tenant = type == first ? "first" : "second";
            assertEquals(tenant + "_jdbc", Vendor.getTableName(type, true));
            assertEquals(tenant + "_schema", Vendor.getSchema(type));
            assertEquals(tenant + "_mp", mybatis.getTableName(type));
            assertEquals(tenant + "_mp_schema", mybatis.getSchema(type));
        }
    }

    /**
     * 每个加载器仅定义一个测试实体，共享父加载器的映射注解，测试结束后可随实体类释放。
     */
    private static final class EntityLoader extends ClassLoader {
        /**
         * 使用测试类的加载器解析注解，以兼容测试运行器提供的隔离类路径。
         */
        private EntityLoader() {
            super(VendorTableMappingTest.class.getClassLoader());
        }

        /**
         * 构造只含运行时表注解的同名实体，避免在测试中启动编译器或写入文件。
         *
         * @param tenant 区分不同应用的映射前缀
         * @return 当前加载器独有的实体类
         */
        private Class<?> defineEntity(String tenant) {
            ClassWriter writer = new ClassWriter(0);
            writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "example/Order", null, "java/lang/Object", null);
            AnnotationVisitor jdbc = writer.visitAnnotation(Type.getDescriptor(JdbcTable.class), true);
            jdbc.visit("name", tenant + "_jdbc");
            jdbc.visit("schema", tenant + "_schema");
            jdbc.visitEnd();
            AnnotationVisitor mp = writer.visitAnnotation(Type.getDescriptor(TableName.class), true);
            mp.visit("value", tenant + "_mp");
            mp.visit("schema", tenant + "_mp_schema");
            mp.visitEnd();
            writer.visitEnd();
            byte[] bytes = writer.toByteArray();
            return defineClass("example.Order", bytes, 0, bytes.length);
        }
    }

    /**
     * 无注解实体，验证缺省映射。
     */
    private static class Unmapped {
    }

    /**
     * 同时声明所有表名时，优先使用 JDBC 映射。
     */
    @JdbcTable(name = "jdbc_orders", schema = "jdbc_schema")
    @Table(name = "jpa_orders")
    @DDLTable(tableName = "ddl_orders")
    @TableName(value = "mp_orders", schema = "mp_schema")
    private static class JdbcOrder {
    }

    /**
     * 空白 JDBC 表名使其模式名失效，JPA 提供表名，MyBatis-Plus 独立提供模式名。
     */
    @JdbcTable(name = " ", schema = "ignored")
    @Table(name = "jpa_orders", schema = "ignored")
    @DDLTable(tableName = "ddl_orders")
    @TableName(schema = "mp_schema")
    private static class JpaOrder {
    }

    /**
     * 空白 JPA 表名允许继续解析 DDL 表名。
     */
    @Table(name = " ")
    @DDLTable(tableName = "ddl_orders")
    @TableName("mp_orders")
    private static class DdlOrder {
    }

    /**
     * 未指定 JPA 表名时原始值为空字符串，由下一个 SPI 提供实际表名。
     */
    @Table
    @TableName("mp_orders")
    private static class MybatisOrder {
    }
}
