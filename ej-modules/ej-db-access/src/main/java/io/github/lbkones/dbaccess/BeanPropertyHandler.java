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
package io.github.lbkones.dbaccess;

import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import io.github.lbkones.dbaccess.orm.AccessUtils;
import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import io.github.lbkones.dbaccess.orm.conditions.wd.WdFieldInfo;
import io.github.lbkones.dbaccess.orm.conditions.wd.WdRegister;
import io.github.lbkones.dbaccess.orm.handler.TypeHandler;
import io.github.lbkones.dbaccess.orm.vendor.Vendor;
import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.concurrent.ObjectHolder;
import io.github.lbkones.pure.jdbc.JdbcResultUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 将 JDBC 结果集按列标签映射到可写 Bean 属性。
 * 只按实体类型缓存属性定义，列顺序和别名由每次查询独立解析，行值不会跨查询共享。
 * 调用方负责关闭结果集，子类重新初始化目标类型时应避免与读取并发。
 *
 * @param <T> 可无参构造的结果类型
 */
@Slf4j
public class BeanPropertyHandler<T> {

    /**
     * 描述一个可写属性。字段配置仅供读取，包装对象与具体值按行创建。
     *
     * @param name JavaBean 属性名，兼作 JSON 回退写入的字段名
     * @param writeName 写入名称，布尔字段可能需要恢复 is 前缀
     * @param type 属性声明的类型
     * @param fieldInfo 字段注解配置，只有访问器而没有同名字段时为空
     */
    private record Property(String name, String writeName, Class<?> type, WdFieldInfo fieldInfo) {
    }

    /*
     * 元数据与实体类具有相同的生命周期，避免全局映射强引用应用类加载器。
     * 缓存中不保存可变的 JavaBean 描述器、数据库连接、结果集或查询列标签。
     */
    private static final ClassValue<Map<String, Property>> PROPERTIES = new ClassValue<>() {
        /**
         * 建立不区分大小写的名称索引。直接属性名与下划线名优先于其他字段的注解别名。
         *
         * @param type 目标实体类型
         * @return 所有实例共享的只读名称索引
         */
        @Override
        protected Map<String, Property> computeValue(Class<?> type) {
            var descriptors = BeanUtil.getPropertyDescriptorMap(type, true);
            Map<String, Property> fields = MapUtil.newHashMapWithExpectedSize(descriptors.size());
            for (var descriptor : descriptors.values()) {
                if (descriptor.getWriteMethod() == null) continue;
                String name = descriptor.getName();
                var field = ReflectUtil.getField(type, name);
                var property = new Property(name, name, descriptor.getPropertyType(), AccessUtils.resolveWdField(field));
                fields.put(name.toLowerCase(Locale.ROOT), property);
                fields.put(StrUtil.toUnderlineCase(name).toLowerCase(Locale.ROOT), property);
                if (field != null && !Vendor.skipColumn(field)) {
                    String column = Vendor.getColumnName(field);
                    fields.putIfAbsent(column.toLowerCase(Locale.ROOT), property);
                    fields.putIfAbsent(StrUtil.toUnderlineCase(column).toLowerCase(Locale.ROOT), property);
                }
            }
            return Map.copyOf(fields);
        }
    };

    private Class<T> mappedClass;
    private Map<String, Property> mappedFields;

    /**
     * 绑定结果类型，保留子类通过初始化方法定制映射的入口。
     *
     * @param mappedClass 非空的结果实体类型
     */
    public BeanPropertyHandler(Class<T> mappedClass) {
        initialize(mappedClass);
    }

    /**
     * 切换实体类型并复用该类型的名称索引，不读取结果集。
     *
     * @param mappedClass 本次查询的非空目标类型
     */
    protected void initialize(Class<T> mappedClass) {
        this.mappedClass = mappedClass;
        this.mappedFields = PROPERTIES.get(mappedClass);
    }

    /**
     * 按游标顺序读取全部行。默认映射器只在首行解析一次列标签，空结果集不读取元数据。
     *
     * @param result 尚未移动到首行的结果集，读取后仍由调用方关闭
     * @return 可修改的实体列表，没有记录时返回空列表
     * @throws SQLException 移动游标、读取列元数据或执行自定义行映射失败
     */
    public List<T> handle(ResultSet result) throws SQLException {
        /*
         * 旧子类可以完全接管单行读取，甚至不需要元数据，不能绕过该覆写点。
         * 默认路径把列映射限制在本次读取内，避免多个并发查询的列顺序互相覆盖。
         */
        if (getClass() != BeanPropertyHandler.class) {
            return JdbcResultUtil.readRows(result, this::handleRow);
        }
        return JdbcResultUtil.readRows(result, new JdbcResultUtil.RowReader<T>() {
            private Property[] columns;

            /**
             * 在第一行确定列对应的目标属性，后续行只需读取值。
             *
             * @param row 已定位到当前行的结果集
             * @return 新构建的实体
             * @throws SQLException 读取列元数据失败
             */
            @Override
            public T read(ResultSet row) throws SQLException {
                if (columns == null) columns = resolveColumns(row.getMetaData());
                return mapRow(row, columns);
            }
        });
    }

    /**
     * 独立映射游标所在行。子类可以直接处理当前行或在委托本方法后补充结果。
     *
     * @param rs 已定位到当前行的结果集，本方法不移动游标或关闭结果集
     * @return 当前行对应的实体
     * @throws SQLException 获取列元数据或标签失败
     */
    protected T handleRow(ResultSet rs) throws SQLException {
        return mapRow(rs, resolveColumns(rs.getMetaData()));
    }

