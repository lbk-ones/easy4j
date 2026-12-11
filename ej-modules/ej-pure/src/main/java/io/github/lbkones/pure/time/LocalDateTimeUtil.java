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
package io.github.lbkones.pure.time;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.chrono.ChronoLocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalQueries;
import java.time.temporal.TemporalUnit;
import java.time.temporal.WeekFields;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * 提供 Java 时间类型的转换、格式化和区间计算。格式器可以在线程间复用，模式缓存限制为 64 个条目。
 */
public final class LocalDateTimeUtil {
    static final DateTimeFormatter DATE = DateTimeFormatter.ISO_LOCAL_DATE;
    static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final AtomicReferenceArray<PatternFormat> FORMATS = new AtomicReferenceArray<>(64);

    /**
     * 保存缓存槽中实际的模式和格式器，读写线程共享不可变条目。
     *
     * @param pattern 格式模式
     * @param formatter 已编译的格式器
     */
    private record PatternFormat(String pattern, DateTimeFormatter formatter) {
    }

    /**
     * 通过静态方法使用日期时间工具。
     *
     */
    private LocalDateTimeUtil() {

    }

    /**
     * 按动态读取的系统时区获取当前日期时间。
     *
     * @return 当前本地日期时间
     */
    public static LocalDateTime now() {
        return LocalDateTime.now();
    }

    /**
     * 按指定时区解释时间点。
     *
     * @param instant 非空时间点
     * @param zone 非空目标时区
     * @return 对应的本地日期时间
     */
    public static LocalDateTime of(Instant instant, ZoneId zone) {
        return LocalDateTime.ofInstant(instant, zone);
    }

    /**
     * 按系统时区解释 Unix 毫秒时间戳。
     *
     * @param epochMilli 距 Unix 纪元的毫秒数
     * @return 对应的本地日期时间
     */
    public static LocalDateTime of(long epochMilli) {
        return of(Instant.ofEpochMilli(epochMilli), ZoneId.systemDefault());
    }

    /**
     * 按系统时区将传统日期转换为本地日期时间。
     *
     * @param date 非空传统日期
     * @return 对应的本地日期时间
     */
    public static LocalDateTime of(Date date) {
        return of(date.getTime());
    }

    /**
     * 解析 ISO 本地日期时间或以空格分隔的常见日期时间。
     *
     * @param text 非空 ISO 日期时间文本
     * @return 解析结果
     */
    public static LocalDateTime parse(CharSequence text) {
        return text.length() > 10 && text.charAt(10) == ' '
                ? LocalDateTime.parse(text, DATE_TIME) : LocalDateTime.parse(text);
    }

    /**
     * 解析 ISO 本地日期。
     *
     * @param text 非空 ISO 日期文本
     * @return 解析结果
     */
    public static LocalDate parseDate(CharSequence text) {
        return LocalDate.parse(text);
    }

    /**
     * 按指定模式解析日期时间，只有日期时使用当天零时。
     *
     * @param text 非空文本
     * @param pattern 非空 JDK 日期模式
     * @return 解析结果
     */
    public static LocalDateTime parse(CharSequence text, String pattern) {
        return parse(text, formatter(pattern));
    }

    /**
     * 按指定模式解析本地日期。
     *
     * @param text 非空日期文本
     * @param pattern 非空 JDK 日期模式
     * @return 解析结果
     */
    public static LocalDate parseDate(CharSequence text, String pattern) {
        return LocalDate.parse(text, formatter(pattern));
    }

    /**
     * 按指定模式格式化日期或日期时间。
     *
     * @param time 非空时间对象
     * @param pattern 非空 JDK 日期模式
     * @return 格式化后的文本
     */
    public static String format(TemporalAccessor time, String pattern) {
        return formatter(pattern).format(time);
    }

    /**
     * 获取本地日期时间在指定时区的 UTC 偏移，夏令时重叠时按 JDK 规则选用较早偏移。
     *
     * @param time 非空本地日期时间
     * @param zone 非空时区
     * @return 偏移量
     */
    public static ZoneOffset getOffset(LocalDateTime time, ZoneId zone) {
        return time.atZone(zone).getOffset();
    }

