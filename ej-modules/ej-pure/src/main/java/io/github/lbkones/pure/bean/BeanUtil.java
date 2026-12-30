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

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.NamingCase;
import io.github.lbkones.pure.text.StrUtil;

import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * 使用 JDK 反射构造对象、复制 Bean 属性及在 Bean 与属性映射之间转换。
 * JavaBean 属性元数据按类缓存，可被多个线程读取，类卸载时可以回收对应缓存。
 * 缓存的构造参数只读，调用方负责使用返回的对象并同步对源对象的修改。
 */
public final class BeanUtil {

    private static final Map<Class<?>, Object> PRIMITIVE_DEFAULTS = Map.of(
            boolean.class, false, char.class, '\0', byte.class, (byte) 0, short.class, (short) 0,
            int.class, 0, long.class, 0L, float.class, 0.0F, double.class, 0.0D);

    /*
     * 宽松模式跳过读取失败的属性。独立标记将这类属性与可覆盖目标的真实空值区分开。
     */
    private static final Object UNREADABLE = new Object();

    private static final ClassValue<Supplier<?>> FACTORIES = new ClassValue<>() {
        /**
         * 为首次使用的目标类型选择构造方式。
         *
         * @param type 要构造的类型
         * @return 可复用的构造操作
         */
        @Override
        protected Supplier<?> computeValue(Class<?> type) {
            return createFactory(type);
        }
    };

    private static final ClassValue<BeanProperties> PROPERTIES = new ClassValue<>() {
        /**
         * 为首次访问的类型识别属性访问器及公开字段。
         *
         * @param type 要扫描的类
         * @return 可复用的属性描述
         */
        @Override
        protected BeanProperties computeValue(Class<?> type) {
            return describe(type);
        }
    };

    /**
     * 工具类通过静态方法使用。
     */
    private BeanUtil() {
    }

    /**
     * 为一批源元素创建并填充目标实例，同一批次复用构造器及目标属性描述。
     *
     * @param source     源集合，可为 null，集合中的空元素对应未填充的目标对象
     * @param targetType 要构造的目标类型，源集合有元素时不能为空
     * @param <R>        目标元素类型
     * @return 按源集合遍历顺序复制的可修改列表，源集合为空时返回新的空列表
     * @throws NullPointerException     源集合有元素且目标类型为 null 时抛出
     * @throws IllegalArgumentException 目标实例无法创建或属性复制失败时抛出
     */
    public static <R> List<R> copyList(Collection<?> source, Class<R> targetType) {
        return copyToList(source, targetType, CopyOptions.DEFAULT);
    }

    /**
     * 调用指定类型的无参构造器，用于显式要求默认实例的调用。
     *
     * @param type 要构造的类型，不能为空
     * @param <T>  返回实例类型
     * @return 新建的实例
     * @throws NullPointerException     类型为 null 时抛出
     * @throws IllegalArgumentException 无法读取或执行无参构造器时抛出
     */
    public static <T> T newNoArgInstance(Class<T> type) {
        try {
            return invokeConstructor(type.getDeclaredConstructor(), new Object[0]);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalArgumentException("无法执行 " + type.getName() + " 的无参构造器",
                    reflectionCause(exception));
        }
    }

    /**
     * 生成目标类型的构造操作。对常见集合接口提供可修改的实现，对其他类优先使用无参构造器。
     * 调用返回的构造操作时，若所有构造器均无法使用，则抛出 {@link IllegalArgumentException}。
     *
     * @param type 目标类型，不能为空
     * @param <T>  返回实例类型
     * @return 可重复调用的构造操作，基本类型返回装箱默认值，非空枚举返回首个常量
     * @throws NullPointerException     目标类型为空时抛出
     * @see Supplier#get
     */
    @SuppressWarnings("unchecked")
    public static <T> Supplier<T> instanceFactory(Class<T> type) {
        return (Supplier<T>) FACTORIES.get(Objects.requireNonNull(type, "目标类型"));
    }

    /**
     * 为指定类准备可复用的构造操作。
     *
     * @param type 已校验的目标类型
     * @param <T>  目标类型
     * @return 调用时构造目标实例的操作
     */
    private static <T> Supplier<T> createFactory(Class<T> type) {
        if (type.isPrimitive()) {
            return () -> Convert.cast(type, primitiveDefault(type));
        }
        if (type.isArray()) {
            return () -> type.cast(Array.newInstance(type.getComponentType(), 0));
        }
        if (type.isEnum() && type.getEnumConstants().length > 0) {
            T first = type.getEnumConstants()[0];
            return () -> first;
        }

        Supplier<?> standard = switch (type.getName()) {
            case "java.util.Map" -> LinkedHashMap::new;
            case "java.util.Collection", "java.util.List", "java.lang.Iterable" -> ArrayList::new;
            case "java.util.Set" -> LinkedHashSet::new;
            case "java.util.Queue", "java.util.Deque" -> LinkedList::new;
            case "java.util.SortedSet", "java.util.NavigableSet" -> TreeSet::new;
            case "java.util.SortedMap", "java.util.NavigableMap" -> TreeMap::new;
            default -> null;
        };
        if (standard != null) {
            return () -> type.cast(standard.get());
        }

        /*
         * 保留对仅有带参构造器的类型的兼容。构造失败时保留最先发生的异常，
         * 以便调用方定位构造器内的问题。
         */
        List<Constructor<?>> constructors = new ArrayList<>(List.of(type.getDeclaredConstructors()));
        constructors.sort((first, second) -> Integer.compare(first.getParameterCount(), second.getParameterCount()));
        List<ConstructorCall> calls = new ArrayList<>(constructors.size());
        for (Constructor<?> constructor : constructors) {
            Class<?>[] parameterTypes = constructor.getParameterTypes();
            Object[] arguments = new Object[parameterTypes.length];
            for (int index = 0; index < parameterTypes.length; index++) {
                arguments[index] = primitiveDefault(parameterTypes[index]);
            }
            calls.add(new ConstructorCall(constructor, arguments));
        }
        return () -> {
            ReflectiveOperationException firstFailure = null;
            for (ConstructorCall call : calls) {
                try {
                    return type.cast(invokeConstructor(call.constructor(), call.arguments()));
                } catch (ReflectiveOperationException exception) {
                    if (firstFailure == null) {
                        firstFailure = exception;
                    }
                }
            }
            Throwable cause = firstFailure == null ? null : reflectionCause(firstFailure);
            throw new IllegalArgumentException("无法构造 " + type.getName(), cause);
        };
    }

