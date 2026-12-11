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

import io.github.lbkones.pure.collection.ArrayUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.math.NumberUtil;
import io.github.lbkones.pure.text.StrUtil;

import java.io.File;
import java.lang.ref.Reference;
import java.lang.ref.SoftReference;
import java.lang.ref.WeakReference;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Array;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Month;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Calendar;
import java.util.Collection;
import java.util.Currency;
import java.util.Date;
import java.util.Enumeration;
import java.util.GregorianCalendar;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.DoubleAdder;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * 提供基于 JDK 的类型转换、编码转换和数字文本表示。类型转换入口按目标类型、原值的顺序接收参数。
 * 严格入口报告失败，便捷入口和静默入口按约定返回默认值。转换器表不可修改，
 * 转换在调用线程内完成，不持有调用方的值或资源。
 */
public final class Convert {

    private static final VarHandle SHORT_LE = MethodHandles.byteArrayViewVarHandle(short[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle INT_LE = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle LONG_LE = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle INT_BE = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.BIG_ENDIAN);
    private static final VarHandle LONG_BE = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN);
    private static final char[] FULL_WIDTH_ASCII = createFullWidthAscii();

    private static final Map<Class<?>, Class<?>> PRIMITIVE_WRAPPERS = Map.of(
            boolean.class, Boolean.class, char.class, Character.class,
            byte.class, Byte.class, short.class, Short.class, int.class, Integer.class,
            long.class, Long.class, float.class, Float.class, double.class, Double.class,
            void.class, Void.class);

    private static final Map<Class<?>, Class<?>> WRAPPER_PRIMITIVES = Map.of(
            Boolean.class, boolean.class, Character.class, char.class,
            Byte.class, byte.class, Short.class, short.class, Integer.class, int.class,
            Long.class, long.class, Float.class, float.class, Double.class, double.class,
            Void.class, void.class);

    private static final Set<String> TRUE_VALUES = Set.of(
            "true", "yes", "y", "t", "ok", "correct", "success", "on", "1",
            "是", "对", "真", "對", "正确", "开", "开启", "√", "☑");

    private static final DateTimeFormatter SLASH_DATE = DateTimeFormatter.ofPattern("uuuu/M/d")
            .withResolverStyle(ResolverStyle.STRICT);

    private static final Map<Class<?>, Function<String, ?>> TEXT_CONVERTERS = Map.ofEntries(
            Map.entry(URI.class, URI::create),
            Map.entry(URL.class, Convert::toUrl),
            Map.entry(File.class, File::new),
            Map.entry(Path.class, Path::of),
            Map.entry(Charset.class, Charset::forName),
            Map.entry(Currency.class, Currency::getInstance),
            Map.entry(UUID.class, UUID::fromString),
            Map.entry(Locale.class, text -> Locale.forLanguageTag(text.replace('_', '-'))),
            Map.entry(TimeZone.class, TimeZone::getTimeZone),
            Map.entry(ZoneId.class, ZoneId::of),
            Map.entry(MonthDay.class, MonthDay::parse),
            Map.entry(Pattern.class, Pattern::compile),
            Map.entry(Period.class, Period::parse),
            Map.entry(Duration.class, Duration::parse));

    /**
     * 工具类通过静态方法使用。
     */
    private Convert() {
    }

    /**
     * 读取参数化映射声明中的键类型和值类型。
     *
     * @param mapType 映射的声明类型，可为空
     * @return 按键、值顺序排列的类型数组，非参数化映射返回 null
     */
    public static Class<?>[] getMapKeyAndValueType(Type mapType) {
        if (!(mapType instanceof ParameterizedType parameterized)
                || !(parameterized.getRawType() instanceof Class<?> rawType)
                || !Map.class.isAssignableFrom(rawType)) {
            return null;
        }
        Type[] arguments = parameterized.getActualTypeArguments();
        if (arguments.length != 2) {
            return null;
        }
        return new Class<?>[]{getClassFromType(arguments[0]), getClassFromType(arguments[1])};
    }

    /**
     * 读取参数化 Set 声明中的元素类型。
     *
     * @param setType Set 的声明类型，可为空
     * @return 元素类型，非参数化 Set 返回 null
     */
    public static Class<?> getSetType(Type setType) {
        return getElementType(setType, Set.class);
    }

    /**
     * 读取参数化集合声明中的元素类型。
     *
     * @param collectionType 集合的声明类型，可为空
     * @return 元素类型，非参数化集合返回 null
     */
    public static Class<?> getCollectionType(Type collectionType) {
        return getElementType(collectionType, Collection.class);
    }

    /**
     * 从声明类型取得原始类，嵌套参数化类型只取其外层原始类。
     *
     * @param type 具体类、泛型声明或其他反射类型，可为空
     * @return 解析出的类，类型变量、通配符和空值等无法确定具体类时返回 Object.class
     */
    public static Class<?> getClassFromType(Type type) {
        if (type instanceof Class<?> actualClass) {
            return actualClass;
        }
        if (type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> rawType) {
            return rawType;
        }
        return Object.class;
    }

    /**
     * 校验输入是否属于指定的集合类别，并解析其唯一的泛型参数。
     *
     * @param type         待解析的声明类型，可为空
     * @param expectedType 允许的集合类型
     * @return 元素类型，集合类别或泛型参数数量不匹配时返回 null
     */
    private static Class<?> getElementType(Type type, Class<?> expectedType) {
        if (!(type instanceof ParameterizedType parameterized)
                || !(parameterized.getRawType() instanceof Class<?> rawType)
                || !expectedType.isAssignableFrom(rawType)) {
            return null;
        }
        Type[] arguments = parameterized.getActualTypeArguments();
        return arguments.length == 1 ? getClassFromType(arguments[0]) : null;
    }

    /**
     * 将值转换为调用方声明的类，基本类型以包装类的形式返回。
     *
     * @param value      待转换的值，可为空
     * @param targetType 目标类型，为空时直接保留原值
     * @param <T>        目标类型，或调用方在未指定目标时期待的类型
     * @return 转换后的值，输入为空时返回 null
     * @throws IllegalArgumentException 值与目标类型不兼容时抛出
     */
    public static <T> T convert(Class<T> targetType, Object value) {
        return convertWithCheck(targetType, value, null, false);
    }

    /**
     * 转换 Bean 属性或记录组件，显式指定泛型参数的集合与映射会逐项转换。
     *
     * @param value      待转换的值，可为空
     * @param targetType 目标类型，可为泛型声明或具体类，为空时直接保留原值
     * @return 转换后的值，输入为空时返回 null
     * @throws IllegalArgumentException 无法完成转换时抛出
     */
    public static <T> T convert(Type targetType, Object value) {
        return convertWithCheck(targetType, value, null, false);
    }

    /**
     * 按目标声明递归转换单值、数组和带参数的容器。
     *
     * @param value 原值，可为空
     * @param targetType 目标声明，为空时保留原值
     * @return 转换后的值
     */
    private static Object convertValue(Object value, Type targetType) {
        if (value == null) {
            return null;
        }
        if (targetType instanceof Class<?> rawType) {
            return convertClass(value, rawType);
        }
        if (targetType instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> rawType) {
            Type[] arguments = parameterized.getActualTypeArguments();
            if (rawType == Optional.class) {
                Object content = value instanceof Optional<?> optional ? optional.orElse(null) : value;
                return Optional.ofNullable(convertValue(content, arguments[0]));
            }
            if (rawType == WeakReference.class || rawType == SoftReference.class || rawType == AtomicReference.class) {
                return toReference(value, rawType, arguments[0]);
            }
            value = value instanceof Optional<?> optional ? optional.orElse(null) : value;
            if (value == null) {
                return null;
            }
            if (Collection.class.isAssignableFrom(rawType)) {
                Type element = new ConvertTypeBindings(parameterized).resolve(Collection.class.getTypeParameters()[0]);
                return convertCollection(value, rawType, element);
            }
            if (Map.class.isAssignableFrom(rawType)) {
                ConvertTypeBindings bindings = new ConvertTypeBindings(parameterized);
                TypeVariable<?>[] parameters = Map.class.getTypeParameters();
                return convertMap(value, rawType, bindings.resolve(parameters[0]), bindings.resolve(parameters[1]));
            }
            if (rawType.isInstance(value) || !(value instanceof Map<?, ?>)) {
                return convertClass(value, rawType);
            }
            return BeanUtil.convertBean(value, rawType, new ConvertTypeBindings(parameterized)::resolve);
        }
        if (targetType instanceof WildcardType wildcard) {
            Type[] lower = wildcard.getLowerBounds();
            return convertValue(value, lower.length == 0 ? wildcard.getUpperBounds()[0] : lower[0]);
        }
        if (targetType instanceof GenericArrayType array) {
            Type component = array.getGenericComponentType();
            return toArray(value, component, getClassFromType(component));
        }
        if (targetType instanceof TypeReference<?> reference) {
            return convertValue(value, reference.getType());
        }
        if (targetType instanceof TypeVariable<?> variable && variable.getBounds()[0] instanceof Class<?> bound) {
            return convertValue(value, bound);
        }
        return value;
    }