    /**
     * 按指定单位移动本地日期时间。
     *
     * @param time 非空原时间
     * @param amount 增量，可为负
     * @param unit 非空时间单位
     * @return 移动后的日期时间
     */
    public static LocalDateTime offset(LocalDateTime time, long amount, ChronoUnit unit) {
        return time.plus(amount, unit);
    }

    /**
     * 按本地时间计算持续时间，不引入时区换算。
     *
     * @param start 非空起点
     * @param end 非空终点
     * @return 有符号的持续时间
     */
    public static Duration between(LocalDateTime start, LocalDateTime end) {
        return Duration.between(start, end);
    }

    /**
     * 取本地日期的起点。
     *
     * @param time 非空本地时间
     * @return 当天零时
     */
    public static LocalDateTime beginOfDay(LocalDateTime time) {
        return time.toLocalDate().atStartOfDay();
    }

    /**
     * 取本地日期的终点。
     *
     * @param time 非空本地时间
     * @return 当天最后一纳秒
     */
    public static LocalDateTime endOfDay(LocalDateTime time) {
        return time.toLocalDate().atTime(LocalTime.MAX);
    }


    /**
     * 按系统时区将时间点转换成本地日期时间。
     *
     * @param instant 非空时间点
     * @return 本地日期时间
     */
    public static LocalDateTime of(Instant instant) {
        return of(instant, ZoneId.systemDefault());
    }

    /**
     * 按 UTC 解释时间点。
     *
     * @param instant 非空时间点
     * @return UTC 对应的日期时间
     */
    public static LocalDateTime ofUTC(Instant instant) {
        return of(instant, ZoneOffset.UTC);
    }

    /**
     * 提取带时区时间的本地部分。
     *
     * @param time 非空带时区时间
     * @return 该时区中的本地日期时间
     */
    public static LocalDateTime of(ZonedDateTime time) {
        return time.toLocalDateTime();
    }

    /**
     * 按给定时区解释 Unix 毫秒时间戳。
     *
     * @param epochMilli Unix 毫秒时间戳
     * @param zone 非空时区
     * @return 对应的本地日期时间
     */
    public static LocalDateTime of(long epochMilli, ZoneId zone) {
        return of(Instant.ofEpochMilli(epochMilli), zone);
    }

    /**
     * 按 UTC 解释 Unix 毫秒时间戳。
     *
     * @param epochMilli Unix 毫秒时间戳
     * @return UTC 对应的日期时间
     */
    public static LocalDateTime ofUTC(long epochMilli) {
        return of(epochMilli, ZoneOffset.UTC);
    }

    /**
     * 从可读取的时间对象中提取本地日期时间。瞬时时间点使用系统时区，只有日期时使用当天零时。
     *
     * @param time 非空时间对象，须含日期或时间点
     * @return 本地日期时间
     */
    public static LocalDateTime of(TemporalAccessor time) {
        if (time.isSupported(ChronoField.EPOCH_DAY)) {
            LocalDate day = LocalDate.from(time);
            LocalTime localTime = time.query(TemporalQueries.localTime());
            return localTime == null ? day.atStartOfDay() : day.atTime(localTime);
        }
        return of(Instant.from(time));
    }

    /**
     * 取时间对象表示的本地日期。
     *
     * @param time 非空时间对象，须含日期或时间点
     * @return 对应的本地日期
     */
    public static LocalDate ofDate(TemporalAccessor time) {
        return of(time).toLocalDate();
    }

    /**
     * 使用给定格式器解析本地日期时间。
     *
     * @param text 非空日期文本
     * @param format 非空格式器，只有日期时使用当天零时
     * @return 解析结果
     */
    public static LocalDateTime parse(CharSequence text, DateTimeFormatter format) {
        TemporalAccessor parsed = format.parseBest(text, LocalDateTime::from, LocalDate::from);
        return parsed instanceof LocalDateTime dateTime ? dateTime : ((LocalDate) parsed).atStartOfDay();
    }

    /**
     * 按给定格式器解析本地日期。
     *
     * @param text 非空日期文本
     * @param format 非空格式器
     * @return 解析结果
     */
    public static LocalDate parseDate(CharSequence text, DateTimeFormatter format) {
        return LocalDate.parse(text, format);
    }