    /**
     * 按 JDBC 位置保留列顺序，重复标签按实际出现顺序写入，未匹配列不取值。
     *
     * @param metadata 当前结果集的元数据
     * @return 从零开始的属性数组，未匹配位置为空
     * @throws SQLException 无法读取列数、标签或列名
     */
    private Property[] resolveColumns(ResultSetMetaData metadata) throws SQLException {
        var columns = new Property[metadata.getColumnCount()];
        for (int i = 0; i < columns.length; i++) {
            String label = JdbcHelper.lookupColumnName(metadata, i + 1);
            String key = label.replace(SP.SPACE, SP.EMPTY).toLowerCase(Locale.ROOT);
            var property = mappedFields.get(key);
            if (property == null && StrUtil.startWithIgnoreCase(label, "is_")) {
                /*
                 * JavaBean 可能将 isEnabled 识别为 enabled，优先匹配完整列名再尝试别名。
                 */
                var candidate = mappedFields.get(StrUtil.removePrefix(key, "is_"));
                if (candidate != null) {
                    property = new Property(candidate.name(), "is" + StrUtil.upperFirst(candidate.name()),
                            candidate.type(), candidate.fieldInfo());
                }
            }
            columns[i] = property;
        }
        return columns;
    }

    /**
     * 创建单行实体，先执行字段或包装类型指定的转换，再交由 Bean 工具写入。
     *
     * @param row 已定位到当前行的结果集
     * @param columns 与当前结果集顺序一致的属性数组
     * @return 完成赋值的实体，单列转换失败时保留该属性原值并继续其他列
     * @throws IllegalArgumentException 目标实体无法无参构造
     */
    private T mapRow(ResultSet row, Property[] columns) {
        T bean = ReflectUtil.newInstance(mappedClass);
        for (int i = 0; i < columns.length; i++) {
            var property = columns[i];
            if (property == null) continue;
            try {
                Object value;
                var info = property.fieldInfo();
                if (Wd.class.isAssignableFrom(property.type())) {
                    var wrapper = (Wd<?>) WdRegister.instanceCache(property.type());
                    Wd.setFieldInfo(info, wrapper);
                    wrapper.setValueObject(wrapper.getTypeHandler().getResult(row, i + 1));
                    value = wrapper;
                } else if (info != null && info.getTypeHandler() != null) {
                    value = typeHandler(info.getTypeHandler()).getResult(row, i + 1);
                } else {
                    value = JdbcHelper.getResultSetValue(row, i + 1, property.type());
                }
                writeProperty(bean, property, value);
            } catch (Exception failure) {
                /*
                 * 沿用单列失败不打断整行的行为，记录实体、属性和列位置以便定位问题。
                 */
                log.warn("结果集第 {} 列映射到 {}.{} 失败", i + 1, mappedClass.getName(), property.name(), failure);
            }
        }
        return bean;
    }

    /**
     * 按原注册键复用应用提供的类型转换器，仅在尚未注册时创建默认实例。
     *
     * @param type 字段注解指定的转换器类型
     * @return 由对象注册表持有的共享转换器
     * @throws IllegalArgumentException 转换器无法实例化
     */
    private static TypeHandler<?> typeHandler(Class<? extends TypeHandler<?>> type) {
        String key = type.getName();
        var holder = ObjectHolder.INSTANCE;
        var existing = holder.getObject(key);
        if (existing != null) return (TypeHandler<?>) existing;
        synchronized (holder) {
            /*
             * 其他线程可能在等待锁时已经注册，必须使用锁内重新读取的实例。
             */
            existing = holder.getObject(key);
            if (existing == null) {
                existing = ReflectUtil.newInstance(type);
                holder.setObject(key, existing);
            }
            return (TypeHandler<?>) existing;
        }
    }

    /**
     * 优先使用 Bean 写入规则。部分驱动以 UTF-8 字节返回 JSON，普通赋值失败时再尝试反序列化。
     *
     * @param bean 当前实体
     * @param property 待写属性
     * @param value JDBC 或转换器返回的值，允许为空
     * @throws IllegalArgumentException 属性赋值或字段类型转换失败
     */
    private static void writeProperty(Object bean, Property property, Object value) {
        try {
            BeanUtil.setProperty(bean, property.writeName(), value);
        } catch (RuntimeException failure) {
            if (!(value instanceof byte[] bytes) || property.type().isAssignableFrom(byte[].class)) {
                throw failure;
            }
            String text = new String(bytes, StandardCharsets.UTF_8);
            String json = StrUtil.removeSuffix(StrUtil.removePrefix(text, SP.QUOTE), SP.QUOTE)
                    .replace(SP.BACK_SLASH + SP.QUOTE, SP.QUOTE);
            if (!SP.NULL.equalsIgnoreCase(json) && !SP.NULL_QUOTE.equalsIgnoreCase(json)) {
                ReflectUtil.setFieldValue(bean, property.name(), JacksonUtil.toObject(json, property.type()));
            }
        }
    }

    /**
     * 保留原有的字节数组识别入口。
     *
     * @param obj 待检查的 JDBC 值，允许为空
     * @return 仅基本类型 byte 数组返回真
     */
    public static boolean isByteArray(Object obj) {
        return obj instanceof byte[];
    }
}
