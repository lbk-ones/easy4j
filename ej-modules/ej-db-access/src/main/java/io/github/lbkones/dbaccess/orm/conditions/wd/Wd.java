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
package io.github.lbkones.dbaccess.orm.conditions.wd;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.collection.WeakKeyValueConcurrentMap;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import java.sql.JDBCType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.lbkones.pure.concurrent.ObjectHolder;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.dbaccess.orm.AccessField;
import io.github.lbkones.dbaccess.orm.AccessUtils;
import io.github.lbkones.dbaccess.orm.handler.DefaultTypeHandler;
import io.github.lbkones.dbaccess.orm.handler.TypeHandler;
import io.github.lbkones.dbaccess.orm.handler.TypeReference;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.io.Serializable;
import java.lang.reflect.Field;
import java.util.Map;

/**
 * 这个类的目的是对条件构造器传进来的值的包装
 * <br/>
 * 可以通过这个类实现对占位符的改写
 * <br/>
 * 比如pg pg是没有隐式转换 那么可以使用  Wd.of("?::INTEGER","1") 这样来包裹 会自动解析成 name = ?::INTEGER
 * <br/>
 * mysql 字符串转时间 Wd.of("CAST(? AS DATETIME)","2024-01-15 10:30:00")
 * <br/>
 *
 * @author bokun.li
 * @since 2.1.4
 */
@EqualsAndHashCode(callSuper = true)
@Slf4j
public abstract class Wd<T> extends TypeReference<T> implements Serializable {
    @JsonIgnore
    private final Wd<T> instance = this;

    public static final String DEFAULT_PLACE = SP.QUESTION_MARK;

    @JsonIgnore
    public static Map<Class<?>,Class<?>> CLASS_CACHE = new WeakKeyValueConcurrentMap<>();

    // 字段名称
    @Getter
    private String name;

    // 整个替换
    private String placeHolder = DEFAULT_PLACE;

    // 值
    private T value;

    @JsonIgnore
    // 类型转换器
    private TypeHandler typeHandler = DefaultTypeHandler.INSTANCE;


    // 类型转换器
    private JDBCType jdbcType;

    // 别称
    private String alias;

    public Wd() {
        register();
    }

    public String getPlaceHolder() {
        return placeHolder;
    }

    public T getValue() {
        return value;
    }

    public TypeHandler getTypeHandler() {
        return typeHandler;
    }

    public JDBCType getJdbcType() {
        return jdbcType;
    }

    public Wd<T> setPlaceHolder(String placeHolder) {
        this.placeHolder = placeHolder;
        return instance;
    }

    public Wd<T> setValue(T value) {
        this.value = value;
        return instance;
    }

    public Wd<T> setName(String name) {
        this.name = name;
        return instance;
    }

    public abstract Wd<T> cloneNew();

    public String getAlias() {
        return alias;
    }

    public Wd<T> setAlias(String alias) {
        this.alias = alias;
        return instance;
    }

    public Wd<T> setTypeHandler(TypeHandler typeHandler) {
        this.typeHandler = typeHandler;
        return instance;
    }

    public Wd<T> setJdbcType(JDBCType jdbcType) {
        this.jdbcType = jdbcType;
        return instance;
    }

    public Wd<T> setValueObject(Object valueObj) {
        this.value = (T) valueObj;
        return instance;
    }

    public Wd(String placeHolder, T value) {
        this.placeHolder = placeHolder;
        this.value = value;
        register();
    }

    public Wd(String placeHolder, T value,String name) {
        this.name = name;
        this.placeHolder = placeHolder;
        this.value = value;
        register();
    }

    public void register() {
        WdRegister.register(getRawType(), getClass());
    }

    public Wd(T value) {
        this.value = value;
        register();
    }

    /**
     * 静态构造方法
     *
     * @param placeHolder 要替换的占位符
     * @param value       包装的值
     */
    public abstract Wd<T> of(String placeHolder, T value);

    /**
     * 静态构造方法
     *
     * @param value 包装的值
     */
    public abstract Wd<T> of(T value);


    /**
     * 向上一直找,找不到就返回WdObject为止
     * @param aClass
     * @return
     */
    private static Class<?> getWdClassBySuper(Class<?> aClass) {
        if (aClass == null) return WdObject.class;
        Class<?> aClass2 = CLASS_CACHE.get(aClass);
        if(aClass2!=null) return aClass2;
        Class<?> aClass1 = WdRegister.getByClass(aClass);
        if (aClass1 != null) {
            CLASS_CACHE.put(aClass,aClass1);
            return aClass1;
        } else {
            Class<?> superclass = aClass.getSuperclass();
            if (superclass != null) {
                return getWdClassBySuper(superclass);
            }
        }
        return null;
    }

