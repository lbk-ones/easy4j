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

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.lang.reflect.Field;

/**
 * 读取 MyBatis-Plus 映射注解。表映射由同一实体类的并发调用共享，随类卸载释放。
 * 每个字段的注解从其声明读取，由 ORM 统一缓存实体字段定义。
 */
public class MybatisPlusVendorSpi extends AbsVendorSpi {

    /**
     * 保存单个实体的不可变 MyBatis-Plus 表映射。
     *
     * @param name 注解中的表名，未声明时为空字符串
     * @param schema 注解中的模式名，未声明时为空字符串
     */
    private record TableMapping(String name, String schema) {
    }

    private static final ClassValue<TableMapping> TABLE_MAPPINGS = new ClassValue<>() {
        /**
         * 按类身份解析映射，不同类加载器下的同名实体分别缓存。
         *
         * @param type 当前实体类，不能为空
         * @return 表名与模式名，未声明注解时两个值均为空字符串
         */
        @Override
        protected TableMapping computeValue(Class<?> type) {
            /*
             * MyBatis-Plus 允许独立指定模式名，不能因表名为空就丢弃模式名。
             */
            TableName mapping = type.getAnnotation(TableName.class);
            return mapping == null ? new TableMapping("", "") : new TableMapping(mapping.value(), mapping.schema());
        }
    };

    @Override
    public Integer getPriority() {
        return Integer.MIN_VALUE + 1;
    }

    @Override
    public boolean isPk(Field field) {
        return field.isAnnotationPresent(TableId.class);
    }

    /**
     * 读取当前字段上显式指定的 MyBatis-Plus 列名。
     *
     * @param field 当前实体字段，不能为空
     * @return 注解指定的列名，未声明注解时为空
     */
    @Override
    public String getColumnName(Field field) {
        TableField mapping = field.getAnnotation(TableField.class);
        return mapping == null ? null : mapping.value();
    }

    /**
     * 判断当前字段是否启用了 MyBatis-Plus 的数据库自增主键。
     *
     * @param field 当前实体字段，不能为空
     * @return 主键类型为 AUTO 时返回真
     */
    @Override
    public boolean isAutoIncrement(Field field) {
        TableId mapping = field.getAnnotation(TableId.class);
        return mapping != null && mapping.type() == IdType.AUTO;
    }

    /**
     * 读取实体的 MyBatis-Plus 模式名，表名为空时仍保留该值。
     *
     * @param clazz 实体类，不能为空
     * @return 注解中的模式名，未声明注解时为空字符串
     */
    @Override
    public String getSchema(Class<?> clazz) {
        return TABLE_MAPPINGS.get(clazz).schema();
    }

    /**
     * 读取实体的 MyBatis-Plus 表名，不执行类名回退。
     *
     * @param clazz 实体类，不能为空
     * @return 注解中的表名，未声明注解时为空字符串
     */
    @Override
    public String getTableName(Class<?> clazz) {
        return TABLE_MAPPINGS.get(clazz).name();
    }

    /**
     * 判断当前字段是否明确声明为非表字段。
     *
     * @param field 当前实体字段，不能为空
     * @return 字段注解标记为不存在于表中时返回真
     */
    @Override
    public boolean skipColumn(Field field) {
        TableField mapping = field.getAnnotation(TableField.class);
        return mapping != null && !mapping.exist();
    }
}