    /**
     * 按目标类选择转换方式，对已经匹配的普通值直接复用实例。
     *
     * @param value 非空源值
     * @param type  目标类，基本类型可直接传入对应的 class
     * @return 转换后的值
     * @throws IllegalArgumentException 值无法转换为目标类时抛出
     */
    private static Object convertClass(Object value, Class<?> type) {
        if (type == Integer.class && value instanceof String text) {
            return parseIntegerText(text.trim(), false);
        }
        Class<?> target = wrapPrimitive(type);
        if (target == Optional.class) {
            return value instanceof Optional<?> optional ? optional : Optional.of(value);
        }
        if (value instanceof Optional<?> optional) {
            value = optional.orElse(null);
            if (value == null) {
                return null;
            }
        }
        if (Collection.class.isAssignableFrom(target)) {
            return convertCollection(value, target, Object.class);
        }
        if (Map.class.isAssignableFrom(target)) {
            return convertMap(value, target, Object.class, Object.class);
        }
        if (target == String.class || target == CharSequence.class) {
            return asText(value);
        }
        if (target.isInstance(value)) {
            return value;
        }
        if (target == AtomicIntegerArray.class) {
            return new AtomicIntegerArray((int[]) toArray(value, int.class, int.class));
        }
        if (target == AtomicLongArray.class) {
            return new AtomicLongArray((long[]) toArray(value, long.class, long.class));
        }
        if (target == WeakReference.class || target == SoftReference.class || target == AtomicReference.class) {
            return toReference(value, target, Object.class);
        }
        if (target == StackTraceElement.class) {
            return toStackTraceElement(asText(value));
        }
        if ((target == DayOfWeek.class || target == Month.class || target == MonthDay.class)
                && (value instanceof TemporalAccessor || value instanceof Date || value instanceof Calendar)) {
            return toDateTime(value, target);
        }
        if (target == Boolean.class || target == AtomicBoolean.class) {
            boolean converted = value instanceof Number number
                    ? number.doubleValue() != 0
                    : TRUE_VALUES.contains(asText(value).trim().toLowerCase(Locale.ROOT));
            return target == Boolean.class ? converted : new AtomicBoolean(converted);
        }
        if (target == Character.class) {
            if (value instanceof Boolean flag) {
                return flag ? '\1' : '\0';
            }
            String text = asText(value);
            return StrUtil.hasNonBlankText(text) ? text.charAt(0) : BeanUtil.primitiveDefault(type);
        }
        if (Number.class.isAssignableFrom(target)) {
            return toNumber(value, target, type.isPrimitive());
        }
        if (target.isEnum()) {
            return toEnum(value, target);
        }
        if (target.isArray()) {
            Class<?> component = target.getComponentType();
            return toArray(value, component, component);
        }
        if (target == Class.class) {
            return classForName(asText(value));
        }
        Function<String, ?> textConverter = TEXT_CONVERTERS.get(target);
        if (textConverter != null) {
            return textConverter.apply(asText(value).trim());
        }
        if (Date.class.isAssignableFrom(target) || target == Calendar.class || target == GregorianCalendar.class
                || TemporalAccessor.class.isAssignableFrom(target)) {
            return toDateTime(value, target);
        }
        return BeanUtil.convertBean(value, target);
    }

    /**
     * 检查转换结果能否赋给目标类型，基本类型按包装类进行检查。
     *
     * @param type  目标类，不能为空
     * @param value 待返回的值，可为空
     * @param <T>   目标类型
     * @return 通过类型检查的值
     */
    @SuppressWarnings("unchecked")
    static <T> T cast(Class<T> type, Object value) {
        return (T) wrapPrimitive(type).cast(value);
    }

    /**
     * 将基本类型替换为其包装类，供值转换和反射参数匹配共用。
     *
     * @param type 非空类型
     * @return 基本类型对应的包装类，引用类型按原样返回
     */
    static Class<?> wrapPrimitive(Class<?> type) {
        return type.isPrimitive() ? PRIMITIVE_WRAPPERS.getOrDefault(type, type) : type;
    }

    /**
     * 获取值的文本表示，数组按元素展示，类型对象使用其声明名称。
     *
     * @param value 非空源值
     * @return 用于字符串转换或解析的文本
     */
    private static String asText(Object value) {
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof byte[] bytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        if (value instanceof char[] chars) {
            return new String(chars);
        }
        if (value instanceof Type type) {
            return type.getTypeName();
        }
        if (value instanceof TimeZone timeZone) {
            return timeZone.getID();
        }
        if (value.getClass().isArray()) {
            String text = Arrays.deepToString(new Object[]{value});
            return text.substring(1, text.length() - 1);
        }
        return value.toString();
    }

    /**
     * 将值转换为目标数值类型，兼容布尔值、枚举序号、数字字符串和小端字节数组。
     * 已经是数字的输入直接采用 JDK 数值转换规则。
     *
     * @param value     非空源值
     * @param target    目标数值包装类
     * @param primitive 目标声明是否为基本类型，空文本在该情况下使用对应的零值
     * @return 转换后的数值，空文本转包装类时返回 null
     * @throws IllegalArgumentException 无法解析数字或目标数值类型不受支持时抛出
     */
    private static Number toNumber(Object value, Class<?> target, boolean primitive) {
        if (value instanceof byte[] bytes) {
            if (target == Byte.class) {
                return bytes[0];
            }
            if (target == Short.class) {
                return bytesToShort(bytes);
            }
            if (target == Integer.class || target == AtomicInteger.class) {
                value = bytesToInt(bytes);
            } else if (target == Float.class) {
                return Float.intBitsToFloat(bytesToInt(bytes));
            } else if (target == Double.class) {
                return Double.longBitsToDouble(bytesToLong(bytes));
            } else {
                value = bytesToLong(bytes);
            }
        }

        Number number;
        if (value instanceof Number existing) {
            number = existing;
        } else if (value instanceof Boolean flag) {
            number = flag ? 1 : 0;
        } else if (value instanceof Enum<?> constant) {
            number = constant.ordinal();
        } else if (value instanceof Date date) {
            number = date.getTime();
        } else if (value instanceof Calendar calendar) {
            number = calendar.getTimeInMillis();
        } else {
            String text = normalizeNumericText(asText(value).trim());
            if (text.isEmpty()) {
                if (!primitive) {
                    return null;
                }
                text = "0";
            }
            if (target == Float.class) {
                return Float.valueOf(text);
            }
            if (target == Double.class) {
                return Double.valueOf(text);
            }
            /*
             * 常见整数字符串走 JDK 解析快路径，不创建 BigDecimal。
             * 小数、科学计数、十六进制和超出 long 的输入保留原有的数值转换规则。
             */
            if (target == Integer.class || target == Long.class) {
                try {
                    if (target == Integer.class) {
                        return Integer.valueOf(text);
                    }
                    return Long.valueOf(text);
                } catch (NumberFormatException ignored) {
                    // 需要进一步辨认其他受支持的数值格式。
                }
            }
            number = NumberUtil.parseDecimal(text);
        }

        if (target == Number.class) {
            return number;
        }
        if (target == Byte.class) {
            return number.byteValue();
        }
        if (target == Short.class) {
            return number.shortValue();
        }
        if (target == Integer.class) {
            return number.intValue();
        }
        if (target == Long.class) {
            return number.longValue();
        }
        if (target == Float.class) {
            return number.floatValue();
        }
        if (target == Double.class) {
            return number.doubleValue();
        }
        if (target == AtomicInteger.class) {
            return new AtomicInteger(number.intValue());
        }
        if (target == AtomicLong.class) {
            return new AtomicLong(number.longValue());
        }
        if (target == LongAdder.class) {
            LongAdder adder = new LongAdder();
            adder.add(number.longValue());
            return adder;
        }
        if (target == DoubleAdder.class) {
            DoubleAdder adder = new DoubleAdder();
            adder.add(number.doubleValue());
            return adder;
        }
        if (target == BigDecimal.class || target == BigInteger.class) {
            BigDecimal decimal = number instanceof BigDecimal existing ? existing : new BigDecimal(number.toString());
            return target == BigDecimal.class ? decimal : decimal.toBigInteger();
        }
        throw new IllegalArgumentException("不支持的数值类型 " + target.getName());
    }