    /**
     * 如果没有被Wd包装 则包装一遍 null不包装
     * 有注解则注解优先
     *
     * @param value 值
     */
    public static Object wrapIf(Object value, WdFieldInfo wdFieldInfo) {
        if (value instanceof Wd<?> wd) {
            setFieldInfo(wdFieldInfo, wd);
            return wd;
        } else {
            if (value != null) {
                Class<?> aClass = value.getClass();
                Class<?> wdClassBySuper = getWdClassBySuper(aClass);
                if (wdClassBySuper != null) {
                    Object o = WdRegister.instanceCache(wdClassBySuper);
                    if (o instanceof Wd<?> wd) {
                        wd.setValueObject(value);
                        setFieldInfo(wdFieldInfo, wd);
                    }
                    return o;
                } else {
                    if (log.isWarnEnabled()) {
                        log.warn("not found the class {} WdType", aClass.getName());
                    }
                }
            }
        }
        return value;
    }

    public static void setFieldInfo(WdFieldInfo wdFieldInfo, Wd<?> wd) {
        if (wdFieldInfo == null) return;
        if (wd == null) return;
        String placeHolder1 = wdFieldInfo.getPlaceHolder();
        if (placeHolder1 != null) {
            wd.setPlaceHolder(placeHolder1);
        }
        Class<? extends TypeHandler<?>> typeHandler1 = wdFieldInfo.getTypeHandler();
        if (typeHandler1 != null) {
            String name = typeHandler1.getName();
            TypeHandler<?> object = (TypeHandler<?>)ObjectHolder.INSTANCE.getObject(name);
            if (object == null) {
                synchronized (ObjectHolder.INSTANCE) {
                    if (ObjectHolder.INSTANCE.getObject(name) == null) {
                        TypeHandler<?> typeHandler2 = ReflectUtil.newInstance(typeHandler1);
                        ObjectHolder.INSTANCE.setObject(name, typeHandler2);
                        object = typeHandler2;
                    }
                }
            }
            wd.setTypeHandler(object);
        }
        JDBCType jdbcType1 = wdFieldInfo.getJdbcType();
        if (jdbcType1 != null) {
            wd.setJdbcType(jdbcType1);
        }

        String alias = wdFieldInfo.getAlias();
        if (StrUtil.isNotBlank(alias)) {
            wd.setAlias(alias);
        }
    }

    /**
     * 获取真正的值
     *
     * @param object wd包装类实例
     */
    public static Object value(Object object) {
        if (object == null) return null;
        if (object instanceof Wd<?> wd) {
            return wd.getValue();
        } else {
            return object;
        }
    }

    /**
     * 给AccessField设置一个新的值
     *
     * @param value wd包装类实例
     */
    public static void setNewValue(AccessField value, Object newValue) {
        if (value == null) return;
        if (newValue == null) return;
        Field field = value.getField();
        if (field == null) return;
        WdFieldInfo wdFieldInfo = AccessUtils.resolveWdField(field);
        Object convert = Convert.convert(field.getType(), newValue);
        Object o = wrapIf(convert, wdFieldInfo);
        value.setColumnValue(o);
    }

    /**
     * 获取占位符
     *
     * @param object wd包装类实例
     */
    public static String place(Object object) {
        if (object == null) return DEFAULT_PLACE;
        if (object instanceof Wd<?> wd) {
            return wd.getPlaceHolder();
        } else {
            return DEFAULT_PLACE;
        }
    }
  /**
     * 获取字段名称
     *
     * @param object wd包装类实例
     */
    public static String name(Object object) {
        if (object == null) return null;
        if (object instanceof Wd<?> wd) {
            return wd.getName();
        } else {
            return null;
        }
    }

    /**
     * 获取占位符
     *
     * @param object wd包装类实例
     */
    public static String alias(Object object) {
        if (object == null) return "";
        if (object instanceof Wd<?> wd) {
            return wd.getAlias();
        } else {
            return "";
        }
    }

    /**
     * 获取真正的参数类型
     *
     * @param value wd子类字节码对象
     */
    public static Class<?> type(Class<?> value) {
        if (value == null) return null;
        if (Wd.class.isAssignableFrom(value)) {
            Wd o = (Wd) ReflectUtil.newInstance(value);
            return (Class<?>) o.getRawType();
        } else {
            return value;
        }
    }

    /**
     * 获取类型转换器
     *
     * @param object
     * @return
     */
    public static TypeHandler getTypeHandler(Object object) {
        if (object instanceof Wd<?> wd) {
            return wd.getTypeHandler();
        }
        return DefaultTypeHandler.INSTANCE;
    }

    public static JDBCType getJdbcType(Object object) {
        if (object instanceof Wd<?> wd) {
            return wd.getJdbcType();
        }
        return null;
    }


    @Override
    public String toString() {
        return String.valueOf(value);
    }
}