    /**
     * 把映射或可读 Bean 转换为目标 Bean，必要时通过记录类的规范构造器设置只读组件。
     *
     * @param source     非空源值
     * @param targetType 要构造的 Bean 或记录类，不能为空
     * @param <T>        目标类型
     * @return 转换后的对象
     * @throws NullPointerException     源值或目标类型为 null 时抛出
     * @throws IllegalArgumentException 源值与目标类型不兼容或复制失败时抛出
     */
    public static <T> T convertBean(Object source, Class<T> targetType) {
        return convertBean(source, targetType, UnaryOperator.identity());
    }

    /**
     * 创建目标 Bean，并按给定的泛型解析规则转换属性或记录组件。
     *
     * @param source 非空原对象或映射
     * @param targetType 非空目标类型
     * @param resolver 将属性声明中的类型变量绑定到目标类型的函数
     * @param <T> 目标类型
     * @return 新创建的 Bean 或记录
     * @throws NullPointerException 源值或目标类型为空时抛出
     * @throws IllegalArgumentException 源值不兼容、目标无法构造或属性转换失败时抛出
     */
    static <T> T convertBean(Object source, Class<T> targetType, UnaryOperator<Type> resolver) {
        Objects.requireNonNull(source, "源对象");
        if (targetType.isRecord()) {
            return createRecord(source, targetType, CopyOptions.DEFAULT, resolver);
        }

        boolean hasWritableProperties = !PROPERTIES.get(targetType).writers().isEmpty();
        boolean readableSource = source instanceof Map<?, ?> || !PROPERTIES.get(source.getClass()).readers().isEmpty();
        if (!ListTs.hasContent(source) || (hasWritableProperties && readableSource)) {
            T target = instanceFactory(targetType).get();
            copyProperties(source, target, CopyOptions.DEFAULT, resolver);
            return target;
        }
        throw new IllegalArgumentException("无法将 " + source.getClass().getName() + " 转换为 " + targetType.getName());
    }

    /**
     * 先选取匹配且允许复制的属性，再按组件的声明顺序解析构造参数。
     * 缺失、排除或跳过的组件使用 Java 类型默认值，规范构造器始终负责校验整条记录。
     *
     * @param source 非空原对象或映射
     * @param type 已确认是 Record 的目标类型
     * @param options 已确定的拷贝配置，覆盖配置仅用于已有目标
     * @param resolver 组件类型的泛型解析规则，不能为空
     * @param <T> 目标记录类型
     * @return 通过规范构造器创建的记录
     * @throws IllegalArgumentException 组件读取、转换或记录构造失败时抛出
     */
    private static <T> T createRecord(Object source, Class<T> type, CopyOptions options,
                                      UnaryOperator<Type> resolver) {
        RecordComponent[] components = type.getRecordComponents();
        Map<String, RecordComponent> byName = new LinkedHashMap<>();
        for (RecordComponent component : components) {
            byName.put(component.getName(), component);
        }

        boolean fromMap = source instanceof Map<?, ?>;
        Map<?, ?> input = source instanceof Map<?, ?> map ? map : PROPERTIES.get(source.getClass()).readers();
        Map<String, Map.Entry<?, ?>> selected = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : input.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            String sourceName = entry.getKey().toString();
            RecordComponent component = findProperty(byName, sourceName, options);
            if (component == null || isIgnored(sourceName, component.getName(), options)) {
                continue;
            }
            /*
             * 显式组件名优先于下划线及大小写别名，即使该键的值为空。
             * Bean 属性此时只记录访问器，避免读取不参与构造的属性。
             */
            String componentName = component.getName();
            if (sourceName.equals(componentName)) {
                selected.put(componentName, entry);
            } else {
                selected.putIfAbsent(componentName, entry);
            }
        }

