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
package easy4j.infra.dbaccess.orm.vendor;

import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.annotations.JdbcColumn;
import easy4j.infra.dbaccess.annotations.JdbcIgnore;
import easy4j.infra.dbaccess.annotations.JdbcTable;
import easy4j.infra.dbaccess.dll.DDLField;
import easy4j.infra.dbaccess.dll.DDLTable;
import jakarta.persistence.*;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.Objects;

/**
 * 读取 JDBC、JPA 和 DDL 注解。字段注解按实际声明解析，ORM 在实体类型级别缓存解析后的字段元数据。
 */
public class DefaultVendorSpi extends AbsVendorSpi {
    private static final String NA = "df-";

    private static final Map<String, Object> CACHE = MapUtil.weakKeyMap();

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

    @Override
    public String getSchema(Class<?> clazz) {
        String s = NA + clazz.getName() + SP.HASH + "getSchema";
        return (String) CACHE.computeIfAbsent(s, object -> {
            JdbcTable annotation = clazz.getAnnotation(JdbcTable.class);
            String schema = null;
            if (null != annotation && StrUtil.isNotBlank(annotation.name())) {
                schema = annotation.schema();
            }
            return schema;
        });

    }

    @Override
    public String getTableName(Class<?> clazz) {
        String s = NA + clazz.getName() + SP.HASH + "getTableName";
        return (String) CACHE.computeIfAbsent(s, object -> {
            JdbcTable annotation = clazz.getAnnotation(JdbcTable.class);
            String tableName = null;
            if (null != annotation && StrUtil.isNotBlank(annotation.name())) {
                tableName = annotation.name();
            }
            if (StrUtil.isBlank(tableName) && clazz.isAnnotationPresent(Table.class)) {
                Table table = clazz.getAnnotation(Table.class);
                if (Objects.nonNull(table)) {
                    tableName = table.name();
                }
            }
            if (StrUtil.isBlank(tableName) && clazz.isAnnotationPresent(DDLTable.class)) {
                DDLTable annotation2 = clazz.getAnnotation(DDLTable.class);
                tableName = annotation2.tableName();
            }
            return tableName;
        });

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