    /**
     * 用给定格式器输出日期或时间文本。
     *
     * @param time 非空时间对象
     * @param format 非空格式器
     * @return 格式化文本
     */
    public static String format(TemporalAccessor time, DateTimeFormatter format) {
        return format.format(time);
    }

    /**
     * 输出精确到秒的常用日期时间格式。
     *
     * @param time 非空日期时间
     * @return 年、月、日与时、分、秒组成的文本
     */
    public static String formatNormal(LocalDateTime time) {
        return DATE_TIME.format(time);
    }

    /**
     * 输出 ISO 本地日期格式。
     *
     * @param date 非空日期
     * @return 年、月、日组成的文本
     */
    public static String formatNormal(LocalDate date) {
        return DATE.format(date);
    }

    /**
     * 按通用时间单位移动日期时间。
     *
     * @param time 非空起点
     * @param amount 位移量，可为负
     * @param unit 该时间类型支持的非空单位
     * @return 移动后的本地日期时间
     */
    public static LocalDateTime offset(LocalDateTime time, long amount, TemporalUnit unit) {
        return time.plus(amount, unit);
    }

    /**
     * 按单位计算完整的本地日期时间差。
     *
     * @param start 非空起点
     * @param end 非空终点
     * @param unit 非空差值单位
     * @return 有符号的时间差
     */
    public static long between(LocalDateTime start, LocalDateTime end, ChronoUnit unit) {
        return unit.between(start, end);
    }

    /**
     * 按日历年、月、日计算日期之间的间隔。
     *
     * @param start 非空起点
     * @param end 非空终点
     * @return 有符号的日历间隔
     */
    public static Period betweenPeriod(LocalDate start, LocalDate end) {
        return Period.between(start, end);
    }

    /**
     * 取得本地日期的零时。
     *
     * @param date 非空日期
     * @return 当天的起点
     */
    public static LocalDateTime beginOfDay(LocalDate date) {
        return date.atStartOfDay();
    }

    /**
     * 取得本地日期最后一纳秒。
     *
     * @param date 非空日期
     * @return 当天的终点
     */
    public static LocalDateTime endOfDay(LocalDate date) {
        return endOfDay(date, false);
    }

    /**
     * 取得本地日期时间当天的结束时间。
     *
     * @param time 非空本地时间
     * @param truncateMillis 为 true 时清除亚秒部分
     * @return 当天终点
     */
    public static LocalDateTime endOfDay(LocalDateTime time, boolean truncateMillis) {
        return endOfDay(time.toLocalDate(), truncateMillis);
    }

    /**
     * 取得日期的结束时间，可按整秒精度返回。
     *
     * @param date 非空日期
     * @param truncateMillis 为 true 时清除亚秒部分
     * @return 当天终点
     */
    public static LocalDateTime endOfDay(LocalDate date, boolean truncateMillis) {
        return date.atTime(truncateMillis ? LocalTime.of(23, 59, 59) : LocalTime.MAX);
    }

    /**
     * 转换为 Unix 毫秒时间戳，本地时间按系统时区解释。
     *
     * @param time 非空时间对象，须含日期或时间点
     * @return Unix 毫秒时间戳
     */
    public static long toEpochMilli(TemporalAccessor time) {
        return toEpochMilli(time, ZoneId.systemDefault());
    }

    /**
     * 转换为 Unix 毫秒时间戳。已经包含瞬时语义的时间保留原时间点。
     *
     * @param time 非空时间对象，须含日期或时间点
     * @param zone 非空时区，用于本地时间
     * @return Unix 毫秒时间戳
     */
    public static long toEpochMilli(TemporalAccessor time, ZoneId zone) {
        return time.isSupported(ChronoField.INSTANT_SECONDS)
                ? Instant.from(time).toEpochMilli() : of(time).atZone(zone).toInstant().toEpochMilli();
    }

    /**
     * 判断日期是否为周六或周日。
     *
     * @param date 非空日期
     * @return 日期为周末时返回 true
     */
    public static boolean isWeekend(LocalDate date) {
        return dayOfWeek(date).getValue() >= DayOfWeek.SATURDAY.getValue();
    }