    /**
     * 将值按枚举名称或整数序号转换为枚举常量。
     *
     * @param value  非空枚举名称或整数序号
     * @param target 目标枚举类
     * @return 匹配到的枚举常量
     * @throws IllegalArgumentException 找不到匹配常量时抛出
     */
    private static Object toEnum(Object value, Class<?> target) {
        Object[] constants = target.getEnumConstants();
        if (value instanceof Integer ordinal && ordinal >= 0 && ordinal < constants.length) {
            return constants[ordinal];
        }
        String name = asText(value);
        for (Object constant : constants) {
            if (((Enum<?>) constant).name().equals(name)) {
                return constant;
            }
        }
        throw new IllegalArgumentException("枚举 " + target.getName() + " 中找不到 " + name);
    }

    /**
     * 将数组、容器、逗号分隔的字符串或单值转换为指定元素类型的数组。
     * 基本字符数组取字符串原始字符，字节数组优先解码 Base64 文本。
     *
     * @param value         非空源值
     * @param elementType   目标数组元素的声明类型
     * @param componentType 目标数组的元素类型
     * @return 转换后的数组
     */
    private static Object toArray(Object value, Type elementType, Class<?> componentType) {
        if (value instanceof CharSequence sequence) {
            String text = sequence.toString();
            if (componentType == char.class) {
                return text.toCharArray();
            }
            if (componentType == Character.class) {
                value = text.toCharArray();
            } else if (componentType == byte.class) {
                try {
                    return Base64.getDecoder().decode(text);
                } catch (IllegalArgumentException ignored) {
                    return text.getBytes(Charset.defaultCharset());
                }
            }
        }
        if (componentType == byte.class && value instanceof Number number) {
            return numberToBytes(number);
        }
        if (value.getClass().isArray()) {
            int length = ArrayUtil.length(value);
            Object result = Array.newInstance(componentType, length);
            for (int index = 0; index < length; index++) {
                setArrayElement(result, index, Array.get(value, index), elementType, componentType);
            }
            return result;
        }
        Collection<?> elements;
        if (value instanceof Collection<?> collection) {
            elements = collection;
        } else {
            Collection<Object> collected = new ArrayList<>();
            forEachValue(sequenceValues(value), collected::add);
            elements = collected;
        }
        Object result = Array.newInstance(componentType, elements.size());
        int index = 0;
        for (Object element : elements) {
            setArrayElement(result, index++, element, elementType, componentType);
        }
        return result;
    }

    /**
     * 转换为独立集合，数组、可迭代对象及单值按其顺序收集。
     *
     * @param value       非空源值
     * @param target      目标集合类或接口
     * @param elementType 目标元素的声明类型
     * @return 转换后的集合
     */
    @SuppressWarnings("unchecked")
    private static Collection<Object> convertCollection(Object value, Class<?> target, Type elementType) {
        Collection<Object> result;
        if (target == List.class || target == Collection.class || target == ArrayList.class) {
            result = value instanceof Collection<?> collection ? new ArrayList<>(collection.size()) : new ArrayList<>();
        } else {
            result = (Collection<Object>) BeanUtil.instanceFactory(target).get();
        }
        if (value == null) {
            return result;
        }
        Object source = value instanceof CharSequence sequence ? splitCollectionText(sequence.toString()) : value;
        forEachValue(source, element -> result.add(convertValue(element, elementType)));
        return result;
    }

