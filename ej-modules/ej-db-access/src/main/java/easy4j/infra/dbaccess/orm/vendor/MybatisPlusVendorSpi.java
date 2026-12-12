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
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.github.lbkones.pure.text.SP;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.Objects;

/**
 * 读取 MyBatis-Plus 映射注解。每个字段的注解从其声明读取，由 ORM 统一缓存实体字段定义。
 */
public class MybatisPlusVendorSpi extends AbsVendorSpi {
    private static final String NA = "mp-";

    private static final Map<String, Object> CACHE = MapUtil.weakKeyMap();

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

    @Override
    public String getSchema(Class<?> clazz) {
        String s = NA + clazz.getName() + SP.HASH + "getSchema";
        return (String) CACHE.computeIfAbsent(s, s1 -> {
            TableName annotation1 = clazz.getAnnotation(TableName.class);
            if (Objects.nonNull(annotation1)) {
                return annotation1.schema();
            }
            return "";
        });

    }

    @Override
    public String getTableName(Class<?> clazz) {
        String s = NA + clazz.getName() + SP.HASH + "getTableName";
        return (String) CACHE.computeIfAbsent(s, s1 -> {
            String tableName = "";
            TableName annotation1 = clazz.getAnnotation(TableName.class);
            if (Objects.nonNull(annotation1)) {
                tableName = annotation1.value();
            }
            return tableName;
        });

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
