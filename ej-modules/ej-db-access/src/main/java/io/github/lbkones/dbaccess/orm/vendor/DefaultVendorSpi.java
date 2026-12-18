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

import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcIgnore;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.pure.text.StrUtil;
import jakarta.persistence.*;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * 读取 JDBC、JPA 和 DDL 注解。表映射由同一实体类的并发调用共享，随类卸载释放。
 * 字段注解按实际声明解析，ORM 在实体类型级别缓存解析后的字段元数据。
 */
public class DefaultVendorSpi extends AbsVendorSpi {

    /**
     * 保存单个实体的不可变表映射，区分未声明的空值与注解显式返回的空字符串。
     *
     * @param name 表名，未指定时可为空
     * @param schema JDBC 模式名，未指定有效 JDBC 表名时为 null
     */
    private record TableMapping(String name, String schema) {
    }

    private static final ClassValue<TableMapping> TABLE_MAPPINGS = new ClassValue<>() {
        /**
         * 按类身份解析表映射，不同类加载器下的同名实体分别缓存。
         *
         * @param type 当前实体类，不能为空
         * @return 按 JDBC、JPA、DDL 优先级解析的表映射
         */
        @Override
        protected TableMapping computeValue(Class<?> type) {
            /*
             * 只有非空白的 JDBC 表名才能启用其模式名。回退到 JPA 或 DDL 时，
             * 保留最后一个注解的原始表名，由 Vendor 统一决定是否继续查找其他 SPI。
             */
            JdbcTable jdbc = type.getAnnotation(JdbcTable.class);
            if (jdbc != null && StrUtil.isNotBlank(jdbc.name())) {
                return new TableMapping(jdbc.name(), jdbc.schema());
            }
            Table table = type.getAnnotation(Table.class);
            String name = table == null ? null : table.name();
            if (StrUtil.isBlank(name)) {
                DDLTable ddl = type.getAnnotation(DDLTable.class);
                if (ddl != null) {
                    name = ddl.tableName();
                }
            }
            return new TableMapping(name, null);
        }
    };

    @Override
    public Integer getPriority() {
        return Integer.MIN_VALUE;
    }

    /**
     * 判断当前声明是否标记为主键。不同实体的同名同类型字段可以拥有各自的主键定义。
     *
     * @param field 当前实体字段，不能为空
     * @return 任一支持的注解将该字段标记为主键时返回真
     */
    @Override
    public boolean isPk(Field field) {
        JdbcColumn jdbc = field.getAnnotation(JdbcColumn.class);
        if ((jdbc != null && jdbc.isPrimaryKey()) || field.isAnnotationPresent(Id.class)) {
            return true;
        }
        DDLField ddl = field.getAnnotation(DDLField.class);
        return ddl != null && ddl.isPrimary();
    }

    /**
     * 按 DDL、JDBC、JPA 的先后顺序读取当前字段的显式列名。
     *
     * @param field 当前实体字段，不能为空
     * @return 配置的列名，未指定时返回空白或空值，由调用方决定默认列名
     */
    @Override
    public String getColumnName(Field field) {
        DDLField ddl = field.getAnnotation(DDLField.class);
        String name = ddl == null ? null : ddl.name();
        if (StrUtil.isBlank(name) && field.isAnnotationPresent(JdbcColumn.class)) {
            name = field.getAnnotation(JdbcColumn.class).name();
        }
        if (StrUtil.isBlank(name) && field.isAnnotationPresent(Column.class)) {
            name = field.getAnnotation(Column.class).name();
        }
        return name;
    }

    /**
     * 判断当前字段是否使用注解定义的数据库生成主键。
     *
     * @param field 当前实体字段，不能为空
     * @return 注解启用自增或指定 JPA AUTO 主键时返回真
     */
    @Override
    public boolean isAutoIncrement(Field field) {
        JdbcColumn jdbc = field.getAnnotation(JdbcColumn.class);
        if (jdbc != null && jdbc.isPrimaryKey() && jdbc.autoIncrement()) {
            return true;
        }
        GeneratedValue generated = field.getAnnotation(GeneratedValue.class);
        if (field.isAnnotationPresent(Id.class) && generated != null && generated.strategy() == GenerationType.AUTO) {
            return true;
        }
        DDLField ddl = field.getAnnotation(DDLField.class);
        return ddl != null && ddl.isPrimary() && ddl.isAutoIncrement();
    }

    /**
     * 读取有效 JDBC 表映射的模式名。
     *
     * @param clazz 实体类，不能为空
     * @return 注解中的模式名，未声明有效 JDBC 表名时为 null
     */
    @Override
    public String getSchema(Class<?> clazz) {
        return TABLE_MAPPINGS.get(clazz).schema();
    }

    /**
     * 读取实体的注解表名，不执行类名回退。
     *
     * @param clazz 实体类，不能为空
     * @return JDBC、JPA 或 DDL 表名，未指定时可能为 null 或空白
     */
    @Override
    public String getTableName(Class<?> clazz) {
        return TABLE_MAPPINGS.get(clazz).name();
    }

    /**
     * 判断当前字段是否应排除在持久化映射之外。
     *
     * @param field 当前实体字段，不能为空
     * @return 字段带有排除修饰符或显式忽略注解时返回真
     */
    @Override
    public boolean skipColumn(Field field) {
        int modifiers = field.getModifiers();
        return Modifier.isStatic(modifiers) || Modifier.isFinal(modifiers) || Modifier.isTransient(modifiers)
                || field.isAnnotationPresent(JdbcIgnore.class) || field.isAnnotationPresent(Transient.class);
    }
}