    /**
     * 转换为独立映射，对 Bean 先读取属性，再分别转换键和值。
     *
     * @param value     非空源值
     * @param target    目标映射类或接口
     * @param keyType   目标键的声明类型
     * @param valueType 目标值的声明类型
     * @return 转换后的映射
     * @throws IllegalArgumentException 无法获取源映射或无法构造目标映射时抛出
     */
    @SuppressWarnings("unchecked")
    private static Map<Object, Object> convertMap(Object value, Class<?> target, Type keyType, Type valueType) {
        Map<?, ?> source = value instanceof Map<?, ?> map ? map : BeanUtil.beanToMap(value);
        if (source.isEmpty() && !(value instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("无法将 " + value.getClass().getName() + " 转换为映射");
        }
        Map<Object, Object> result = (Map<Object, Object>) BeanUtil.instanceFactory(target).get();
        source.forEach((key, entryValue) -> result.put(convertValue(key, keyType), convertValue(entryValue, valueType)));
        return result;
    }

    /**
     * 为容器转换拆分文本值，其他值交由一层遍历逻辑处理。
     *
     * @param value 非空的容器、单值或逗号分隔文本
     * @return 字符串的拆分结果或原值
     */
    private static Object sequenceValues(Object value) {
        return value instanceof CharSequence sequence ? sequence.toString().split(",", -1) : value;
    }

    /**
     * 将已存在的日期类型、毫秒时间戳或日期文本转换为常见 JDK 日期时间类型。
     * 输入不带时区时使用系统默认时区，带时区文本会优先保留其时区信息。
     *
     * @param value  非空源值
     * @param target 支持的 JDK 日期时间目标类型
     * @return 转换后的日期时间
     * @throws IllegalArgumentException 日期格式或目标类型不受支持时抛出
     */
    private static Object toDateTime(Object value, Class<?> target) {
        if (value instanceof CharSequence sequence) {
            String text = sequence.toString().trim().replace(' ', 'T');
            if (text.isEmpty()) {
                return null;
            }
            if (target == LocalTime.class && text.indexOf('T') < 0 && text.indexOf(':') >= 0) {
                return LocalTime.parse(text);
            }
            if (target == OffsetTime.class && text.indexOf('T') < 0) {
                return OffsetTime.parse(text);
            }
        }
        ZonedDateTime dateTime;
        ZoneId zone = ZoneId.systemDefault();
        if (value instanceof ZonedDateTime existing) {
            dateTime = existing;
        } else if (value instanceof OffsetDateTime offset) {
            dateTime = offset.toZonedDateTime();
        } else if (value instanceof LocalDateTime local) {
            dateTime = local.atZone(zone);
        } else if (value instanceof LocalDate local) {
            dateTime = local.atStartOfDay(zone);
        } else if (value instanceof Calendar calendar) {
            dateTime = calendar.toInstant().atZone(calendar.getTimeZone().toZoneId());
        } else if (value instanceof Date date) {
            dateTime = Instant.ofEpochMilli(date.getTime()).atZone(zone);
        } else if (value instanceof Number number) {
            dateTime = Instant.ofEpochMilli(number.longValue()).atZone(zone);
        } else if (value instanceof Instant instant) {
            dateTime = instant.atZone(zone);
        } else {
            dateTime = parseDateTime(asText(value).trim().replace(' ', 'T'), zone);
        }

        if (target == ZonedDateTime.class) {
            return dateTime;
        }
        if (target == LocalDateTime.class) {
            return dateTime.toLocalDateTime();
        }
        if (target == LocalDate.class) {
            return dateTime.toLocalDate();
        }
        if (target == DayOfWeek.class) {
            return dateTime.getDayOfWeek();
        }
        if (target == Month.class) {
            return dateTime.getMonth();
        }
        if (target == MonthDay.class) {
            return MonthDay.from(dateTime);
        }
        if (target == LocalTime.class) {
            return dateTime.toLocalTime();
        }
        if (target == OffsetDateTime.class) {
            return dateTime.toOffsetDateTime();
        }
        if (target == OffsetTime.class) {
            return dateTime.toOffsetDateTime().toOffsetTime();
        }
        if (target == Calendar.class || target == GregorianCalendar.class) {
            return GregorianCalendar.from(dateTime);
        }
        Instant instant = dateTime.toInstant();
        if (target == Instant.class || target == TemporalAccessor.class) {
            return instant;
        }
        if (target == Date.class) {
            return Date.from(instant);
        }
        if (target == java.sql.Date.class) {
            return new java.sql.Date(instant.toEpochMilli());
        }
        if (target == Time.class) {
            return new Time(instant.toEpochMilli());
        }
        if (target == Timestamp.class) {
            return Timestamp.from(instant);
        }
        throw new IllegalArgumentException("不支持的日期时间类型 " + target.getName());
    }

    /**
     * 解析标准日期、日期时间及毫秒时间戳文本。
     *
     * @param text 已清理的日期文本，日期和时间之间使用 T
     * @param zone 无时区文本使用的默认时区
     * @return 解析后的带时区时间
     * @throws IllegalArgumentException 文本无法解析时抛出
     */
    private static ZonedDateTime parseDateTime(String text, ZoneId zone) {
        try {
            if (text.indexOf('T') >= 0) {
                try {
                    return ZonedDateTime.parse(text);
                } catch (DateTimeParseException ignored) {
                    return LocalDateTime.parse(text).atZone(zone);
                }
            }
            if (text.length() == 10 && text.charAt(4) == '-' && text.charAt(7) == '-') {
                return LocalDate.parse(text).atStartOfDay(zone);
            }
            if (text.indexOf('/') >= 0) {
                return LocalDate.parse(text, SLASH_DATE).atStartOfDay(zone);
            }
            if (text.length() == 8 && text.chars().allMatch(Character::isDigit)) {
                return LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(zone);
            }
            return Instant.ofEpochMilli(Long.parseLong(text)).atZone(zone);
        } catch (DateTimeParseException | NumberFormatException exception) {
            throw new IllegalArgumentException("无法解析日期时间 " + text, exception);
        }
    }

    /**
     * 将 URI 文本转换为具备协议的 URL。
     *
     * @param text 已去掉首尾空白的 URL 字符串
     * @return 转换后的 URL
     * @throws IllegalArgumentException URL 格式无效时抛出
     */
    private static URL toUrl(String text) {
        try {
            return URI.create(text).toURL();
        } catch (MalformedURLException exception) {
            throw new IllegalArgumentException("无法解析 URL " + text, exception);
        }
    }

    /**
     * 按目标类严格转换，结果为空时采用默认值。
     *
     * @param type 目标类，可为空
     * @param value 原值，可为空
     * @param defaultValue 未取得结果时的默认值，可为空
     * @param <T> 目标类型
     * @return 转换后的值或默认值
     * @throws IllegalArgumentException 无法转换时抛出
     */
    public static <T> T convert(Class<T> type, Object value, T defaultValue) {
        return convertWithCheck(type, value, defaultValue, false);
    }

    /**
     * 按带泛型参数的目标声明严格转换。
     *
     * @param type 目标声明，可为空
     * @param value 原值，可为空
     * @param defaultValue 未取得结果时的默认值，可为空
     * @param <T> 目标类型
     * @return 转换后的值或默认值
     * @throws IllegalArgumentException 无法转换时抛出
     */
    public static <T> T convert(Type type, Object value, T defaultValue) {
        return convertWithCheck(type, value, defaultValue, false);
    }

    /**
     * 通过泛型类型引用保留集合、数组和映射的元素声明。
     *
     * @param type 非空目标类型引用
     * @param value 原值，可为空
     * @param <T> 目标类型
     * @return 转换后的值
     * @throws IllegalArgumentException 无法转换时抛出
     */
    public static <T> T convert(TypeReference<T> type, Object value) {
        return convert(type.getType(), value);
    }

    /**
     * 按类名加载目标类并严格转换，类加载期间不触发静态初始化。
     *
     * @param className 非空完全限定类名，也可使用基本类型或其数组的名称
     * @param value 原值，可为空
     * @param <T> 目标类型
     * @return 转换后的值
     * @throws IllegalArgumentException 找不到目标类型或无法转换时抛出
     */
    public static <T> T convertByClassName(String className, Object value) {
        return convert((Type) classForName(className), value);
    }

    /**
     * 按目标声明静默转换。
     *
     * @param type 目标声明，可为空
     * @param value 原值，可为空
     * @param <T> 目标类型
     * @return 转换后的值，转换失败时返回 null
     */
    public static <T> T convertQuietly(Type type, Object value) {
        return convertWithCheck(type, value, null, true);
    }

    /**
     * 按目标声明静默转换，并在失败时返回指定的备用值。
     *
     * @param type 目标声明，可为空
     * @param value 原值，可为空
     * @param defaultValue 备用值，可为空
     * @param <T> 目标类型
     * @return 转换后的值或默认值
     */
    public static <T> T convertQuietly(Type type, Object value, T defaultValue) {
        return convertWithCheck(type, value, defaultValue, true);
    }

    /**
     * 执行统一转换。仅在目标为空且提供默认值时，从默认值的运行时类型推断目标。
     *
     * @param type 目标声明，可为空
     * @param value 原值，可为空
     * @param defaultValue 备用值，可为空
     * @param quietly 是否在转换失败时返回默认值
     * @param <T> 目标类型
     * @return 转换后的值或默认值
     * @throws RuntimeException 严格模式下传播转换异常
     */
    @SuppressWarnings("unchecked")
    public static <T> T convertWithCheck(Type type, Object value, T defaultValue, boolean quietly) {
        if (value == null) {
            return defaultValue;
        }
        Type target = type == null && defaultValue != null ? defaultValue.getClass() : type;
        try {
            Object converted = convertValue(value, target);
            return converted == null ? defaultValue : (T) converted;
        } catch (RuntimeException failure) {
            if (quietly) {
                return defaultValue;
            }
            throw failure;
        }
    }

    /**
     * 将输入转换为字符串。按文本形式转换，字节数组以 UTF-8 解码。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的字符串或默认值
     */
    public static String toStr(Object value, String defaultValue) {
        return convertQuietly(String.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为字符串。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的字符串，无有效结果时返回 null
     */
    public static String toStr(Object value) {
        return toStr(value, null);
    }

    /**
     * 将输入转换为字符。读取文本首字符，布尔值对应 0 或 1 的字符码。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的字符或默认值
     */
    public static Character toChar(Object value, Character defaultValue) {
        return convertQuietly(Character.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为字符。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的字符，无有效结果时返回 null
     */
    public static Character toChar(Object value) {
        return toChar(value, null);
    }

    /**
     * 将输入转换为字节。按 JDK 数值窄化规则转换。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的字节或默认值
     */
    public static Byte toByte(Object value, Byte defaultValue) {
        return convertQuietly(Byte.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为字节。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的字节，无有效结果时返回 null
     */
    public static Byte toByte(Object value) {
        return toByte(value, null);
    }

    /**
     * 将输入转换为短整数。按 JDK 数值窄化规则转换。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的短整数或默认值
     */
    public static Short toShort(Object value, Short defaultValue) {
        return convertQuietly(Short.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为短整数。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的短整数，无有效结果时返回 null
     */
    public static Short toShort(Object value) {
        return toShort(value, null);
    }

    /**
     * 将输入转换为数值。已有数值直接复用，数值文本按十进制解释。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的数值或默认值
     */
    public static Number toNumber(Object value, Number defaultValue) {
        return convertQuietly(Number.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为数值。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的数值，无有效结果时返回 null
     */
    public static Number toNumber(Object value) {
        return toNumber(value, null);
    }

    /**
     * 将输入转换为整数。按 JDK 数值窄化规则转换。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的整数或默认值
     */
    public static Integer toInt(Object value, Integer defaultValue) {
        if (value instanceof Integer integer) {
            return integer;
        }
        if (value instanceof String text) {
            Integer integer = parseIntegerText(text.trim(), true);
            return integer == null ? defaultValue : integer;
        }
        return convertQuietly(Integer.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为整数。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的整数，无有效结果时返回 null
     */
    public static Integer toInt(Object value) {
        return toInt(value, null);
    }

    /**
     * 将输入转换为长整数。按 JDK 数值规则转换。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的长整数或默认值
     */
    public static Long toLong(Object value, Long defaultValue) {
        return convertQuietly(Long.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为长整数。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的长整数，无有效结果时返回 null
     */
    public static Long toLong(Object value) {
        return toLong(value, null);
    }

    /**
     * 将输入转换为双精度数。按 JDK 浮点规则转换。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的双精度数或默认值
     */
    public static Double toDouble(Object value, Double defaultValue) {
        return convertQuietly(Double.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为双精度数。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的双精度数，无有效结果时返回 null
     */
    public static Double toDouble(Object value) {
        return toDouble(value, null);
    }

    /**
     * 将输入转换为单精度数。按 JDK 浮点规则转换。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的单精度数或默认值
     */
    public static Float toFloat(Object value, Float defaultValue) {
        return convertQuietly(Float.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为单精度数。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的单精度数，无有效结果时返回 null
     */
    public static Float toFloat(Object value) {
        return toFloat(value, null);
    }

    /**
     * 将输入转换为布尔值。按数字零值或文本布尔标记转换。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的布尔值或默认值
     */
    public static Boolean toBool(Object value, Boolean defaultValue) {
        return convertQuietly(Boolean.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为布尔值。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的布尔值，无有效结果时返回 null
     */
    public static Boolean toBool(Object value) {
        return toBool(value, null);
    }

    /**
     * 将输入转换为大整数。按十进制数值转换，小数部分向零截断。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的大整数或默认值
     */
    public static BigInteger toBigInteger(Object value, BigInteger defaultValue) {
        return convertQuietly(BigInteger.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为大整数。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的大整数，无有效结果时返回 null
     */
    public static BigInteger toBigInteger(Object value) {
        return toBigInteger(value, null);
    }

    /**
     * 将输入转换为十进制数。用十进制形式解释数字，保留文本精度。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的十进制数或默认值
     */
    public static BigDecimal toBigDecimal(Object value, BigDecimal defaultValue) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof String input) {
            String text = input.trim();
            if (text.isEmpty()) {
                return defaultValue;
            }
            try {
                return NumberUtil.parseDecimal(normalizeNumericText(text));
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return convertQuietly(BigDecimal.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为十进制数。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的十进制数，无有效结果时返回 null
     */
    public static BigDecimal toBigDecimal(Object value) {
        return toBigDecimal(value, null);
    }

    /**
     * 将输入转换为日期。接受时间对象、日期文本和 Unix 毫秒时间戳。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的日期或默认值
     */
    public static Date toDate(Object value, Date defaultValue) {
        return convertQuietly(Date.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为日期。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的日期，无有效结果时返回 null
     */
    public static Date toDate(Object value) {
        return toDate(value, null);
    }

    /**
     * 将输入转换为本地日期时间。日期文本可携带时区，无时区输入采用系统默认时区。
     *
     * @param value 待转换的值，可为空
     * @param defaultValue 输入为空或转换失败时的默认值，可为空
     * @return 转换后的本地日期时间或默认值
     */
    public static LocalDateTime toLocalDateTime(Object value, LocalDateTime defaultValue) {
        return convertQuietly(LocalDateTime.class, value, defaultValue);
    }

    /**
     * 将输入静默转换为本地日期时间。
     *
     * @param value 待转换的值，可为空
     * @return 转换后的本地日期时间，无有效结果时返回 null
     */
    public static LocalDateTime toLocalDateTime(Object value) {
        return toLocalDateTime(value, null);
    }

    /**
     * 将输入静默转换为字符串数组。
     *
     * @param value 原数组、容器、可解析的文本或单个值，可为空
     * @return 转换后的数组，无有效结果时返回 null
     */
    public static String[] toStrArray(Object value) {
        return convertQuietly(String[].class, value);
    }

    /**
     * 将输入静默转换为字符数组。
     *
     * @param value 原数组、容器、可解析的文本或单个值，可为空
     * @return 转换后的数组，无有效结果时返回 null
     */
    public static Character[] toCharArray(Object value) {
        return convertQuietly(Character[].class, value);
    }

    /**
     * 将输入静默转换为字节数组。
     *
     * @param value 原数组、容器、可解析的文本或单个值，可为空
     * @return 转换后的数组，无有效结果时返回 null
     */
    public static Byte[] toByteArray(Object value) {
        return convertQuietly(Byte[].class, value);
    }

    /**
     * 将输入静默转换为短整数数组。
     *
     * @param value 原数组、容器、可解析的文本或单个值，可为空
     * @return 转换后的数组，无有效结果时返回 null
     */
    public static Short[] toShortArray(Object value) {
        return convertQuietly(Short[].class, value);
    }

    /**
     * 将输入静默转换为数值数组。
     *
     * @param value 原数组、容器、可解析的文本或单个值，可为空
     * @return 转换后的数组，无有效结果时返回 null
     */
    public static Number[] toNumberArray(Object value) {
        return convertQuietly(Number[].class, value);
    }

    /**
     * 将输入静默转换为整数数组。
     *
     * @param value 原数组、容器、可解析的文本或单个值，可为空
     * @return 转换后的数组，无有效结果时返回 null
     */
    public static Integer[] toIntArray(Object value) {
        return convertQuietly(Integer[].class, value);
    }

    /**
     * 将输入静默转换为长整数数组。
     *
     * @param value 原数组、容器、可解析的文本或单个值，可为空
     * @return 转换后的数组，无有效结果时返回 null
     */
    public static Long[] toLongArray(Object value) {
        return convertQuietly(Long[].class, value);
    }

    /**
     * 将输入静默转换为双精度数数组。
     *
     * @param value 原数组、容器、可解析的文本或单个值，可为空
     * @return 转换后的数组，无有效结果时返回 null
     */
    public static Double[] toDoubleArray(Object value) {
        return convertQuietly(Double[].class, value);
    }

    /**
     * 将输入静默转换为单精度数数组。
     *
     * @param value 原数组、容器、可解析的文本或单个值，可为空
     * @return 转换后的数组，无有效结果时返回 null
     */
    public static Float[] toFloatArray(Object value) {
        return convertQuietly(Float[].class, value);
    }

    /**
     * 将输入静默转换为布尔值数组。
     *
     * @param value 原数组、容器、可解析的文本或单个值，可为空
     * @return 转换后的数组，无有效结果时返回 null
     */
    public static Boolean[] toBooleanArray(Object value) {
        return convertQuietly(Boolean[].class, value);
    }

    /**
     * 将输入静默转换为基本字节数组。
     *
     * @param value 原数组、容器、可解析的文本或单个值，可为空
     * @return 转换后的数组，无有效结果时返回 null
     */
    public static byte[] toPrimitiveByteArray(Object value) {
        return convertQuietly(byte[].class, value);
    }

    /**
     * 转换为 Java 时间线上的瞬时点。
     *
     * @param value 日期、时间戳或日期文本，可为空
     * @return 时间点，无有效结果时返回 null
     */
    public static Instant toInstant(Object value) {
        return toInstantOrDefault(value, null);
    }

    /**
     * 静默转换为 Java 时间线上的瞬时点。
     *
     * @param value 日期、时间戳或日期文本，可为空
     * @param defaultValue 空值或失败时采用的时间点，可为空
     * @return 转换后的时间点或默认值
     */
    public static Instant toInstantOrDefault(Object value, Instant defaultValue) {
        return convertQuietly(Instant.class, value, defaultValue);
    }

    /**
     * 兼容 Hutool 的 Date 返回签名，以毫秒精度返回转换出的时间点。
     *
     * @param value 日期、时间戳或日期文本，可为空
     * @param defaultValue 空值或失败时使用的旧式日期，可为空
     * @return 对应的 Date 或默认值
     */
    public static Date toInstant(Object value, Date defaultValue) {
        Instant instant = toInstant(value);
        return instant == null ? defaultValue : Date.from(instant);
    }

    /**
     * 按名称或整数序号静默转换为枚举。
     *
     * @param enumClass 非空枚举类型
     * @param value 待转换的名称、序号或枚举常量，可为空
     * @param <E> 枚举类型
     * @return 转换后的枚举，找不到匹配时返回 null
     */
    public static <E extends Enum<E>> E toEnum(Class<E> enumClass, Object value) {
        return toEnum(enumClass, value, null);
    }

    /**
     * 按名称或整数序号转换为枚举，并在失败时返回默认值。
     *
     * @param enumClass 非空枚举类型
     * @param value 待转换的名称、序号或枚举常量，可为空
     * @param defaultValue 备用枚举值，可为空
     * @param <E> 枚举类型
     * @return 匹配的枚举或默认值
     */
    public static <E extends Enum<E>> E toEnum(Class<E> enumClass, Object value, E defaultValue) {
        return convertQuietly(Objects.requireNonNull(enumClass, "枚举类型"), value, defaultValue);
    }

    /**
     * 转换为指定集合类型，按目标元素类逐项严格转换。
     *
     * @param collectionType 目标集合类或接口，为空时使用 List
     * @param elementType 元素类型，为空时保留原有元素
     * @param value 原数组、容器、逗号分隔文本或单值，可为空
     * @return 独立结果集合，空输入返回空集合
     * @throws IllegalArgumentException 目标类型不受支持或元素不能转换时抛出
     */
    public static Collection<?> toCollection(Class<?> collectionType, Class<?> elementType, Object value) {
        Class<?> target = collectionType == null ? List.class : collectionType;
        if (!Collection.class.isAssignableFrom(target)) {
            throw new IllegalArgumentException("目标类型需要实现 Collection");
        }
        return convertCollection(value, target, elementType);
    }

    /**
     * 收集输入元素并保留其现有类型。
     *
     * @param value 原数组、容器、逗号分隔文本或单值，可为空
     * @return 独立可修改列表
     */
    public static List<?> toList(Object value) {
        return toList(Object.class, value);
    }

    /**
     * 按指定元素类将输入转换为列表。
     *
     * @param elementType 元素类型，为空时保留原有元素
     * @param value 原数组、容器、逗号分隔文本或单值，可为空
     * @param <T> 目标元素类型
     * @return 独立可修改列表
     */
    @SuppressWarnings("unchecked")
    public static <T> List<T> toList(Class<T> elementType, Object value) {
        return (List<T>) toCollection(List.class, elementType, value);
    }

    /**
     * 按指定元素类转换集合并按出现顺序去重。
     *
     * @param elementType 元素类型，为空时保留原有元素
     * @param value 原数组、容器、逗号分隔文本或单值，可为空
     * @param <T> 目标元素类型
     * @return 独立可修改集合
     */
    @SuppressWarnings("unchecked")
    public static <T> Set<T> toSet(Class<T> elementType, Object value) {
        return (Set<T>) toCollection(Set.class, elementType, value);
    }

    /**
     * 把原映射或 Bean 属性转换为有序映射。
     *
     * @param keyType 目标键类型，为空时保留原类型
     * @param valueType 目标值类型，为空时保留原类型
     * @param value 原映射或 Bean，可为空
     * @param <K> 目标键类型
     * @param <V> 目标值类型
     * @return 独立可修改映射，空输入返回 null
     */
    public static <K, V> Map<K, V> toMap(Class<K> keyType, Class<V> valueType, Object value) {
        return toMap(LinkedHashMap.class, keyType, valueType, value);
    }

    /**
     * 转换为指定映射类型。键转换后重合时由后遍历的值覆盖。
     *
     * @param mapType 目标映射类或接口，为空时使用有序映射
     * @param keyType 目标键类型，为空时保留原类型
     * @param valueType 目标值类型，为空时保留原类型
     * @param value 原映射或 Bean，可为空
     * @param <K> 目标键类型
     * @param <V> 目标值类型
     * @return 独立映射，空输入返回 null
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static <K, V> Map<K, V> toMap(
            Class<? extends Map> mapType, Class<K> keyType, Class<V> valueType, Object value) {
        return value == null ? null : (Map<K, V>) (Map<?, ?>)
                convertMap(value, mapType == null ? LinkedHashMap.class : mapType, keyType, valueType);
    }

    /**
     * 将基本类型映射为包装类。
     *
     * @param type 任意类，可为空
     * @return 对应包装类、原类或 null
     */
    public static Class<?> wrap(Class<?> type) {
        return type == null ? null : wrapPrimitive(type);
    }

    /**
     * 将包装类映射为基本类型。
     *
     * @param type 任意类，可为空
     * @return 对应基本类型、原类或 null
     */
    public static Class<?> unWrap(Class<?> type) {
        return type == null ? null : WRAPPER_PRIMITIVES.getOrDefault(type, type);
    }

    /**
     * 在时间单位间转换，沿用 TimeUnit 的截断与饱和行为。
     *
     * @param duration 原时长，可为负数
     * @param sourceUnit 非空源单位
     * @param targetUnit 非空目标单位
     * @return 换算后的时长
     */
    public static long convertTime(long duration, TimeUnit sourceUnit, TimeUnit targetUnit) {
        return targetUnit.convert(duration, sourceUnit);
    }

    /**
     * 解析基本类型、普通类名及 Java 数组名，由线程上下文加载器负责查找普通类。
     *
     * @param name 非空类名
     * @return 目标类
     */
    private static Class<?> classForName(String name) {
        String text = Objects.requireNonNull(name, "类名").strip();
        int dimensions = 0;
        while (text.endsWith("[]")) {
            dimensions++;
            text = text.substring(0, text.length() - 2);
        }
        Class<?> type = switch (text) {
            case "boolean" -> boolean.class;
            case "char" -> char.class;
            case "byte" -> byte.class;
            case "short" -> short.class;
            case "int" -> int.class;
            case "long" -> long.class;
            case "float" -> float.class;
            case "double" -> double.class;
            case "void" -> void.class;
            default -> loadClass(text);
        };
        return dimensions == 0 ? type : Array.newInstance(type, new int[dimensions]).getClass();
    }

    /**
     * 查找类的声明但不触发静态初始化。
     *
     * @param name 非空目标类名
     * @return 加载得到的类
     * @throws IllegalArgumentException 找不到指定类时抛出
     */
    private static Class<?> loadClass(String name) {
        try {
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            return Class.forName(name, false, loader == null ? Convert.class.getClassLoader() : loader);
        } catch (ClassNotFoundException exception) {
            throw new IllegalArgumentException("找不到类 " + name, exception);
        }
    }

    /**
     * 转换单个数组元素，基本类型的空值采用该类型的默认值。
     *
     * @param array 已分配的目标数组
     * @param index 有效目标下标
     * @param value 原元素，可为空
     * @param elementType 元素转换声明
     * @param componentType 目标数组的运行时组件类
     */
    private static void setArrayElement(Object array, int index, Object value, Type elementType, Class<?> componentType) {
        Object element = convertValue(value, elementType);
        Array.set(array, index, element == null ? BeanUtil.primitiveDefault(componentType) : element);
    }

    /**
     * 展开逗号分隔的容器文本，兼容成对方括号并清理元素首尾空白。
     *
     * @param text 非空原文本
     * @return 用于构造容器的元素数组
     */
    private static String[] splitCollectionText(String text) {
        String content = text.strip();
        if (content.startsWith("[") && content.endsWith("]")) {
            content = content.substring(1, content.length() - 1);
        }
        if (content.isBlank()) {
            return new String[0];
        }
        String[] parts = content.split(",");
        for (int index = 0; index < parts.length; index++) {
            parts[index] = parts[index].strip();
        }
        return parts;
    }

    /**
     * 将可见半角字符转换为对应的全角字符。
     *
     * @param text 原文本，可为空
     * @return 转换后的文本
     */
    public static String toSBC(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        char[] result = text.toCharArray();
        for (int index = 0; index < result.length; index++) {
            char character = result[index];
            if (character < FULL_WIDTH_ASCII.length) {
                result[index] = FULL_WIDTH_ASCII[character];
            }
        }
        return new String(result);
    }

    /**
     * 将可见半角字符和空格转换为全角，跳过明确排除的字符。
     *
     * @param text 原文本，可为空
     * @param excluded 按原字符匹配的排除集合，可为空
     * @return 转换后的文本
     */
    public static String toSBC(String text, Set<Character> excluded) {
        return excluded == null || excluded.isEmpty() ? toSBC(text) : convertWidth(text, excluded, true);
    }

    /**
     * 将全角 ASCII 对应字符和全角空格转换为半角。
     *
     * @param text 原文本，可为空
     * @return 转换后的文本
     */
    public static String toDBC(String text) {
        return toDBC(text, null);
    }

    /**
     * 将全角 ASCII 对应字符和常见不间断空格转换为半角。
     *
     * @param text 原文本，可为空
     * @param excluded 按原字符匹配的排除集合，可为空
     * @return 转换后的文本
     */
    public static String toDBC(String text, Set<Character> excluded) {
        return convertWidth(text, excluded, false);
    }

    /**
     * 按指定字符集编码文本，并返回小写十六进制表示。
     *
     * @param text 原文本，可为空
     * @param charset 编码字符集，为空时使用 UTF-8
     * @return 编码后的文本，空引用返回 null
     */
    public static String toHex(String text, Charset charset) {
        return text == null ? null : toHex(text.getBytes(charset == null ? StandardCharsets.UTF_8 : charset));
    }

    /**
     * 将字节以小写十六进制表示。
     *
     * @param bytes 原始字节，可为空
     * @return 十六进制文本，空引用返回 null
     */
    public static String toHex(byte[] bytes) {
        return bytes == null ? null : HexFormat.of().formatHex(bytes);
    }

    /**
     * 将十六进制文本解码，忽略其中的空白字符。
     *
     * @param hex 非空十六进制文本，单数位的文本在首位补零
     * @return 解码后的字节，空字符串返回 null
     * @throws IllegalArgumentException 文本含无效字符时抛出
     */
    public static byte[] hexToBytes(String hex) {
        Objects.requireNonNull(hex, "十六进制文本");
        if (hex.isEmpty()) {
            return null;
        }
        StringBuilder compact = null;
        for (int index = 0; index < hex.length(); index++) {
            char character = hex.charAt(index);
            if (Character.isWhitespace(character) || Character.isSpaceChar(character)) {
                if (compact == null) {
                    compact = new StringBuilder(hex.length()).append(hex, 0, index);
                }
            } else if (compact != null) {
                compact.append(character);
            }
        }
        CharSequence digits = compact == null ? hex : compact;
        if (digits.isEmpty()) {
            return new byte[0];
        }
        return HexFormat.of().parseHex((digits.length() & 1) == 0 ? digits : "0" + digits);
    }

    /**
     * 将十六进制字节以指定字符集解释为文本。
     *
     * @param hex 十六进制文本，可为空
     * @param charset 解码字符集，为空时使用 UTF-8
     * @return 解码后的文本
     */
    public static String hexToStr(String hex, Charset charset) {
        if (hex == null || hex.isEmpty()) {
            return hex;
        }
        return new String(hexToBytes(hex), charset == null ? StandardCharsets.UTF_8 : charset);
    }

    /**
     * 将不可打印的 ASCII 和非 ASCII 字符转换为四位 UTF-16 转义，代理对按两个代码单元表示。
     *
     * @param text 原文本，可为空
     * @return 转义后的文本
     */
    public static String strToUnicode(String text) {
        if (text == null) {
            return null;
        }
        StringBuilder result = null;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character < ' ' || character > '~') {
                if (result == null) {
                    result = new StringBuilder(text.length() + 16).append(text, 0, index);
                }
                result.append('\\').append('u').append(HexFormat.of().toHexDigits(character));
            } else if (result != null) {
                result.append(character);
            }
        }
        return result == null ? text : result.toString();
    }

    /**
     * 还原四位 UTF-16 转义，保留格式不完整或包含无效字符的部分。
     *
     * @param text 带转义的原文本，可为空
     * @return 解码后的文本
     */
    public static String unicodeToStr(String text) {
        if (text == null || text.indexOf('\\') < 0) {
            return text;
        }
        StringBuilder result = new StringBuilder(text.length());
        int index = 0;
        while (index < text.length()) {
            char current = text.charAt(index);
            if (current == '\\' && index + 5 < text.length()
                    && (text.charAt(index + 1) == 'u' || text.charAt(index + 1) == 'U')) {
                int code = 0;
                int end = index + 6;
                int digitAt = index + 2;
                for (; digitAt < end; digitAt++) {
                    char digit = text.charAt(digitAt);
                    if (!HexFormat.isHexDigit(digit)) {
                        break;
                    }
                    code = (code << 4) | HexFormat.fromHexDigit(digit);
                }
                if (digitAt == end) {
                    result.append((char) code);
                    index = end;
                    continue;
                }
            }
            result.append(current);
            index++;
        }
        return result.toString();
    }

    /**
     * 使用源字符集取得字节，再按目标字符集重新解释这些字节。
     *
     * @param text 原文本，可为空
     * @param sourceCharset 源字符集名称
     * @param targetCharset 目标字符集名称
     * @return 重新解码的文本，任一参数为空白时返回原文本
     */
    public static String convertCharset(String text, String sourceCharset, String targetCharset) {
        if (StrUtil.isBlank(text) || StrUtil.isBlank(sourceCharset) || StrUtil.isBlank(targetCharset)) {
            return text;
        }
        Charset source = Charset.forName(sourceCharset);
        Charset target = Charset.forName(targetCharset);
        return source.equals(target) ? text : new String(text.getBytes(source), target);
    }

    /**
     * 在独立的字符数组中完成宽度转换，仅遍历文本一次。
     *
     * @param text 原文本，可为空
     * @param excluded 需要保留的原字符集合，可为空
     * @param fullWidth 是否转全角
     * @return 转换后的文本
     */
    private static String convertWidth(String text, Set<Character> excluded, boolean fullWidth) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        char[] result = text.toCharArray();
        for (int index = 0; index < result.length; index++) {
            char character = result[index];
            if (excluded != null && excluded.contains(character)) {
                continue;
            }
            if (fullWidth && character >= ' ' && character <= '~') {
                result[index] = character == ' ' ? 0x3000 : (char) (character + 0xfee0);
            } else if (!fullWidth && character >= 0xff01 && character <= 0xff5e) {
                result[index] = (char) (character - 0xfee0);
            } else if (!fullWidth && (character == 0x3000 || character == 0x00a0
                    || character == 0x2007 || character == 0x202f)) {
                result[index] = ' ';
            }
        }
        return new String(result);
    }

    /**
     * 预计算常用 ASCII 字符的全角映射，保留非打印控制字符。
     *
     * @return 按 ASCII 码索引的私有映射
     */
    private static char[] createFullWidthAscii() {
        char[] mapping = new char[128];
        for (int index = 0; index < mapping.length; index++) {
            mapping[index] = index >= '!' && index <= '~' ? (char) (index + 0xfee0) : (char) index;
        }
        mapping[' '] = 0x3000;
        return mapping;
    }

    /**
     * 保留 int 的低 8 位并解释为有符号字节。
     *
     * @param value 原整数
     * @return 低 8 位对应的字节
     */
    public static byte intToByte(int value) {
        return (byte) value;
    }

    /**
     * 将字节解释为无符号整数。
     *
     * @param value 原字节
     * @return 范围为 0 到 255 的整数
     */
    public static int byteToUnsignedInt(byte value) {
        return Byte.toUnsignedInt(value);
    }

    /**
     * 从起始位置按小端序读取一个短整数。
     *
     * @param bytes 非空字节数组，至少包含 Short.BYTES 个字节
     * @return 解码后的值
     * @throws IndexOutOfBoundsException 输入不足一个数值宽度时抛出
     */
    public static short bytesToShort(byte[] bytes) {
        return (short) SHORT_LE.get(bytes, 0);
    }

    /**
     * 以小端序编码一个短整数。
     *
     * @param value 原始数值
     * @return 新分配的固定宽度数组
     */
    public static byte[] shortToBytes(short value) {
        byte[] bytes = new byte[Short.BYTES];
        SHORT_LE.set(bytes, 0, value);
        return bytes;
    }

    /**
     * 从起始位置按小端序读取一个整数。
     *
     * @param bytes 非空字节数组，至少包含 Integer.BYTES 个字节
     * @return 解码后的值
     * @throws IndexOutOfBoundsException 输入不足一个数值宽度时抛出
     */
    public static int bytesToInt(byte[] bytes) {
        return (int) INT_LE.get(bytes, 0);
    }

    /**
     * 以小端序编码一个整数。
     *
     * @param value 原始数值
     * @return 新分配的固定宽度数组
     */
    public static byte[] intToBytes(int value) {
        byte[] bytes = new byte[Integer.BYTES];
        INT_LE.set(bytes, 0, value);
        return bytes;
    }

    /**
     * 按指定端序序列化一个整数。
     *
     * @param value 原始整数
     * @param order 非空端序
     * @return 新的四字节数组
     */
    public static byte[] intToBytes(int value, ByteOrder order) {
        if (Objects.requireNonNull(order, "字节序") == ByteOrder.LITTLE_ENDIAN) {
            return intToBytes(value);
        }
        byte[] result = new byte[Integer.BYTES];
        INT_BE.set(result, 0, value);
        return result;
    }

    /**
     * 从起始位置按小端序读取一个长整数。
     *
     * @param bytes 非空字节数组，至少包含 Long.BYTES 个字节
     * @return 解码后的值
     * @throws IndexOutOfBoundsException 输入不足一个数值宽度时抛出
     */
    public static long bytesToLong(byte[] bytes) {
        return (long) LONG_LE.get(bytes, 0);
    }

    /**
     * 以小端序编码一个长整数。
     *
     * @param value 原始数值
     * @return 新分配的固定宽度数组
     */
    public static byte[] longToBytes(long value) {
        byte[] bytes = new byte[Long.BYTES];
        LONG_LE.set(bytes, 0, value);
        return bytes;
    }

    /**
     * 按指定端序序列化一个长整数。
     *
     * @param value 原始长整数
     * @param order 非空端序
     * @return 新的八字节数组
     */
    public static byte[] longToBytes(long value, ByteOrder order) {
        if (Objects.requireNonNull(order, "字节序") == ByteOrder.LITTLE_ENDIAN) {
            return longToBytes(value);
        }
        byte[] result = new byte[Long.BYTES];
        LONG_BE.set(result, 0, value);
        return result;
    }

    /**
     * 按包装类宽度编码小端数值，其他数值类型使用双精度浮点表示。
     *
     * @param value 非空原数值
     * @return 新字节数组
     */
    private static byte[] numberToBytes(Number value) {
        if (value instanceof Byte) {
            return new byte[]{value.byteValue()};
        }
        if (value instanceof Short) {
            return shortToBytes(value.shortValue());
        }
        if (value instanceof Integer) {
            return intToBytes(value.intValue());
        }
        if (value instanceof Long) {
            return longToBytes(value.longValue());
        }
        if (value instanceof Float) {
            return intToBytes(Float.floatToIntBits(value.floatValue()));
        }
        return longToBytes(Double.doubleToLongBits(value.doubleValue()));
    }

    /**
     * 将数字以英文字母表示，含分币部分。
     *
     * @param value 数值，可为空
     * @return 英文金额读法，空值返回空字符串
     */
    public static String numberToWord(Number value) {
        return ConvertNumberText.english(value);
    }

    /**
     * 以 k 和 w 缩写较大的正数，小于一千的值按整数显示。
     *
     * @param value 非空数值
     * @return 精简的数字文本
     */
    public static String numberToSimple(Number value) {
        return ConvertNumberText.compact(value);
    }

    /**
     * 将十进制数转换为中文数字文本，小数部分精确到两位。
     *
     * @param value 有限数值
     * @param financialDigits 是否采用中文财务大写数字
     * @return 中文数值文本
     */
    public static String numberToChinese(double value, boolean financialDigits) {
        return ConvertNumberText.chinese(BigDecimal.valueOf(value), financialDigits, false);
    }

    /**
     * 解析中文整数，支持普通数字和财务大写数字。
     *
     * @param text 非空中文整数文本
     * @return 转换后的 int
     */
    public static int chineseToNumber(String text) {
        return ConvertNumberText.parseInteger(text).intValueExact();
    }

    /**
     * 将数值转换为财务大写人民币金额。
     *
     * @param value 数值，可为空，空值按零处理
     * @return 以元、角、分表示的中文金额
     */
    public static String digitToChinese(Number value) {
        return ConvertNumberText.chinese(NumberUtil.toBigDecimal(value), true, true);
    }

    /**
     * 解析以元、角、分表示的中文金额。
     *
     * @param text 金额文本，可为空
     * @return 以元为单位的金额，空白输入返回 null
     */
    public static BigDecimal chineseMoneyToNumber(String text) {
        return ConvertNumberText.parseMoney(text);
    }

    /**
     * 按一层容器结构读取元素，单次迭代源会被消耗。
     *
     * @param value 可为空的单值、容器或迭代源
     * @param consumer 非空元素处理器
     */
    private static void forEachValue(Object value, Consumer<Object> consumer) {
        if (value instanceof Iterator<?> iterator) {
            iterator.forEachRemaining(consumer);
        } else if (value instanceof Enumeration<?> enumeration) {
            while (enumeration.hasMoreElements()) {
                consumer.accept(enumeration.nextElement());
            }
        } else {
            ListTs.loop(value, consumer);
        }
    }

    /**
     * 读取源引用内容并按声明类型转换，生成指定的 JDK 引用对象。
     *
     * @param value 非空原值或 JDK 引用
     * @param target 已知的原子、弱或软引用类
     * @param contentType 引用内容的目标声明
     * @return 新创建的引用
     */
    private static Object toReference(Object value, Class<?> target, Type contentType) {
        Object content = value;
        if (value instanceof Reference<?> reference) {
            content = reference.get();
        } else if (value instanceof AtomicReference<?> reference) {
            content = reference.get();
        }
        Object converted = convertValue(content, contentType);
        if (target == WeakReference.class) {
            return new WeakReference<>(converted);
        }
        if (target == SoftReference.class) {
            return new SoftReference<>(converted);
        }
        return new AtomicReference<>(converted);
    }

    /**
     * 解析 JDK 栈帧文本中的类名、方法名、源文件与行号。
     *
     * @param value 非空栈帧文本，可含 at 前缀、模块名和调用位置
     * @return 解析出的栈帧
     * @throws IllegalArgumentException 栈帧格式不完整时抛出
     */
    private static StackTraceElement toStackTraceElement(String value) {
        String text = value.strip();
        if (text.startsWith("at ")) {
            text = text.substring(3);
        }
        int open = text.indexOf('(');
        int close = text.lastIndexOf(')');
        int methodStart = text.lastIndexOf('.', open);
        int classStart = text.lastIndexOf('/', methodStart) + 1;
        if (open < 0 || close != text.length() - 1 || methodStart <= classStart || methodStart + 1 == open) {
            throw new IllegalArgumentException("无效栈帧 " + value);
        }
        String className = text.substring(classStart, methodStart);
        String method = text.substring(methodStart + 1, open);
        String location = text.substring(open + 1, close);
        if (location.equals("Native Method")) {
            return new StackTraceElement(className, method, null, -2);
        }
        if (location.equals("Unknown Source")) {
            return new StackTraceElement(className, method, null, -1);
        }
        int separator = location.lastIndexOf(':');
        return separator < 0 ? new StackTraceElement(className, method, location, -1)
                : new StackTraceElement(className, method, location.substring(0, separator),
                        Integer.parseInt(location, separator + 1, location.length(), 10));
    }

    /**
     * 校验十进制千位分隔符，去掉正确放置的逗号。普通数字直接返回原文本。
     *
     * @param text 已清理首尾空白的数字文本
     * @return 没有分隔符的数值文本
     * @throws NumberFormatException 千位分隔格式不合法时抛出
     */
    private static String normalizeNumericText(String text) {
        int comma = text.indexOf(',');
        if (comma < 0) {
            return text;
        }
        int start = text.charAt(0) == '+' || text.charAt(0) == '-' ? 1 : 0;
        if (comma <= start || comma - start > 3) {
            throw new NumberFormatException("千位分隔不合法 " + text);
        }
        for (int index = start; index < comma; index++) {
            if (!Character.isDigit(text.charAt(index))) {
                throw new NumberFormatException("千位分隔不合法 " + text);
            }
        }
        int index = comma;
        do {
            for (int digit = 1; digit <= 3; digit++) {
                if (index + digit >= text.length() || !Character.isDigit(text.charAt(index + digit))) {
                    throw new NumberFormatException("千位分隔不合法 " + text);
                }
            }
            index += 4;
        } while (index < text.length() && text.charAt(index) == ',');
        if (index < text.length() && (Character.isDigit(text.charAt(index)) || text.indexOf(',', index) >= 0)) {
            throw new NumberFormatException("千位分隔不合法 " + text);
        }
        return text.replace(",", "");
    }

    /**
     * 直接解析常见的 ASCII 整数，以同一入口处理十六进制、小数和科学计数格式。
     *
     * @param text 已移除首尾空白的整数文本
     * @param quiet 解析失败时是否返回 null
     * @return 按 int 范围窄化后的数值，空字符串返回 null
     * @throws NumberFormatException 严格模式下文本无法解析时抛出
     */
    private static Integer parseIntegerText(String text, boolean quiet) {
        int length = text.length();
        if (length == 0) {
            return null;
        }
        char first = text.charAt(0);
        int start = first == '-' || first == '+' ? 1 : 0;
        if (length > start && length - start <= 9) {
            int value = 0;
            int index = start;
            for (; index < length; index++) {
                int digit = text.charAt(index) - '0';
                if (digit < 0 || digit > 9) {
                    break;
                }
                value = value * 10 + digit;
            }
            if (index == length) {
                return first == '-' ? -value : value;
            }
        }
        if (quiet && !Character.isDigit(first) && first != '+' && first != '-' && first != '#' && first != '.') {
            return null;
        }
        try {
            return NumberUtil.parseDecimal(normalizeNumericText(text)).intValue();
        } catch (NumberFormatException failure) {
            if (quiet) {
                return null;
            }
            throw failure;
        }
    }
}