        Class<?>[] parameterTypes = new Class<?>[components.length];
        Object[] arguments = new Object[components.length];
        for (int index = 0; index < components.length; index++) {
            RecordComponent component = components[index];
            Class<?> parameterType = component.getType();
            parameterTypes[index] = parameterType;
            arguments[index] = primitiveDefault(parameterType);
            Map.Entry<?, ?> entry = selected.get(component.getName());
            if (entry == null) {
                continue;
            }
            Object value = fromMap ? entry.getValue()
                    : readProperty((String) entry.getKey(), (AccessibleObject) entry.getValue(), source,
                                   options.skipErrors());
            if (value == null || value == UNREADABLE) {
                continue;
            }
            try {
                Object converted = Convert.convert(resolver.apply(component.getGenericType()), value);
                if (converted != null) {
                    arguments[index] = converted;
                }
            } catch (RuntimeException exception) {
                if (!options.skipErrors()) {
                    throw new IllegalArgumentException("无法转换记录组件 " + component.getName(), exception);
                }
            }
        }
        try {
            return invokeConstructor(type.getDeclaredConstructor(parameterTypes), arguments);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalArgumentException("无法创建记录 " + type.getName(), reflectionCause(exception));
        }
    }

    /**
     * 将 Bean 的可读属性收集为映射，属性值保持原引用。
     *
     * @param source 非空的 JavaBean 或记录实例
     * @return 包含可读属性的可修改映射
     * @throws NullPointerException     源对象为 null 时抛出
     * @throws IllegalArgumentException 读取属性失败时抛出
     */
    public static Map<String, Object> beanToMap(Object source) {
        Map<String, Object> result = new LinkedHashMap<>();
        PROPERTIES.get(source.getClass()).readers().forEach((name, member) ->
                result.put(name, readProperty(name, member, source, false)));
        return result;
    }

    /**
     * 读取 Bean 的可读属性，可同时转换属性名及过滤空值。
     *
     * @param source 源对象，可为空
     * @param underline 是否将键转换为下划线命名
     * @param ignoreNull 是否略过空属性
     * @return 独立结果映射
     */
    public static Map<String, Object> beanToMap(Object source, boolean underline, boolean ignoreNull) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (source == null) {
            return result;
        }
        beanToMap(source).forEach((name, value) -> {
            if (value != null || !ignoreNull) {
                result.put(underline ? NamingCase.toUnderlineCase(name) : name, value);
            }
        });
        return result;
    }

    /**
     * 按配置创建 Bean 或 Record 并映射源值。Record 缺省组件使用 Java 默认值，
     * 组件全部解析完毕后调用规范构造器。
     *
     * @param source 源 Bean 或映射，可为空
     * @param type 非空目标类
     * @param options 拷贝配置，可为空
     * @param <T> 目标类型
     * @return 转换后的 Bean，输入为空时返回 null
     */
    public static <T> T toBean(Object source, Class<T> type, CopyOptions options) {
        if (source == null) {
            return null;
        }
        if (type.isRecord()) {
            return createRecord(source, type, options == null ? CopyOptions.DEFAULT : options,
                                UnaryOperator.identity());
        }
        T result = instanceFactory(type).get();
        copyProperties(source, result, options);
        return result;
    }

    /**
     * 按配置将列名映射到新的 Bean。拷贝可匹配目标的驼峰属性。
     *
     * @param source 源映射，可为空
     * @param type 非空目标类
     * @param options 拷贝配置，可为空
     * @param <T> 目标类型
     * @return 转换后的 Bean
     */
    public static <T> T mapToBean(Map<?, ?> source, Class<T> type, CopyOptions options) {
        return toBean(source, type, options);
    }


    /**
     * 判断类是否声明或继承公开的 JavaBean 读取方法。
     *
     * @param type 要检查的类型，可为空
     * @return 有属性读取方法时返回 true
     */
    public static boolean hasGetter(Class<?> type) {
        return type != null && PROPERTIES.get(type).readers().values().stream().anyMatch(Method.class::isInstance);
    }

    /**
     * 判断类型是否存在可调用的 JavaBean 写入方法。
     *
     * @param type 要检查的类型，可为空
     * @return 存在属性写入方法时返回 true
     */
    public static boolean hasSetter(Class<?> type) {
        return type != null && PROPERTIES.get(type).writers().values().stream()
                .anyMatch(writer -> writer.member() instanceof Method);
    }

    /**
     * 判断类型是否存在可读的公开实例字段。
     *
     * @param type 要检查的类型，可为空
     * @return 存在公开实例字段时返回 true
     */
    public static boolean hasPublicField(Class<?> type) {
        return type != null && Arrays.stream(type.getFields()).anyMatch(field -> !Modifier.isStatic(field.getModifiers()));
    }

    /**
     * 判断类型是否提供此工具可以写入的 Bean 属性或公开字段。
     *
     * @param type 要检查的类型，可为空
     * @return 至少存在一个可写属性时返回 true
     */
    public static boolean isBean(Class<?> type) {
        return type != null && !PROPERTIES.get(type).writers().isEmpty();
    }

    /**
     * 判断类型是否具有可读取的 Bean 属性。
     *
     * @param type 要检查的类型，可为空
     * @return 存在可读属性时返回 true
     */
    public static boolean isReadableBean(Class<?> type) {
        return type != null && !PROPERTIES.get(type).readers().isEmpty();
    }

    /**
     * 取得标准 JavaBean 属性描述器数组。
     *
     * @param type 非空 Bean 类型
     * @return 可独立调整的描述器数组
     */
    public static PropertyDescriptor[] getPropertyDescriptors(Class<?> type) {
        return getPropertyDescriptorMap(type, false).values().toArray(PropertyDescriptor[]::new);
    }

    /**
     * 按属性名获取标准描述器。
     *
     * @param type 非空 Bean 类型
     * @param name 非空属性名
     * @return 对应的描述器，缺失时返回 null
     */
    public static PropertyDescriptor getPropertyDescriptor(Class<?> type, String name) {
        return getPropertyDescriptor(type, name, false);
    }

    /**
     * 查找标准属性描述器，可选择忽略大小写。
     *
     * @param type 非空 Bean 类型
     * @param name 非空属性名
     * @param ignoreCase 为 true 时忽略名称大小写
     * @return 对应描述器，缺失时返回 null
     */
    public static PropertyDescriptor getPropertyDescriptor(Class<?> type, String name, boolean ignoreCase) {
        return getPropertyDescriptorMap(type, ignoreCase).get(name);
    }

    /**
     * 读取点分隔的嵌套 Bean 或映射属性，每层映射先检查剩余路径是否为精确键。
     *
     * @param source 源 Bean 或映射，可为空
     * @param path 点分隔的属性路径，可为空
     * @param <T> 预期结果类型
     * @return 属性值，路径为空或缺少任一层属性时返回 null
     * @throws IllegalArgumentException 属性读取失败时抛出
     */
    @SuppressWarnings("unchecked")
    public static <T> T getProperty(Object source, String path) {
        if (StrUtil.isEmpty(path)) {
            return null;
        }
        Object current = source;
        int start = 0;
        while (current != null && start < path.length()) {
            int separator = path.indexOf('.', start);
            if (current instanceof Map<?, ?> map) {
                String remainder = path.substring(start);
                if (separator < 0 || map.containsKey(remainder)) {
                    return (T) map.get(remainder);
                }
            }
            if (separator == start) {
                return null;
            }
            String name = separator < 0 ? path.substring(start) : path.substring(start, separator);
            if (current instanceof Map<?, ?> values) {
                current = values.get(name);
            } else {
                AccessibleObject reader = PROPERTIES.get(current.getClass()).readers().get(name);
                current = reader == null ? null : readProperty(name, reader, current, false);
            }
            if (separator < 0) {
                return (T) current;
            }
            start = separator + 1;
        }
        return null;
    }

    /**
     * 创建 Bean 并按默认选项填充属性。
     *
     * @param source 源 Bean 或映射，可为空
     * @param type 非空目标类型
     * @param <T> 目标类型
     * @return 新目标 Bean，源为空时返回 null
     */
    public static <T> T toBean(Object source, Class<T> type) {
        return toBean(source, type, CopyOptions.DEFAULT);
    }

    /**
     * 转换可匹配的属性，跳过单个属性的读取和转换错误。
     *
     * @param source 源 Bean 或映射，可为空
     * @param type 非空目标类型
     * @param <T> 目标类型
     * @return 新目标 Bean，源为空时返回 null
     */
    public static <T> T toBeanIgnoreError(Object source, Class<T> type) {
        return toBean(source, type, new CopyOptions(false, true, Set.of(), false, true));
    }

    /**
     * 按字段名和既有命名转换规则把映射填充为 Bean。
     *
     * @param source 源字段映射，可为空
     * @param type 非空目标类型
     * @param ignoreError 是否跳过属性转换失败
     * @param <T> 目标类型
     * @return 新目标 Bean，源为空时返回 null
     */
    public static <T> T mapToBean(Map<?, ?> source, Class<T> type, boolean ignoreError) {
        return mapToBean(source, type, new CopyOptions(false, true, Set.of(), false, ignoreError));
    }

    /**
     * 将不区分大小写的属性映射转换为 Bean。
     *
     * @param source 源字段映射，可为空
     * @param type 非空目标类型
     * @param ignoreError 是否跳过属性转换失败
     * @param <T> 目标类型
     * @return 新目标 Bean，源为空时返回 null
     */
    public static <T> T mapToBeanIgnoreCase(Map<?, ?> source, Class<T> type, boolean ignoreError) {
        return mapToBean(source, type, new CopyOptions(false, true, Set.of(), true, ignoreError));
    }

    /**
     * 按选项将映射填充到调用方提供的 Bean。
     *
     * @param source 源字段映射，可为空
     * @param target 非空目标 Bean
     * @param options 拷贝选项，可为空
     * @param <T> 目标类型
     * @return 原目标 Bean
     */
    public static <T> T fillBeanWithMap(Map<?, ?> source, T target, CopyOptions options) {
        copyProperties(source, target, options);
        return target;
    }

    /**
     * 将映射填充到现有 Bean，可跳过属性级转换错误。
     *
     * @param source 源字段映射，可为空
     * @param target 非空目标 Bean
     * @param ignoreError 是否跳过属性转换错误
     * @param <T> 目标类型
     * @return 原目标 Bean
     */
    public static <T> T fillBeanWithMap(Map<?, ?> source, T target, boolean ignoreError) {
        return fillBeanWithMap(source, target, new CopyOptions(false, true, Set.of(), false, ignoreError));
    }

    /**
     * 批量复制到新的 Bean 列表，同批复用构造器。
     *
     * @param source 可为空的源集合
     * @param type 目标类型，非空源集合时必须提供
     * @param <T> 目标类型
     * @return 独立可修改列表
     */
    public static <T> List<T> copyToList(Collection<?> source, Class<T> type) {
        return copyList(source, type);
    }

    /**
     * 按选项把一组 Bean 或映射复制为新目标实例。非空元素映射为 Record 时，
     * 将组件值传给规范构造器。为空的元素使用目标类型的默认构造策略。
     *
     * @param source 可为空的源集合
     * @param type 目标类型，非空源集合时必须提供
     * @param options 拷贝选项，为 null 时使用默认选项
     * @param <T> 目标类型
     * @return 按源集合遍历顺序返回独立可修改列表
     * @throws IllegalArgumentException 目标实例无法创建或属性复制失败时抛出
     */
    public static <T> List<T> copyToList(Collection<?> source, Class<T> type, CopyOptions options) {
        if (ListTs.isEmpty(source)) {
            return new ArrayList<>();
        }
        Supplier<T> factory = instanceFactory(type);
        CopyOptions settings = options == null ? CopyOptions.DEFAULT : options;
        List<T> result = new ArrayList<>(source.size());
        boolean record = type.isRecord();
        for (Object value : source) {
            if (record && value != null) {
                result.add(createRecord(value, type, settings, UnaryOperator.identity()));
                continue;
            }
            T target = factory.get();
            copyProperties(value, target, settings);
            result.add(target);
        }
        return result;
    }

    /**
     * 复制属性，忽略按名称列出的字段。
     *
     * @param source 源 Bean 或映射，可为空
     * @param target 非空目标对象
     * @param ignoredProperty 第一个要跳过的属性名，不可为空
     * @param otherIgnoredProperties 其余要跳过的属性名，数组及元素须非空
     */
    public static void copyProperties(Object source, Object target, String ignoredProperty, String... otherIgnoredProperties) {
        Set<String> ignored = new LinkedHashSet<>(Arrays.asList(otherIgnoredProperties));
        ignored.add(ignoredProperty);
        copyProperties(source, target, new CopyOptions(false, true, ignored));
    }

    /**
     * 将 Bean 属性写入调用方给定的映射。
     *
     * @param source 源 Bean，可为空
     * @param target 非空可修改映射
     * @param underline 是否使用下划线命名
     * @param ignoreNull 是否跳过空属性
     * @return 原目标映射
     */
    public static Map<String, Object> beanToMap(Object source, Map<String, Object> target, boolean underline, boolean ignoreNull) {
        target.putAll(beanToMap(source, underline, ignoreNull));
        return target;
    }

    /**
     * 将单个源值转换并写入可写属性。
     *
     * @param target 非空目标 Bean
     * @param name 非空属性名
     * @param value 源值，可为空
     */
    public static void setProperty(Object target, String name, Object value) {
        PropertyWriter writer = findProperty(PROPERTIES.get(target.getClass()).writers(), name, CopyOptions.DEFAULT);
        if (writer != null) {
            writeProperty(writer, target, value, CopyOptions.DEFAULT, UnaryOperator.identity());
        }
    }

    /**
     * 返回标准 JavaBean 属性描述器。
     *
     * @param type 非空 Bean 类
     * @param ignoreCase 是否忽略查找键的大小写
     * @return 不缓存给调用方的独立属性映射
     */
    public static Map<String, PropertyDescriptor> getPropertyDescriptorMap(Class<?> type, boolean ignoreCase) {
        Map<String, PropertyDescriptor> result = ignoreCase
                ? new TreeMap<>(String.CASE_INSENSITIVE_ORDER) : new LinkedHashMap<>();
        try {
            for (PropertyDescriptor property : Introspector.getBeanInfo(type).getPropertyDescriptors()) {
                result.put(property.getName(), property);
            }
            return result;
        } catch (IntrospectionException failure) {
            throw new IllegalArgumentException("无法读取 Bean 属性 " + type.getName(), failure);
        }
    }

    /**
     * 将源对象的属性复制到已有目标对象。默认写入空引用值并覆盖已有属性，
     * 目标为 Bean 时按声明类型转换属性值，为映射时保留原值。
     *
     * @param source 源 Bean、记录或属性映射，为 null 或与目标为同一实例时直接结束
     * @param target 已有的目标 Bean 或可修改的映射，不能为空
     * @throws NullPointerException     目标对象为空时抛出
     * @throws IllegalArgumentException 属性读取、转换或写入失败时抛出
     * @throws UnsupportedOperationException 目标映射不支持写入时抛出
     */
    public static void copyProperties(Object source, Object target) {
        copyProperties(source, target, CopyOptions.DEFAULT);
    }

    /**
     * 创建目标对象的新实例并复制源属性。
     *
     * @param source 源对象，可为空
     * @param type 非空目标类
     * @param <T> 目标类型
     * @return 新实例，源对象为空时返回 null
     */
    public static <T> T copyProperties(Object source, Class<T> type) {
        return toBean(source, type, CopyOptions.DEFAULT);
    }

    /**
     * 按配置将属性复制到已有目标对象。Bean 目标优先匹配同名属性，
     * 然后用下划线转驼峰规则查找，只有目标可写且符合配置时才读取对应的源属性。
     * 复制失败时已写入目标 Bean 的值会保留，调用方负责同步对共享源对象和目标对象的访问。
     *
     * @param source  源 Bean、记录或属性映射，为 null 或与目标为同一实例时直接结束
     * @param target  已有的目标 Bean 或可修改的映射，不能为空
     * @param options 拷贝配置，为 null 时使用 {@link CopyOptions#DEFAULT}
     * @throws NullPointerException          目标对象为空时抛出
     * @throws IllegalArgumentException      属性读取、转换或写入失败时抛出
     * @throws UnsupportedOperationException 目标映射不支持写入时抛出
     */
    public static void copyProperties(Object source, Object target, CopyOptions options) {
        copyProperties(source, target, options, UnaryOperator.identity());
    }

    /**
     * 按拷贝配置和当前 Bean 的泛型绑定写入属性。字段和访问器仍使用原来的属性缓存。
     *
     * @param source 原对象或映射，可为空，与目标为同一实例时跳过复制
     * @param target 非空目标对象
     * @param options 拷贝配置，可为空
     * @param resolver 非空目标属性类型解析函数
     */
    @SuppressWarnings("unchecked")
    private static void copyProperties(Object source, Object target, CopyOptions options, UnaryOperator<Type> resolver) {
        Objects.requireNonNull(target, "目标对象");
        if (source == null || source == target) {
            return;
        }
        CopyOptions settings = options == null ? CopyOptions.DEFAULT : options;
        if (target instanceof Map<?, ?> map) {
            copyToMap(source, (Map<Object, Object>) map, settings);
            return;
        }

        BeanProperties targetProperties = PROPERTIES.get(target.getClass());
        Map<String, PropertyWriter> writers = targetProperties.writers();
        if (writers.isEmpty()) {
            return;
        }
        if (source instanceof Map<?, ?> map) {
            map.forEach((key, value) -> {
                if (key != null) {
                    String name = key.toString();
                    PropertyWriter writer = findProperty(writers, name, settings);
                    if (canWrite(name, writer, target, targetProperties, settings)) {
                        writeProperty(writer, target, value, settings, resolver);
                    }
                }
            });
        } else {
            PROPERTIES.get(source.getClass()).readers().forEach((name, member) -> {
                PropertyWriter writer = findProperty(writers, name, settings);
                if (canWrite(name, writer, target, targetProperties, settings)) {
                    Object value = readProperty(name, member, source, settings.skipErrors());
                    writeProperty(writer, target, value, settings, resolver);
                }
            });
        }
    }

    /**
     * 从映射或 Bean 读取属性，按配置选取可写入的条目并批量写入目标映射。
     *
     * @param source 非空的源 Bean、记录或映射
     * @param target 非空、允许写入的目标映射
     * @param options 已确定的拷贝配置
     */
    private static void copyToMap(Object source, Map<Object, Object> target, CopyOptions options) {
        if (source instanceof Map<?, ?> input) {
            /*
             * 源可为目标的视图。复制条目后再读取或写入目标，避免访问顺序映射的重排
             * 打断源迭代。使用列表保留原键对象，也让身份映射自行决定键的等价关系。
             */
            List<Map.Entry<?, ?>> entries = new ArrayList<>(input.size());
            input.forEach((key, value) -> {
                boolean ignored = key instanceof String name && options.ignoredProperties().contains(name);
                if (!ignored && (!options.ignoreNullValues() || value != null)) {
                    entries.add(new AbstractMap.SimpleImmutableEntry<>(key, value));
                }
            });
            if (!options.overwrite()) {
                entries.removeIf(entry -> target.get(entry.getKey()) != null);
            }
            entries.forEach(entry -> target.put(entry.getKey(), entry.getValue()));
            return;
        }

        /*
         * 先收集符合条件的 Bean 属性，严格模式读取失败时无需写入部分结果。
         */
        Map<String, Object> updates = new LinkedHashMap<>();
        PROPERTIES.get(source.getClass()).readers().forEach((name, member) -> {
            if (!options.ignoredProperties().contains(name) && (options.overwrite() || target.get(name) == null)) {
                Object value = readProperty(name, member, source, options.skipErrors());
                if (value != UNREADABLE && (!options.ignoreNullValues() || value != null)) {
                    updates.put(name, value);
                }
            }
        });
        if (!updates.isEmpty()) {
            target.putAll(updates);
        }
    }

    /**
     * 检查目标属性及配置，允许覆盖时无需调用目标的读取方法。
     *
     * @param sourceName       原始源属性名
     * @param writer           目标写入描述，为 null 时直接跳过
     * @param target           非空目标 Bean
     * @param targetProperties 目标属性元数据
     * @param options          已确定的拷贝配置
     * @return 属性可写且配置允许时返回 true
     */
    private static boolean canWrite(
            String sourceName, PropertyWriter writer, Object target, BeanProperties targetProperties,
            CopyOptions options) {
        if (writer == null) {
            return false;
        }
        if (isIgnored(sourceName, writer.name(), options)) {
            return false;
        }
        if (options.overwrite()) {
            return true;
        }
        AccessibleObject reader = targetProperties.readers().get(writer.name());
        return reader != null && readProperty(writer.name(), reader, target, options.skipErrors()) == null;
    }

    /**
     * 检查原名及映射后的规范名，确保名称转换后仍执行排除规则。
     *
     * @param sourceName 原始源属性名，不能为空
     * @param targetName 目标属性名或组件名，不能为空
     * @param options 已确定的拷贝配置
     * @return 任一名称在排除范围时返回 true
     */
    private static boolean isIgnored(String sourceName, String targetName, CopyOptions options) {
        Set<String> ignored = options.ignoredProperties();
        return ignored.contains(sourceName) || ignored.contains(targetName);
    }

    /**
     * 优先按原属性名匹配，在需要时再按已有的下划线转驼峰规则匹配。
     *
     * @param properties 目标属性或组件映射
     * @param name 源属性名
     * @param options 属性匹配规则
     * @param <T> 属性描述或记录组件的类型
     * @return 匹配的目标，找不到时返回 null
     */
    private static <T> T findProperty(Map<String, T> properties, String name, CopyOptions options) {
        T property = properties.get(name);
        if (property != null) {
            return property;
        }
        String camelName = name.indexOf('_') >= 0 ? NamingCase.toCamelCase(name) : name;
        property = properties.get(camelName);
        if (property == null && options.caseInsensitive()) {
            for (Map.Entry<String, T> entry : properties.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(name) || entry.getKey().equalsIgnoreCase(camelName)) {
                    return entry.getValue();
                }
            }
        }
        return property;
    }

    /**
     * 识别 JavaBean 访问器、与读取方法成对的链式 setter、记录类组件和公开字段。
     *
     * @param type 待分析类型
     * @return 不可修改的可读及可写属性映射
     * @throws IllegalArgumentException 无法读取 Bean 元数据时抛出
     */
    private static BeanProperties describe(Class<?> type) {
        Map<String, AccessibleObject> readers = new LinkedHashMap<>();
        Map<String, PropertyWriter> writers = new LinkedHashMap<>();
        ConvertTypeBindings bindings = new ConvertTypeBindings(type);
        try {
            for (PropertyDescriptor property : Introspector.getBeanInfo(type, Introspector.IGNORE_ALL_BEANINFO)
                    .getPropertyDescriptors()) {
                String name = property.getName();
                if ("class".equals(name) || Boolean.TRUE.equals(property.getValue("transient"))) {
                    continue;
                }
                Method getter = property.getReadMethod();
                if (getter != null) {
                    readers.put(name, getter);
                }
                Method setter = property.getWriteMethod();
                if (setter == null && getter != null) {
                    setter = findChainedSetter(type, getter);
                }
                if (setter != null) {
                    Type propertyType = bindings.resolve(setter.getGenericParameterTypes()[0]);
                    writers.put(name, new PropertyWriter(name, setter, propertyType, setter.getParameterTypes()[0]));
                }
            }
        } catch (IntrospectionException exception) {
            throw new IllegalArgumentException("无法读取 " + type.getName() + " 的 Bean 属性", exception);
        }
        if (type.isRecord()) {
            for (RecordComponent component : type.getRecordComponents()) {
                /*
                 * 组件的规范访问器决定记录值，避免同名 JavaBean getter 返回展示值或派生值时改写原始数据。
                 */
                readers.put(component.getName(), component.getAccessor());
            }
        }
        for (Field field : type.getFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers)) {
                continue;
            }
            readers.putIfAbsent(field.getName(), field);
            if (!Modifier.isFinal(modifiers)) {
                String name = field.getName();
                Type propertyType = bindings.resolve(field.getGenericType());
                writers.putIfAbsent(name, new PropertyWriter(name, field, propertyType, field.getType()));
            }
        }
        /*
         * JavaBean 将 isPrimary() 识别为 primary，注解和字段映射可能仍使用 isPrimary。
         * 在确认所有正常属性后补充别名，保留显式同名属性的优先级。
         */
        readers.forEach((name, reader) -> {
            PropertyWriter writer = writers.get(name);
            if (writer != null && reader instanceof Method getter
                    && getter.getReturnType() == boolean.class && getter.getName().startsWith("is")) {
                writers.putIfAbsent(getter.getName(), writer);
            }
        });
        return new BeanProperties(Collections.unmodifiableMap(readers), Collections.unmodifiableMap(writers));
    }

    /**
     * JDK 属性描述器只识别返回 void 的 setter。这里复用读取方法的名称后缀和类型，
     * 将返回声明类或其子类型的公开实例方法识别为链式 setter。
     *
     * @param type 正在分析属性的 Bean 类型
     * @param getter JDK 已识别的公开属性读取方法
     * @return 参数类型与读取方法返回类型相同的链式 setter，无匹配时返回 null
     */
    private static Method findChainedSetter(Class<?> type, Method getter) {
        String getterName = getter.getName();
        String suffix = getterName.substring(getterName.startsWith("is") ? 2 : 3);
        try {
            Method setter = type.getMethod("set" + suffix, getter.getReturnType());
            if (!Modifier.isStatic(setter.getModifiers())
                    && setter.getDeclaringClass().isAssignableFrom(setter.getReturnType())) {
                return setter;
            }
        } catch (NoSuchMethodException ignored) {
            /*
             * 只有读取方法的属性保持只读。
             */
        }
        return null;
    }

    /**
     * 读取属性值，必要时允许访问非公开 Bean 类的公开成员。
     *
     * @param name   属性名，用于定位错误
     * @param member 属性读取方法或公开字段
     * @param source 非空源实例
     * @param skipErrors 是否跳过读取失败
     * @return 属性值，可能为空，宽松模式下读取失败时返回内部标记
     * @throws IllegalArgumentException 严格模式下属性读取失败时抛出
     */
    private static Object readProperty(String name, AccessibleObject member, Object source, boolean skipErrors) {
        try {
            if (!member.canAccess(source)) {
                member.trySetAccessible();
            }
            return member instanceof Method getter ? getter.invoke(source) : ((Field) member).get(source);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            if (skipErrors) {
                return UNREADABLE;
            }
            throw new IllegalArgumentException("无法读取属性 " + name, reflectionCause(exception));
        }
    }

    /**
     * 转换并写入属性，空值不能写入基本类型。配置忽略空值时也跳过转换后产生的空引用。
     *
     * @param writer           目标属性描述
     * @param target           非空目标实例
     * @param value            源属性值，可为空，读取失败的内部标记会被跳过
     * @param options          空引用及异常处理规则
     * @param resolver         非空目标属性类型解析函数
     * @throws IllegalArgumentException 转换或反射调用失败时抛出
     */
    private static void writeProperty(PropertyWriter writer, Object target, Object value, CopyOptions options,
                                      UnaryOperator<Type> resolver) {
        boolean skipNull = options.ignoreNullValues() || writer.rawType().isPrimitive();
        if (value == UNREADABLE || (value == null && skipNull)) {
            return;
        }
        try {
            Object converted = Convert.convert(resolver.apply(writer.type()), value);
            if (converted == null && skipNull) {
                return;
            }
            AccessibleObject member = writer.member();
            if (!member.canAccess(target)) {
                member.trySetAccessible();
            }
            if (member instanceof Method setter) {
                setter.invoke(target, converted);
            } else {
                ((Field) member).set(target, converted);
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            if (!options.skipErrors()) {
                throw new IllegalArgumentException("无法写入属性 " + writer.name(), reflectionCause(exception));
            }
        }
    }

    /**
     * 执行构造器，允许在模块开放的情况下访问非公开构造器。
     *
     * @param constructor 已选定的构造器
     * @param arguments   实际参数，数量与构造器形参一致
     * @param <T>         实例类型
     * @return 构造得到的实例
     * @throws ReflectiveOperationException 构造器不可访问或执行失败时抛出
     */
    private static <T> T invokeConstructor(Constructor<T> constructor, Object[] arguments)
            throws ReflectiveOperationException {
        if (!constructor.canAccess(null)) {
            constructor.trySetAccessible();
        }
        return constructor.newInstance(arguments);
    }

    /**
     * 取得构造器或访问器抛出的原始原因，避免反射包装隐藏调用现场。
     *
     * @param exception 捕获的构造、访问或转换异常
     * @return 原始原因或传入异常
     */
    private static Throwable reflectionCause(Exception exception) {
        return exception instanceof InvocationTargetException invocation ? invocation.getCause() : exception;
    }

    /**
     * 取得基本类型的装箱默认值，引用类型使用 null。
     *
     * @param type 构造器参数或数组元素的声明类型
     * @return Java 的类型默认值，void 对应 null
     */
    static Object primitiveDefault(Class<?> type) {
        return PRIMITIVE_DEFAULTS.get(type);
    }

    /**
     * 配置属性拷贝时的空值、覆盖及排除规则。实例不可修改，可以在多线程间复用。
     *
     * @param ignoreNullValues  为 true 时跳过空引用值，目标是 Bean 时也跳过转换产生的空引用值
     * @param overwrite         为 false 时只填充值为 null 的目标属性或映射键，目标 Bean 的只写属性会跳过
     * @param ignoredProperties 要跳过的属性名，按大小写精确匹配源名称或最终目标属性名，为 null 时不排除
     * @param caseInsensitive   是否在映射 Bean 或 Record 时忽略属性名的大小写
     * @param skipErrors        是否跳过读取、转换或写入失败的单个属性，构造器及目标映射写入失败仍会抛出
     */
    public record CopyOptions(boolean ignoreNullValues, boolean overwrite, Set<String> ignoredProperties,
                              boolean caseInsensitive, boolean skipErrors) {

        /**
         * 默认拷贝配置，保留空引用值、允许覆盖且不排除属性。
         */
        public static final CopyOptions DEFAULT = new CopyOptions(false, true, Set.of());

        /**
         * 局部更新时跳过空引用，允许非空值覆盖已有属性。空字符串仍可写入文本属性。
         */
        public static final CopyOptions IGNORE_NULL_VALUES = new CopyOptions(true, true, Set.of());

        /**
         * 创建配置并快照化属性名，避免调用者后续修改原集合影响拷贝行为。
         *
         * @param ignoreNullValues  是否忽略空引用值
         * @param overwrite         是否覆盖已有值
         * @param ignoredProperties 要排除的属性名，为 null 时按空集合处理
         * @param caseInsensitive 是否进行大小写不敏感匹配
         * @param skipErrors 是否跳过无法读取、转换或写入的属性
         * @throws NullPointerException 属性名集合包含 null 元素时抛出
         */
        public CopyOptions {
            ignoredProperties = ignoredProperties == null ? Set.of() : Set.copyOf(ignoredProperties);
        }

        /**
         * 采用大小写敏感且保留转换异常的默认配置。
         *
         * @param ignoreNullValues 是否略过空值
         * @param overwrite 是否覆盖已有值
         * @param ignoredProperties 要排除的属性名
         */
        public CopyOptions(boolean ignoreNullValues, boolean overwrite, Set<String> ignoredProperties) {
            this(ignoreNullValues, overwrite, ignoredProperties, false, false);
        }
    }

    /**
     * 缓存反射构造器及其固定默认实参，所有实例各自通过构造器创建。
     *
     * @param constructor 备选构造器
     * @param arguments   默认实参数组，在初始化后只读
     */
    private record ConstructorCall(Constructor<?> constructor, Object[] arguments) {
    }

    /**
     * 保存一个类可读和可写的属性元数据。
     *
     * @param readers 属性名到读取成员的映射
     * @param writers 属性名到写入描述的映射
     */
    private record BeanProperties(Map<String, AccessibleObject> readers, Map<String, PropertyWriter> writers) {
    }

    /**
     * 保存属性写入所需的反射成员及类型。
     *
     * @param name    规范的 Bean 属性名，用于应用配置和定位错误
     * @param member  写入方法或字段
     * @param type    含泛型声明的目标类型
     * @param rawType 擦除泛型后的目标类型
     */
    private record PropertyWriter(String name, AccessibleObject member, Type type, Class<?> rawType) {
    }
}
