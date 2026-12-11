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
package io.github.lbkones.pure.bean;

import java.util.LinkedHashSet;
import java.util.Set;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * 提供字段与方法查找、属性读写、方法调用及实例构造。
 * 字段、方法及构造器分别按声明类缓存，避免反复遍历类型层级，缓存随类卸载回收。
 * 查找结果可跨线程复用，调用方负责同步对目标实例的修改。成员访问遵循 JDK 模块访问规则。
 */
public final class ReflectUtil {

    private static final ClassValue<Map<String, Field>> FIELDS = new ClassValue<>() {
        /**
         * 建立字段名索引，同名时优先记录最接近目标类的声明。
         *
         * @param type 待索引的类型
         * @return 只读字段索引
         */
        @Override
        protected Map<String, Field> computeValue(Class<?> type) {
            Map<String, Field> fields = new LinkedHashMap<>();
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                for (Field field : current.getDeclaredFields()) {
                    if (!fields.containsKey(field.getName())) {
                        fields.put(field.getName(), prepareAccess(field));
                    }
                }
            }
            return Collections.unmodifiableMap(fields);
        }
    };

    private static final ClassValue<MethodIndex> METHODS = new ClassValue<>() {
        /**
         * 合并类层级和继承的公开方法，建立区分与忽略大小写的名称索引。
         *
         * @param type 待索引的类型
         * @return 方法名称索引
         */
        @Override
        protected MethodIndex computeValue(Class<?> type) {
            return indexMethods(type);
        }
    };

    private static final ClassValue<List<Member<Constructor<?>>>> CONSTRUCTORS = new ClassValue<>() {
        /**
         * 保存给定类的构造器及其参数类型。
         *
         * @param type 待索引的类型
         * @return 可复用的构造器列表
         */
        @Override
        protected List<Member<Constructor<?>>> computeValue(Class<?> type) {
            List<Member<Constructor<?>>> constructors = new ArrayList<>();
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                constructors.add(new Member<>(prepareAccess(constructor), constructor.getParameterTypes()));
            }
            return List.copyOf(constructors);
        }
    };

    /**
     * 静态工具类，调用方通过公开方法使用。
     */
    private ReflectUtil() {
    }


    /**
     * 返回缓存中声明的构造器，数组由调用方独占。
     *
     * @param type 非空目标类
     * @param <T> 目标类型
     * @return 构造器数组
     */
    @SuppressWarnings("unchecked")
    public static <T> Constructor<T>[] getConstructors(Class<T> type) {
        List<Member<Constructor<?>>> constructors = CONSTRUCTORS.get(type);
        return (Constructor<T>[]) constructors.stream().map(Member::value).toArray(Constructor<?>[]::new);
    }

    /**
     * 直接读取类声明的构造器。
     *
     * @param type 非空目标类
     * @return 原始声明构造器数组
     */
    public static Constructor<?>[] getConstructorsDirectly(Class<?> type) {
        return type.getDeclaredConstructors();
    }

    /**
     * 直接读取指定类层级上的声明字段，保留各层同名字段。
     *
     * @param type 目标类，可为空
     * @param includeSuperclasses 是否遍历父类
     * @return 各层字段组成的数组
     */
    public static Field[] getFieldsDirectly(Class<?> type, boolean includeSuperclasses) {
        List<Field> result = new ArrayList<>();
        for (Class<?> current = type; current != null; current = includeSuperclasses ? current.getSuperclass() : null) {
            Collections.addAll(result, current.getDeclaredFields());
        }
        return result.toArray(Field[]::new);
    }

    /**
     * 读取目标类型的字段值，顺序与 getFields 一致。
     *
     * @param target 非空实例，也可为只读静态字段的类对象
     * @return 字段值数组
     */
    public static Object[] getFieldsValue(Object target) {
        return getFieldsValue(target, null);
    }

    /**
     * 筛选后读取字段的值。
     *
     * @param target 非空实例或类对象
     * @param filter 筛选条件，可为空
     * @return 保留字段遍历顺序的值数组
     */
    public static Object[] getFieldsValue(Object target, Predicate<? super Field> filter) {
        Class<?> type = target instanceof Class<?> targetType ? targetType : target.getClass();
        Field[] fields = getFields(type, field -> (!(target instanceof Class<?>) || Modifier.isStatic(field.getModifiers()))
                && (filter == null || filter.test(field)));
        Object[] values = new Object[fields.length];
        for (int index = 0; index < fields.length; index++) {
            values[index] = getFieldValue(target, fields[index]);
        }
        return values;
    }

    /**
     * 收集缓存中已索引的方法名称。
     *
     * @param type 目标类，可为空
     * @return 独立的去重名称集合
     */
    public static Set<String> getMethodNames(Class<?> type) {
        return type == null ? new LinkedHashSet<>() : new LinkedHashSet<>(METHODS.get(type).byName().keySet());
    }

    /**
     * 收集公开方法的名称，包含继承的方法。
     *
     * @param type 目标类，可为空
     * @return 独立的去重名称集合
     */
    public static Set<String> getPublicMethodNames(Class<?> type) {
        Set<String> names = new LinkedHashSet<>();
        for (Method method : getPublicMethods(type)) {
            names.add(method.getName());
        }
        return names;
    }

    /**
     * 筛选公开方法。
     *
     * @param type 目标类，可为空
     * @param filter 筛选条件，为空时保留全部
     * @return 匹配的独立列表
     */
    public static List<Method> getPublicMethods(Class<?> type, Predicate<? super Method> filter) {
        List<Method> result = new ArrayList<>();
        for (Method method : getPublicMethods(type)) {
            if (filter == null || filter.test(method)) {
                result.add(method);
            }
        }
        return result;
    }

    /**
     * 按精确签名查找公开方法。
     *
     * @param type 目标类，可为空
     * @param name 方法名，可为空
     * @param parameterTypes 形参类型数组，可为空以表示无参
     * @return 匹配项，找不到时返回 null
     */
    public static Method getPublicMethod(Class<?> type, String name, Class<?>... parameterTypes) {
        if (type == null || name == null) {
            return null;
        }
        try {
            return type.getMethod(name, parameterTypes);
        } catch (NoSuchMethodException missing) {
            return null;
        }
    }

    /**
     * 按名称和参数查找可匹配的最具体方法。
     *
     * @param type 目标类，可为空
     * @param ignoreCase 是否忽略方法名大小写
     * @param name 方法名，可为空
     * @param parameterTypes 形参类型，单项可为空
     * @return 匹配项，找不到时返回 null
     */
    public static Method getMethod(Class<?> type, boolean ignoreCase, String name, Class<?>... parameterTypes) {
        return ignoreCase ? getMethodIgnoreCase(type, name, parameterTypes) : getMethod(type, name, parameterTypes);
    }

    /**
     * 忽略大小写查找首个同名方法。
     *
     * @param type 目标类，可为空
     * @param name 方法名，可为空
     * @return 首个匹配，找不到时返回 null
     */
    public static Method getMethodByNameIgnoreCase(Class<?> type, String name) {
        if (type == null || name == null) {
            return null;
        }
        var names = METHODS.get(type).byLowerCase().get(name.toLowerCase(Locale.ROOT));
        return names == null ? null : names.get(0).value();
    }

    /**
     * 判断方法是否无参。
     *
     * @param method 待检查方法，可为空
     * @return 无参时返回 true
     */
    public static boolean isEmptyParam(Method method) {
        return method != null && method.getParameterCount() == 0;
    }

    /**
     * 检查方法是否具有 Object.equals 的签名。
     *
     * @param method 待检查方法，可为空
     * @return 签名匹配时返回 true
     */
    public static boolean isEqualsMethod(Method method) {
        return method != null && method.getName().equals("equals") && method.getReturnType() == boolean.class
                && method.getParameterCount() == 1 && method.getParameterTypes()[0] == Object.class;
    }

    /**
     * 检查方法是否具有 Object.hashCode 的签名。
     *
     * @param method 待检查方法，可为空
     * @return 签名匹配时返回 true
     */
    public static boolean isHashCodeMethod(Method method) {
        return isEmptyParam(method) && method.getName().equals("hashCode") && method.getReturnType() == int.class;
    }

    /**
     * 检查方法是否具有 Object.toString 的签名。
     *
     * @param method 待检查方法，可为空
     * @return 签名匹配时返回 true
     */
    public static boolean isToStringMethod(Method method) {
        return isEmptyParam(method) && method.getName().equals("toString") && method.getReturnType() == String.class;
    }

    /**
     * 用线程上下文加载器查找类并调用无参构造器。
     *
     * @param className 非空全限定类名
     * @param <T> 期望的实例类型
     * @return 新实例
     * @throws IllegalArgumentException 类或可用构造器不存在时抛出
     */
    @SuppressWarnings("unchecked")
    public static <T> T newInstance(String className) {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        try {
            return (T) newInstance(Class.forName(className, false, loader == null ? ReflectUtil.class.getClassLoader() : loader));
        } catch (ClassNotFoundException missing) {
            throw new IllegalArgumentException("找不到类 " + className, missing);
        }
    }

    /**
     * 判断类或其父类中是否存在指定名称的字段。
     *
     * @param type 目标类，可为空
     * @param name 字段名，可为空
     * @return 存在匹配字段时返回 true
     */
    public static boolean hasField(Class<?> type, String name) {
        return getField(type, name) != null;
    }

    /**
     * 按名称查找字段，子类声明优先。
     *
     * @param type 目标类，可为空
     * @param name 字段名，可为空
     * @return 查找到的字段，找不到时返回 null
     */
    public static Field getField(Class<?> type, String name) {
        return type == null || name == null ? null : FIELDS.get(type).get(name);
    }

    /**
     * 返回类及其父类中可按字段名查找的字段，每个名称只出现一次。
     *
     * @param type 目标类，可为空
     * @return 独立的数组，输入为空时返回空数组
     */
    public static Field[] getFields(Class<?> type) {
        return getFieldMap(type).values().toArray(Field[]::new);
    }

    /**
     * 筛选类及其父类中的字段。
     *
     * @param type   目标类，可为空
     * @param filter 筛选条件，为空时返回全部字段
     * @return 匹配的字段数组
     */
    public static Field[] getFields(Class<?> type, Predicate<? super Field> filter) {
        return filter == null ? getFields(type) : getFieldMap(type).values().stream().filter(filter).toArray(Field[]::new);
    }

    /**
     * 获取类及其父类的字段索引，同名字段以子类声明为准。
     *
     * @param type 目标类，可为空
     * @return 只读字段映射，输入为空时返回空映射
     */
    public static Map<String, Field> getFieldMap(Class<?> type) {
        return type == null ? Map.of() : FIELDS.get(type);
    }

    /**
     * 获取字段在 Java 中声明的名称。
     *
     * @param field 字段，可为空
     * @return 字段名，输入为空时返回 null
     */
    public static String getFieldName(Field field) {
        return field == null ? null : field.getName();
    }

    /**
     * 按字段名读取实例或静态字段。
     *
     * @param target 实例或静态字段所属的 Class，可为空
     * @param name   字段名，可为空
     * @return 字段值，目标为空或字段缺失时返回 null
     * @throws IllegalArgumentException 字段要求实例但未提供实例，或成员访问失败时抛出
     */
    public static Object getFieldValue(Object target, String name) {
        return target == null ? null : getFieldValue(target, getField(targetClass(target), name));
    }

    /**
     * 从指定字段直接读取值，允许复用调用方已经查找到的字段。
     *
     * @param target 非静态字段的实例，读取静态字段时可为空
     * @param field  要读取的字段，可为空
     * @return 字段值，字段为空时返回 null
     * @throws IllegalArgumentException 实例与字段不匹配或成员访问失败时抛出
     */
    public static Object getFieldValue(Object target, Field field) {
        if (field == null) {
            return null;
        }
        Object receiver = receiver(target, field.getModifiers());
        try {
            return field.get(receiver);
        } catch (IllegalAccessException inaccessible) {
            setAccessible(field);
            try {
                return field.get(receiver);
            } catch (IllegalAccessException failure) {
                throw new IllegalArgumentException("无法读取字段 " + field, failure);
            }
        }
    }

    /**
     * 读取静态字段。
     *
     * @param field 要读取的静态字段，可为空
     * @return 字段值，字段为空时返回 null
     * @throws IllegalArgumentException 传入了实例字段或成员访问失败时抛出
     */
    public static Object getStaticFieldValue(Field field) {
        return getFieldValue(null, field);
    }

    /**
     * 按字段名设置实例或静态字段，值的类型不匹配时使用 Convert 转换。
     *
     * @param target 非空实例或静态字段所属的 Class
     * @param name   字段名
     * @param value  要写入的值，可为空，基本类型字段使用其默认值
     * @throws IllegalArgumentException 字段不存在、无法转换值或成员访问失败时抛出
     */
    public static void setFieldValue(Object target, String name, Object value) {
        Field field = getField(targetClass(Objects.requireNonNull(target, "字段目标")), name);
        if (field == null) {
            throw new IllegalArgumentException("找不到字段 " + name);
        }
        setFieldValue(target, field, value);
    }

    /**
     * 将值写入指定字段，对类型不匹配的值先执行类型转换。
     *
     * @param target 非静态字段的实例，静态字段可传入 null
     * @param field  非空待写入字段
     * @param value  要写入的值，可为空，基本类型字段使用其默认值
     * @throws IllegalArgumentException 字段访问失败或无法将值赋给字段时抛出
     */
    public static void setFieldValue(Object target, Field field, Object value) {
        Objects.requireNonNull(field, "字段");
        Object receiver = receiver(target, field.getModifiers());
        Class<?> fieldType = field.getType();
        Object converted = value;
        if (value != null && !Convert.wrapPrimitive(fieldType).isInstance(value)) {
            converted = Convert.convert(field.getGenericType(), value);
        }
        if (converted == null && fieldType.isPrimitive()) {
            converted = BeanUtil.primitiveDefault(fieldType);
        }
        try {
            field.set(receiver, converted);
        } catch (IllegalAccessException inaccessible) {
            setAccessible(field);
            try {
                field.set(receiver, converted);
            } catch (IllegalAccessException failure) {
                throw new IllegalArgumentException("无法写入字段 " + field, failure);
            }
        }
    }

    /**
     * 获取类层级和接口中可发现的方法，覆盖的方法以最接近目标类型的声明为准。
     *
     * @param type 目标类，可为空
     * @return 独立的方法数组
     */
    public static Method[] getMethods(Class<?> type) {
        return type == null ? new Method[0] : METHODS.get(type).methods().toArray(Method[]::new);
    }

    /**
     * 按指定条件筛选可发现的方法。
     *
     * @param type   目标类，可为空
     * @param filter 筛选条件，为空时返回全部方法
     * @return 匹配的方法数组
     */
    public static Method[] getMethods(Class<?> type, Predicate<? super Method> filter) {
        if (type == null || filter == null) {
            return getMethods(type);
        }
        return METHODS.get(type).methods().stream().filter(filter).toArray(Method[]::new);
    }

    /**
     * 获取 JDK 公开反射视图中的方法。
     *
     * @param type 目标类，可为空
     * @return 包含公开方法的独立数组
     */
    public static Method[] getPublicMethods(Class<?> type) {
        return type == null ? new Method[0] : type.getMethods();
    }

    /**
     * 根据名称和参数类型查找最合适的方法。
     *
     * @param type           目标类，可为空
     * @param name           方法名，可为空
     * @param parameterTypes 参数类型，单项为 null 表示该参数为 null
     * @return 匹配的方法，没有匹配项时返回 null
     * @throws IllegalArgumentException 多个重载同样适合而无法确定唯一方法时抛出
     */
    public static Method getMethod(Class<?> type, String name, Class<?>... parameterTypes) {
        return findMethod(type, name, parameterTypes == null ? Member.NO_TYPES : parameterTypes, false, false);
    }

    /**
     * 忽略名称大小写，并根据参数类型查找最合适的方法。
     *
     * @param type           目标类，可为空
     * @param name           方法名，可为空
     * @param parameterTypes 参数类型，单项为 null 表示该参数为 null
     * @return 匹配的方法，没有匹配项时返回 null
     * @throws IllegalArgumentException 多个重载同样适合而无法确定唯一方法时抛出
     */
    public static Method getMethodIgnoreCase(Class<?> type, String name, Class<?>... parameterTypes) {
        return findMethod(type, name, parameterTypes == null ? Member.NO_TYPES : parameterTypes, true, false);
    }

    /**
     * 根据名称取得首个可发现的方法，适用于名称能唯一定位成员的场景。
     *
     * @param type 目标类，可为空
     * @param name 方法名，可为空
     * @return 首个匹配的方法，找不到时返回 null
     */
    public static Method getMethodByName(Class<?> type, String name) {
        if (type == null || name == null) {
            return null;
        }
        List<Member<Method>> methods = METHODS.get(type).byName().get(name);
        return methods == null ? null : methods.get(0).value();
    }

    /**
     * 根据调用参数查找实例方法或静态方法。
     *
     * @param target 目标实例或静态方法所属的 Class，可为空
     * @param name   方法名，可为空
     * @param args   实际参数，允许传入空值
     * @return 匹配的方法，无匹配时返回 null
     */
    public static Method getMethodOfObj(Object target, String name, Object... args) {
        if (target == null) {
            return null;
        }
        return findMethod(targetClass(target), name, argumentTypes(args), false, target instanceof Class<?>);
    }

    /**
     * 查找与参数类型匹配的构造器。
     *
     * @param type           目标类，可为空
     * @param parameterTypes 参数类型，单项为 null 表示该参数为 null
     * @param <T>            目标实例类型
     * @return 匹配的构造器，没有匹配项时返回 null
     * @throws IllegalArgumentException 无法确定唯一重载时抛出
     */
    @SuppressWarnings("unchecked")
    public static <T> Constructor<T> getConstructor(Class<T> type, Class<?>... parameterTypes) {
        if (type == null) {
            return null;
        }
        return (Constructor<T>) choose(CONSTRUCTORS.get(type),
                parameterTypes == null ? Member.NO_TYPES : parameterTypes);
    }

    /**
     * 调用可匹配的构造器创建对象。
     *
     * @param type 非空目标类
     * @param args 构造参数，允许传入空值
     * @param <T>  目标实例类型
     * @return 构造出的对象
     * @throws IllegalArgumentException 找不到唯一构造器或无法执行构造器时抛出
     */
    public static <T> T newInstance(Class<T> type, Object... args) {
        Objects.requireNonNull(type, "目标类型");
        Constructor<T> constructor = getConstructor(type, argumentTypes(args));
        if (constructor == null) {
            throw new IllegalArgumentException("找不到 " + type.getName() + " 的匹配构造器");
        }
        try {
            return constructor.newInstance(prepareArguments(constructor, args));
        } catch (InvocationTargetException failure) {
            throw new IllegalArgumentException("构造器执行失败 " + constructor, failure.getCause());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalArgumentException("无法调用构造器 " + constructor, failure);
        }
    }

    /**
     * 通过 BeanUtil 的实例工厂尝试创建默认实例，支持常见容器接口和无参构造器。
     *
     * @param type 非空目标类
     * @param <T>  目标实例类型
     * @return 构造成功的对象，无法构造时返回 null
     */
    public static <T> T newInstanceIfPossible(Class<T> type) {
        Objects.requireNonNull(type, "目标类型");
        try {
            return BeanUtil.instanceFactory(type).get();
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * 根据方法名称和实际参数调用实例方法或静态方法。
     *
     * @param target 非空实例，调用静态方法时也可使用所属类
     * @param name   待调用的方法名称
     * @param args   调用参数，允许传入空值
     * @param <T>    调用方期望的返回类型
     * @return 方法的返回值，无返回值时返回 null
     * @throws IllegalArgumentException 方法找不到、访问失败或目标方法抛出异常时抛出
     */
    public static <T> T invoke(Object target, String name, Object... args) {
        Method method = getMethodOfObj(target, name, args);
        if (method == null) {
            throw new IllegalArgumentException("找不到匹配方法 " + name);
        }
        return invoke(target, method, args);
    }

    /**
     * 调用指定方法，使用已有的 Method 可省去名称和重载解析。
     *
     * @param target 实例方法的非空接收者，静态方法可传入 null
     * @param method 非空目标方法
     * @param args   与方法声明匹配的参数，允许传入空值
     * @param <T>    调用方期望的返回类型
     * @return 方法的返回值，无返回值时返回 null
     * @throws IllegalArgumentException 调用失败时抛出，目标抛出的异常作为原因保留
     */
    public static <T> T invoke(Object target, Method method, Object... args) {
        try {
            return invokeRaw(target, method, args);
        } catch (InvocationTargetException failure) {
            throw new IllegalArgumentException("目标方法执行失败 " + method, failure.getCause());
        } catch (IllegalAccessException failure) {
            throw new IllegalArgumentException("无法调用方法 " + method, failure);
        }
    }

    /**
     * 调用指定方法并保留 JDK 的目标异常包装，便于 RPC 区分目标异常与分发错误。
     *
     * @param target 实例方法的接收者，静态方法可为空
     * @param method 非空目标方法
     * @param args 调用参数
     * @param <T> 目标返回类型
     * @return 方法返回值，无返回值时返回 null
     * @throws InvocationTargetException 目标方法抛出业务异常时抛出
     * @throws IllegalAccessException 无法访问目标方法时抛出
     */
    @SuppressWarnings("unchecked")
    public static <T> T invokeRaw(Object target, Method method, Object... args)
            throws InvocationTargetException, IllegalAccessException {
        Objects.requireNonNull(method, "方法");
        Object receiver = receiver(target, method.getModifiers());
        Object[] arguments = prepareArguments(method, args);
        try {
            return (T) method.invoke(receiver, arguments);
        } catch (IllegalAccessException inaccessible) {
            setAccessible(method);
            return (T) method.invoke(receiver, arguments);
        }
    }

    /**
     * 调用静态方法。
     *
     * @param method 非空静态方法
     * @param args   调用参数，允许传入空值
     * @param <T>    调用方期望的返回类型
     * @return 方法的返回值，无返回值时返回 null
     * @throws IllegalArgumentException 传入了实例方法或调用失败时抛出
     */
    public static <T> T invokeStatic(Method method, Object... args) {
        return invoke(null, method, args);
    }

    /**
     * 按 JDK 模块访问规则尝试开放成员的反射访问权限。
     *
     * @param member 非空反射成员
     * @param <T>    成员类型
     * @return 同一个成员，可继续执行反射操作
     * @throws IllegalArgumentException 所属模块未开放且无法获得反射访问权限时抛出
     */
    public static <T extends AccessibleObject> T setAccessible(T member) {
        if (!member.trySetAccessible()) {
            throw new IllegalArgumentException("无法获得反射访问权限 " + member);
        }
        return member;
    }

    /**
     * 初始化缓存成员的访问权限。受模块限制的成员仍保留供查询和公开访问。
     *
     * @param member 待登记成员
     * @param <T>    反射成员类型
     * @return 可复用的成员
     */
    private static <T extends AccessibleObject> T prepareAccess(T member) {
        member.trySetAccessible();
        return member;
    }

    /**
     * 建立方法索引。子类方法优先，编译器生成的桥接方法交由实际实现方法代表。
     *
     * @param type 要扫描的类或接口
     * @return 缓存的方法及两个名称索引
     */
    private static MethodIndex indexMethods(Class<?> type) {
        Map<Signature, Member<Method>> signatures = new LinkedHashMap<>();
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                addMethod(signatures, method);
            }
        }
        for (Method method : type.getMethods()) {
            addMethod(signatures, method);
        }
        Map<String, List<Member<Method>>> byName = new LinkedHashMap<>();
        Map<String, List<Member<Method>>> byLowerCase = new LinkedHashMap<>();
        List<Method> methods = new ArrayList<>(signatures.size());
        for (Member<Method> member : signatures.values()) {
            String name = member.value().getName();
            byName.computeIfAbsent(name, unused -> new ArrayList<>()).add(member);
            byLowerCase.computeIfAbsent(name.toLowerCase(Locale.ROOT), unused -> new ArrayList<>()).add(member);
            methods.add(member.value());
        }
        return new MethodIndex(methods, byName, byLowerCase);
    }

    /**
     * 记录一个还未登记过签名的非桥接方法。
     *
     * @param signatures 已登记的方法签名
     * @param method     待登记的方法
     */
    private static void addMethod(Map<Signature, Member<Method>> signatures, Method method) {
        if (!method.isBridge()) {
            Class<?>[] parameters = method.getParameterTypes();
            Signature signature = new Signature(method.getName(), Arrays.asList(parameters));
            signatures.computeIfAbsent(signature, unused -> new Member<>(prepareAccess(method), parameters));
        }
    }

    /**
     * 在名称索引中选取与参数类型匹配的重载。
     *
     * @param type        目标类，可为空
     * @param name        待查找的名称，可为空
     * @param arguments   实参类型数组
     * @param ignoreCase  是否忽略名称大小写
     * @param staticOnly  是否仅接受静态方法
     * @return 最匹配的方法，无匹配时返回 null
     */
    private static Method findMethod(
            Class<?> type, String name, Class<?>[] arguments, boolean ignoreCase, boolean staticOnly) {
        if (type == null || name == null) {
            return null;
        }
        MethodIndex index = METHODS.get(type);
        List<Member<Method>> members = ignoreCase ? index.byLowerCase().get(name.toLowerCase(Locale.ROOT))
                : index.byName().get(name);
        if (members == null) {
            return null;
        }
        return choose(staticOnly ? members.stream().filter(member -> Modifier.isStatic(member.value().getModifiers()))
                .toList() : members, arguments);
    }

    /**
     * 按转换成本选择重载。同分时优先采用各参数都更具体的签名，无法唯一确定时报告歧义。
     *
     * @param candidates 待选成员
     * @param arguments  实参类型数组，允许含有 null
     * @param <E>        可调用成员类型
     * @return 唯一的最佳成员，没有可接受的成员时返回 null
     * @throws IllegalArgumentException 无法确定唯一最佳成员时抛出
     */
    private static <E extends Executable> E choose(List<Member<E>> candidates, Class<?>[] arguments) {
        Member<E> first = null;
        List<Member<E>> ties = null;
        int bestScore = Integer.MAX_VALUE;
        for (Member<E> candidate : candidates) {
            int score = matchScore(candidate, arguments);
            if (score < bestScore) {
                first = candidate;
                bestScore = score;
                ties = null;
            } else if (score == bestScore && score != Integer.MAX_VALUE) {
                if (ties == null) {
                    ties = new ArrayList<>();
                    ties.add(first);
                }
                ties.add(candidate);
            }
        }
        if (ties == null) {
            return first == null ? null : first.value();
        }
        for (Member<E> candidate : ties) {
            boolean mostSpecific = true;
            for (Member<E> other : ties) {
                if (candidate != other && !moreSpecific(candidate, other, arguments)) {
                    mostSpecific = false;
                    break;
                }
            }
            if (mostSpecific) {
                return candidate.value();
            }
        }
        throw new IllegalArgumentException("存在多个匹配的重载 " + ties.stream().map(Member::value).toList());
    }

    /**
     * 计算参数匹配程度，固定参数优先于需要打包的可变参数。
     *
     * @param member    候选成员及其参数类型
     * @param arguments 实参类型，可包含 null
     * @return 匹配成本，不匹配时返回 Integer.MAX_VALUE
     */
    private static int matchScore(Member<?> member, Class<?>[] arguments) {
        Class<?>[] parameters = member.parameters();
        boolean expanded = member.value().isVarArgs() && !matchesVarargArray(parameters, arguments);
        if (expanded ? arguments.length < parameters.length - 1 : arguments.length != parameters.length) {
            return Integer.MAX_VALUE;
        }
        /*
         * JDK 所允许的固定参数数量有限，任意固定参数匹配都应在展开可变参数之前选择。
         */
        int score = expanded ? 4096 : 0;
        for (int index = 0; index < arguments.length; index++) {
            int cost = conversionCost(parameterAt(parameters, index, expanded), arguments[index]);
            if (cost < 0) {
                return Integer.MAX_VALUE;
            }
            score += cost;
        }
        return score;
    }

    /**
     * 比较同分签名的参数类型是否存在严格的由窄到宽关系。
     *
     * @param first     要检查的候选签名
     * @param second    要比较的另一签名
     * @param arguments 实参类型数组
     * @return 首个签名在所有参数上兼容且至少有一个更具体时返回 true
     */
    private static boolean moreSpecific(Member<?> first, Member<?> second, Class<?>[] arguments) {
        Class<?>[] left = first.parameters();
        Class<?>[] right = second.parameters();
        boolean expandLeft = first.value().isVarArgs() && !matchesVarargArray(left, arguments);
        boolean expandRight = second.value().isVarArgs() && !matchesVarargArray(right, arguments);
        int count = expandLeft && expandRight
                ? Math.max(arguments.length, Math.max(left.length, right.length)) : arguments.length;
        boolean narrower = false;
        for (int index = 0; index < count; index++) {
            Class<?> leftType = parameterAt(left, index, expandLeft);
            Class<?> rightType = parameterAt(right, index, expandRight);
            if (leftType != rightType) {
                if (conversionCost(rightType, leftType) < 0) {
                    return false;
                }
                narrower = true;
            }
        }
        return narrower;
    }

    /**
     * 取得实际参数位置对应的声明类型，展开可变参数时使用数组元素类型。
     *
     * @param parameters 成员声明的参数类型
     * @param index      实参下标
     * @param expanded   是否按展开后的可变参数解释
     * @return 该位置对应的形参类型
     */
    private static Class<?> parameterAt(Class<?>[] parameters, int index, boolean expanded) {
        return expanded && index >= parameters.length - 1
                ? parameters[parameters.length - 1].getComponentType() : parameters[index];
    }

    /**
     * 判断可变参数是否已经以最后一个数组参数传入。
     *
     * @param parameters 可变参数方法的声明类型
     * @param arguments  实参类型，最后一项可为空
     * @return 最后一个参数可直接作为数组传入时返回 true
     */
    private static boolean matchesVarargArray(Class<?>[] parameters, Class<?>[] arguments) {
        int last = parameters.length - 1;
        return arguments.length == parameters.length
                && (arguments[last] == null || parameters[last].isAssignableFrom(arguments[last]));
    }

    /**
     * 计算反射调用允许的引用赋值、装拆箱和基本类型拓宽成本。
     *
     * @param target 声明的参数类型
     * @param actual 实参类型，为 null 时表示空引用
     * @return 匹配成本，不兼容时返回负数
     */
    private static int conversionCost(Class<?> target, Class<?> actual) {
        if (target == actual) {
            return 0;
        }
        if (actual == null) {
            return target.isPrimitive() ? -1 : 1;
        }
        if (!target.isPrimitive()) {
            return target.isAssignableFrom(Convert.wrapPrimitive(actual)) ? 1 : -1;
        }
        Class<?> boxedActual = Convert.wrapPrimitive(actual);
        if (Convert.wrapPrimitive(target) == boxedActual) {
            return 2;
        }
        if (boxedActual == Boolean.class || target == boolean.class
                || boxedActual == Double.class || !(Number.class.isAssignableFrom(boxedActual)
                || boxedActual == Character.class)) {
            return -1;
        }
        if (target == short.class && boxedActual == Byte.class) {
            return 3;
        }
        if (target == int.class && (boxedActual == Short.class || boxedActual == Byte.class
                || boxedActual == Character.class)) {
            return 4;
        }
        boolean integral = boxedActual == Integer.class || boxedActual == Short.class || boxedActual == Byte.class
                || boxedActual == Character.class;
        if (target == long.class && integral) {
            return 5;
        }
        if (target == float.class && (integral || boxedActual == Long.class)) {
            return 6;
        }
        return target == double.class && (integral || boxedActual == Long.class || boxedActual == Float.class)
                ? 7 : -1;
    }

    /**
     * 把展开的可变参数打包为目标方法要求的数组。
     *
     * @param executable 待调用的成员
     * @param args       调用参数，可为空
     * @return 可以直接传给 JDK 反射调用的参数数组
     */
    private static Object[] prepareArguments(Executable executable, Object[] args) {
        Object[] values = args == null ? Member.NO_ARGUMENTS : args;
        if (!executable.isVarArgs()) {
            return values;
        }
        Class<?>[] parameters = executable.getParameterTypes();
        int last = parameters.length - 1;
        if (values.length == parameters.length
                && (values[last] == null || parameters[last].isInstance(values[last]))) {
            return values;
        }
        if (values.length < last) {
            throw new IllegalArgumentException("调用参数不足 " + executable);
        }
        Object packed = Array.newInstance(parameters[last].getComponentType(), values.length - last);
        for (int index = last; index < values.length; index++) {
            Array.set(packed, index - last, values[index]);
        }
        Object[] result = Arrays.copyOf(values, parameters.length, Object[].class);
        result[last] = packed;
        return result;
    }

    /**
     * 取得实参类型，空元素保留为空类型供选择可接受空引用的重载。
     *
     * @param args 实参，可为空
     * @return 实参类型数组
     */
    private static Class<?>[] argumentTypes(Object[] args) {
        if (args == null || args.length == 0) {
            return Member.NO_TYPES;
        }
        Class<?>[] types = new Class<?>[args.length];
        for (int index = 0; index < args.length; index++) {
            types[index] = args[index] == null ? null : args[index].getClass();
        }
        return types;
    }

    /**
     * 从实例或代表静态访问的 Class 参数确定目标类型。
     *
     * @param target 非空实例或 Class
     * @return 目标类型
     */
    private static Class<?> targetClass(Object target) {
        return target instanceof Class<?> type ? type : target.getClass();
    }

    /**
     * 校验实例成员的接收对象，静态成员统一传空接收者。
     *
     * @param target    调用方提供的目标对象
     * @param modifiers 成员的访问修饰符
     * @return JDK 反射调用使用的接收者
     */
    private static Object receiver(Object target, int modifiers) {
        if (Modifier.isStatic(modifiers)) {
            return null;
        }
        if (target == null || target instanceof Class<?>) {
            throw new IllegalArgumentException("访问实例成员时必须提供实例");
        }
        return target;
    }

    /**
     * 用名称与固定参数类型识别覆盖方法。
     *
     * @param name       方法名
     * @param parameters 参数类型列表
     */
    private record Signature(String name, List<Class<?>> parameters) {
    }

    /**
     * 保存可复用的调用成员与参数类型，避免查找重载时反复复制类型数组。
     *
     * @param value      方法或构造器
     * @param parameters 声明的参数类型
     * @param <E>        成员类型
     */
    private record Member<E extends Executable>(E value, Class<?>[] parameters) {
        private static final Class<?>[] NO_TYPES = new Class<?>[0];
        private static final Object[] NO_ARGUMENTS = new Object[0];
    }

    /**
     * 描述属于同一个类的方法及名称索引，创建完成后内部状态保持只读。
     *
     * @param methods     方法遍历列表
     * @param byName      区分大小写的名称索引
     * @param byLowerCase 忽略名称大小写时使用的索引
     */
    private record MethodIndex(
            List<Method> methods, Map<String, List<Member<Method>>> byName, Map<String, List<Member<Method>>> byLowerCase) {
    }
}