    /**
     * 判断本地日期时间是否落在周末。
     *
     * @param time 非空本地时间
     * @return 时间落在周末时返回 true
     */
    public static boolean isWeekend(LocalDateTime time) {
        return isWeekend(time.toLocalDate());
    }

    /**
     * 读取星期，按 ISO 定义以周一为一。
     *
     * @param date 非空日期
     * @return JDK 星期枚举
     */
    public static DayOfWeek dayOfWeek(LocalDate date) {
        return date.getDayOfWeek();
    }

    /**
     * 读取 ISO 周序号，按周一开周且首周至少四天。
     *
     * @param time 包含日期的非空时间对象
     * @return 该周在所属周年中的序号
     */
    public static int weekOfYear(TemporalAccessor time) {
        return ofDate(time).get(WeekFields.ISO.weekOfWeekBasedYear());
    }

    /**
     * 判断两个日期是否相同。
     *
     * @param first 非空第一个日期
     * @param second 非空第二个日期
     * @return 日期相同时返回 true
     */
    public static boolean isSameDay(LocalDate first, LocalDate second) {
        return first.isEqual(second);
    }

    /**
     * 忽略时分秒后判断两个本地日期时间是否同一天。
     *
     * @param first 非空第一个时间
     * @param second 非空第二个时间
     * @return 日期相同时返回 true
     */
    public static boolean isSameDay(LocalDateTime first, LocalDateTime second) {
        return isSameDay(first.toLocalDate(), second.toLocalDate());
    }

    /**
     * 检查时间是否落在闭区间内。
     *
     * @param time 非空待检查时间
     * @param start 非空区间起点
     * @param end 非空区间终点，不早于起点
     * @return 包含起止点时的区间判断结果
     */
    public static boolean isIn(ChronoLocalDateTime<?> time, ChronoLocalDateTime<?> start, ChronoLocalDateTime<?> end) {
        return isIn(time, start, end, true, true);
    }

    /**
     * 按端点包含规则检查本地时间是否在区间内。
     *
     * @param time 非空待检查时间
     * @param start 非空区间起点
     * @param end 非空区间终点，不早于起点
     * @param includeStart 是否包含起点
     * @param includeEnd 是否包含终点
     * @return 时间在区间内时返回 true
     */
    public static boolean isIn(ChronoLocalDateTime<?> time, ChronoLocalDateTime<?> start, ChronoLocalDateTime<?> end,
                               boolean includeStart, boolean includeEnd) {
        return (time.isAfter(start) || includeStart && time.isEqual(start))
                && (time.isBefore(end) || includeEnd && time.isEqual(end));
    }

    /**
     * 检查两个闭区间是否相交，共享端点也算相交。
     *
     * @param firstStart 非空第一区间起点
     * @param firstEnd 非空第一区间终点
     * @param secondStart 非空第二区间起点
     * @param secondEnd 非空第二区间终点
     * @return 有效区间相交时返回 true
     */
    public static boolean isOverlap(ChronoLocalDateTime<?> firstStart, ChronoLocalDateTime<?> firstEnd,
                                    ChronoLocalDateTime<?> secondStart, ChronoLocalDateTime<?> secondEnd) {
        return !firstStart.isAfter(firstEnd) && !secondStart.isAfter(secondEnd)
                && !firstStart.isAfter(secondEnd) && !secondStart.isAfter(firstEnd);
    }

    /**
     * 在线程间复用按模式编译的格式器，哈希冲突时替换相应槽位。
     *
     * @param pattern 非空 JDK 日期模式
     * @return 对应的不可变格式器
     */
    static DateTimeFormatter formatter(String pattern) {
        if ("yyyy-MM-dd".equals(pattern)) {
            return DATE;
        }
        if ("yyyy-MM-dd HH:mm:ss".equals(pattern)) {
            return DATE_TIME;
        }
        int slot = pattern.hashCode() & (FORMATS.length() - 1);
        PatternFormat current = FORMATS.get(slot);
        if (current != null && current.pattern().equals(pattern)) {
            return current.formatter();
        }
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(pattern, Locale.ROOT);
        FORMATS.set(slot, new PatternFormat(pattern, formatter));
        return formatter;
    }

}
