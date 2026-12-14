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
package easy4j.infra.dbaccess;

import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.concurrent.ObjectHolder;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.common.utils.json.JacksonUtil;
import easy4j.infra.dbaccess.helper.JdbcHelper;
import easy4j.infra.dbaccess.orm.AccessUtils;
import easy4j.infra.dbaccess.orm.conditions.wd.Wd;
import easy4j.infra.dbaccess.orm.conditions.wd.WdFieldInfo;
import easy4j.infra.dbaccess.orm.conditions.wd.WdRegister;
import easy4j.infra.dbaccess.orm.handler.TypeHandler;
import easy4j.infra.dbaccess.orm.vendor.Vendor;
import io.github.lbkones.pure.jdbc.JdbcResultUtil;
import java.beans.BeanInfo;
import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 将结果集各行映射为 Bean，支持数据库列名和 Java 属性之间的命名转换。
 * 调用方使用 JdbcHelper 处理需要单条记录的查询。
 *
 * @param <T>
 */
public class BeanPropertyHandler<T> {
    /**
     * 需要映射的bean对象的class类型
     */
    private Class<T> mappedClass;
    /**
     * 映射的字段
     */
    private Map<String, PropertyDescriptor> mappedFields;

    /**
     * 构造函数，根据bean对象的class类型初始化mappedFields
     *
     * @param mappedClass
     */
    public BeanPropertyHandler(Class<T> mappedClass) {
        initialize(mappedClass);
    }

    /**
     * 映射结果集全部行，结果集由调用方关闭。
     *
     * @param result 非空结果集
     * @return 映射后的 Bean 列表
     * @throws SQLException 读取行失败时抛出
     */
    public List<T> handle(ResultSet result) throws SQLException {
        return JdbcResultUtil.readRows(result, this::handleRow);
    }

    /**
     * 将当前行按列标签和字段类型写入新实体，读取过程中不移动游标。
     *
     * @param rs 已定位到当前行的结果集，由调用方关闭
     * @return 本行对应的实体
     * @throws SQLException 获取结果集元数据或列标签失败
     */
    protected T handleRow(ResultSet rs) throws SQLException {
        /*
         * 逐列填充可写属性，因此目标类型必须可以无参实例化。
         */
        T mappedObject = ReflectUtil.newInstance(mappedClass);
        ResultSetMetaData rsmd = rs.getMetaData();
        int columnCount = rsmd.getColumnCount();
        for (int index = 1; index <= columnCount; index++) {
            String column = JdbcHelper.lookupColumnName(rsmd, index);
            /*
             * 驱动返回的列标签可能大小写不同，按与初始化阶段相同的规则匹配属性。
             */
            PropertyDescriptor pd = this.mappedFields.get(column.replace(" ", "").toLowerCase(Locale.ROOT));
            boolean fieldIsPrefix = false;
            if (pd == null && StrUtil.startWithIgnoreCase(column, "is_")) {
                String newName = StrUtil.removePrefix(column.replace(" ", "").toLowerCase(Locale.ROOT), "is_");
                pd = this.mappedFields.get(newName);
                if (pd != null) {
                    /*
                     * 布尔属性的描述符可能省略 is 前缀，写回前需要还原实体字段名。
                     */
                    fieldIsPrefix = true;
                }
            }
            if (pd != null) {
                try {
                    /**
                     * 根据字段index、属性类型返回字段值
                     */
                    Class<?> propertyType = pd.getPropertyType();
                    Wd o = null;
                    Object value = null;
                    Field field = ReflectUtil.getField(mappedClass, pd.getName());
                    WdFieldInfo wdFieldInfo = AccessUtils.resolveWdField(field);
                    // 拿取包装类真正的字段类型
                    if (Wd.class.isAssignableFrom(propertyType)) {
                        o = (Wd) WdRegister.instanceCache(propertyType);
                        Wd.setFieldInfo(wdFieldInfo, o);
                        propertyType = (Class<?>) o.getRawType();
                        TypeHandler<?> typeHandler = o.getTypeHandler();
                        value = typeHandler.getResult(rs, index);
                    } else {
                        // 如果这个参数有注解并且有类型转换器
                        if (wdFieldInfo != null && wdFieldInfo.getTypeHandler() != null) {
                            Class<? extends TypeHandler<?>> typeHandler = wdFieldInfo.getTypeHandler();
                            String name = typeHandler.getName();
                            Object object = ObjectHolder.INSTANCE.getObject(name);
                            if (object == null) {
                                synchronized (ObjectHolder.INSTANCE) {
                                    if (ObjectHolder.INSTANCE.getObject(name) == null) {
                                        TypeHandler<?> typeHandler1 = ReflectUtil.newInstance(typeHandler);
                                        ObjectHolder.INSTANCE.setObject(name, typeHandler1);
                                        object = typeHandler1;
                                    }
                                }
                            }
                            if (object != null) {
                                TypeHandler<?> object1 = (TypeHandler<?>) object;
                                value = object1.getResult(rs, index);
                            }
                        } else {
                            value = JdbcHelper.getResultSetValue(rs, index, propertyType);
                        }
                    }
                    if (o != null) {
                        o.setValue(value);
                        value = o;
                    }
                    try {
                        /**
                         * 使用apache-beanutils设置对象的属性
                         */
                        String name = pd.getName();
                        if (fieldIsPrefix) {
                            name = "is" + StrUtil.upperFirst(name);
                        }
                        BeanUtil.setProperty(mappedObject, name, value);
                    } catch (Exception e) {
                        try {
                            // fix json type
                            if (isByteArray(value) && !propertyType.isAssignableFrom(byte[].class)) {
                                byte[] value1 = (byte[]) value;
                                String string = new String(value1, StandardCharsets.UTF_8);
                                String unescapedJson = string
                                        .replaceFirst("^\"", "")  // 移除开头的引号
                                        .replaceFirst("\"$", "")  // 移除结尾的引号
                                        .replace("\\\"", "\"");   // 替换 \" 为 "
                                if (!SP.NULL.equalsIgnoreCase(unescapedJson) & !SP.NULL_QUOTE.equalsIgnoreCase(unescapedJson)) {
                                    Object object = JacksonUtil.toObject(unescapedJson, propertyType);
                                    ReflectUtil.setFieldValue(mappedObject, pd.getName(), object);
                                }
                            } else {
                                e.printStackTrace();
                            }
                        } catch (Exception e2) {
                            e2.printStackTrace();
                        }
                    }
                } catch (Exception ex) {
                    ex.printStackTrace();
                }
            }
        }
        return mappedObject;
    }

    public static boolean isByteArray(Object obj) {
        return obj instanceof byte[];
    }

    /**
     * 将可写属性与结果列关联，保留直接列名和下划线别名的匹配优先级。
     * 显式映射的数据库列也必须能写回实体，避免按主键查询后丢失主键值。
     *
     * @param mappedClass 当前查询的目标类型
     */
    protected void initialize(Class<T> mappedClass) {
        this.mappedClass = mappedClass;
        this.mappedFields = new HashMap<>();
        Map<String, PropertyDescriptor> propertyDescriptorMap = BeanUtil.getPropertyDescriptorMap(mappedClass, true);
        for (PropertyDescriptor pd : propertyDescriptorMap.values()) {
            if (pd.getWriteMethod() != null) {
                String property = pd.getName();
                this.mappedFields.put(property.toLowerCase(Locale.ROOT), pd);
                this.mappedFields.put(StrUtil.toUnderlineCase(property).toLowerCase(Locale.ROOT), pd);
                Field field = ReflectUtil.getField(mappedClass, property);
                if (field != null && !Vendor.skipColumn(field)) {
                    String column = Vendor.getColumnName(field);
                    this.mappedFields.putIfAbsent(column.toLowerCase(Locale.ROOT), pd);
                    this.mappedFields.putIfAbsent(StrUtil.toUnderlineCase(column).toLowerCase(Locale.ROOT), pd);
                }
            }
        }
    }

    /**
     * 属性名称转换为下划线，如taskId->task_id
     *
     * @param name
     * @return
     */
    private static String underscoreName(String name) {
        StringBuilder result = new StringBuilder();
        if (name != null && name.length() > 0) {
            result.append(name.substring(0, 1).toLowerCase());
            for (int i = 1; i < name.length(); i++) {
                String s = name.substring(i, i + 1);
                if (s.equals(s.toUpperCase())) {
                    result.append("_");
                    result.append(s.toLowerCase());
                } else {
                    result.append(s);
                }
            }
        }
        return result.toString();
    }

    /**
     * 由Introspector返回指定类型的BeanInfo对象，再返回需要的属性描述对象数组PropertyDescriptor[]
     *
     * @param c
     * @return PropertyDescriptor[]
     * @throws SQLException
     */
    private PropertyDescriptor[] propertyDescriptors(Class<?> c)
            throws SQLException {
        BeanInfo beanInfo = null;
        try {
            beanInfo = Introspector.getBeanInfo(c);
        } catch (IntrospectionException e) {
            throw new SQLException("Bean introspection failed: "
                    + e.getMessage());
        }

        return beanInfo.getPropertyDescriptors();
    }
}
