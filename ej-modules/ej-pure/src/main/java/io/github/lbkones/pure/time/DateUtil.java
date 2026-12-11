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
import java.time.Year;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 为 java.util.Date 提供转换、格式化及日历运算。默认使用当前系统时区，显式时区重载可固定解释规则。
 */
public final class DateUtil {
    private static final DateTimeFormatter HTTP_DATE =
            DateTimeFormatter.ofPattern("EEE, dd MMM uuuu HH:mm:ss 'GMT'", Locale.ENGLISH).withZone(ZoneOffset.UTC);

    /**
     * 通过静态方法使用日期工具。
     *
     */
    private DateUtil() {

    }

    /**
     * 获取当前系统时间。
     *
     * @return 独立的可变日期对象
     */
    public static Date date() {
        return new Date(SystemClock.now());
    }

    /**
     * 将 Unix 毫秒时间戳转换为日期对象。
     *
     * @param epochMilli 距 Unix 纪元的毫秒数
     * @return 新日期对象
     */
    public static Date date(long epochMilli) {
        return new Date(epochMilli);
    }

    /**
     * 解析 ISO 日期或常见的年、月、日和时、分、秒形式。
     *
     * @param text 非空日期或日期时间文本
     * @return 按系统时区解释的新日期对象
     */
    public static Date parse(CharSequence text) {
        ZoneId zone = ZoneId.systemDefault();
        if (text.length() == 10) {
            return Date.from(LocalDate.parse(text).atStartOfDay(zone).toInstant());
        }
        return Date.from(LocalDateTimeUtil.parse(text).atZone(zone).toInstant());
    }

    /**
     * 按模式和系统时区解析日期。
     *
     * @param text 非空日期文本
     * @param pattern 非空日期模式
     * @return 新日期对象
     */
    public static Date parse(CharSequence text, String pattern) {
        return Date.from(LocalDateTimeUtil.parse(text, pattern).atZone(ZoneId.systemDefault()).toInstant());
    }

    /**
     * 按系统时区格式化为 ISO 日期。
     *
     * @param date 非空日期
     * @return 格式化后的日期文本
     */
    public static String formatDate(Date date) {
        return format(date, "yyyy-MM-dd");
    }

    /**
     * 按系统时区格式化日期时间，精确到秒。
     *
     * @param date 非空日期
     * @return 格式化后的日期时间文本
     */
    public static String formatDateTime(Date date) {
        return format(date, "yyyy-MM-dd HH:mm:ss");
    }

    /**
     * 按指定模式在系统时区格式化日期。
     *
     * @param date 非空日期
     * @param pattern 非空日期模式
     * @return 格式化文本
     */
    public static String format(Date date, String pattern) {
        return format(date, pattern, ZoneId.systemDefault());
    }

    /**
     * 按指定模式和时区格式化日期。
     *
     * @param date 非空日期
     * @param pattern 非空日期模式
     * @param zone 非空时区
     * @return 格式化文本
     */
    public static String format(Date date, String pattern, ZoneId zone) {
        return LocalDateTimeUtil.format(Instant.ofEpochMilli(date.getTime()).atZone(zone), pattern);
    }

    /**
     * 按系统时区移动日历天数，跨夏令时后保留适用的本地时间。
     *
     * @param date 非空日期
     * @param days 天数增量，可为负
     * @return 独立的新日期对象
     */
    public static Date offsetDay(Date date, long days) {
        return Date.from(Instant.ofEpochMilli(date.getTime()).atZone(ZoneId.systemDefault()).plusDays(days).toInstant());
    }

    /**
     * 按时间线移动分钟数。
     *
     * @param date 非空日期
     * @param minutes 分钟增量，可为负
     * @return 独立的新日期对象
     */
    public static Date offsetMinute(Date date, long minutes) {
        return Date.from(Instant.ofEpochMilli(date.getTime()).plus(Duration.ofMinutes(minutes)));
    }

    /**
     * 取系统时区内给定日期最早的有效时间。
     *
     * @param date 非空日期
     * @return 当天起点
     */
    public static Date beginOfDay(Date date) {
        return beginOfDay(date, ZoneId.systemDefault());
    }

    /**
     * 取指定时区内给定日期最早的有效时间。
     *
     * @param date 非空日期
     * @param zone 非空时区
     * @return 当天起点
     */
    public static Date beginOfDay(Date date, ZoneId zone) {
        return Date.from(Instant.ofEpochMilli(date.getTime()).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant());
    }

    /**
     * 取系统时区内给定日期的最后一毫秒。
     *
     * @param date 非空日期
     * @return 当天终点
     */
    public static Date endOfDay(Date date) {
        return endOfDay(date, ZoneId.systemDefault());
    }

    /**
     * 按下一日期的有效起点推导终点，适用于含夏令时切换的日期。
     *
     * @param date 非空日期
     * @param zone 非空时区
     * @return 当天最后一毫秒
     */
    public static Date endOfDay(Date date, ZoneId zone) {
        LocalDate day = Instant.ofEpochMilli(date.getTime()).atZone(zone).toLocalDate();
        return Date.from(day.plusDays(1).atStartOfDay(zone).toInstant().minusMillis(1));
    }

    /**
     * 读取当前系统默认时区。
     *
     * @return 可独立修改的 TimeZone 对象
     */
    public static TimeZone getTimeZone() {
        return TimeZone.getDefault();
    }

    /**
     * 读取当前 Unix 毫秒时间戳。
     *
     * @return 当前时间戳
     */
    public static long current() {
        return SystemClock.now();
    }

    /**
     * 读取当前 Unix 秒时间戳。
     *
     * @return 当前秒时间戳
     */
    public static long currentSeconds() {
        return Math.floorDiv(current(), 1_000);
    }

    /**
     * 输出系统时区的当前日期时间，精确到秒。
     *
     * @return 当前日期时间文本
     */
    public static String now() {
        return formatDateTime(date());
    }

    /**
     * 输出系统时区的当前日期。
     *
     * @return ISO 日期文本
     */
    public static String today() {
        return LocalDateTimeUtil.formatNormal(LocalDate.now());
    }

    /**
     * 复制传统日期，便于调用方独立修改。
     *
     * @param date 可为空的源日期
     * @return 日期副本，源为空时返回 null
     */
    public static Date date(Date date) {
        return date == null ? null : new Date(date.getTime());
    }

    /**
     * 将传统日期转换为时间点，支持 JDBC 日期子类。
     *
     * @param date 非空日期
     * @return 代表同一毫秒的时间点
     */
    public static Instant toInstant(Date date) {
        return Instant.ofEpochMilli(date.getTime());
    }

    /**
     * 按系统时区转换传统日期。
     *
     * @param date 非空日期
     * @return 本地日期时间
     */
    public static LocalDateTime toLocalDateTime(Date date) {
        return LocalDateTimeUtil.of(date);
    }

    /**
     * 按系统时区转换时间点。
     *
     * @param instant 非空时间点
     * @return 本地日期时间
     */
    public static LocalDateTime toLocalDateTime(Instant instant) {
        return LocalDateTimeUtil.of(instant);
    }

    /**
     * 解析 ISO 日期，按系统时区取最早有效时间。
     *
     * @param text 非空日期文本
     * @return 当天有效起点
     */
    public static Date parseDate(CharSequence text) {
        return Date.from(LocalDateTimeUtil.parseDate(text).atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    /**
     * 解析精确到秒的标准日期时间文本。
     *
     * @param text 非空日期时间文本
     * @return 系统时区对应的日期对象
     */
    public static Date parseDateTime(CharSequence text) {
        return Date.from(LocalDateTimeUtil.parse(text, LocalDateTimeUtil.DATE_TIME).atZone(ZoneId.systemDefault()).toInstant());
    }

    /**
     * 解析 ISO 日期或时间，保留偏移量所表示的时间点。
     *
     * @param text 非空 ISO 日期或时间文本
     * @return 传统日期对象
     */
    public static Date parseISO8601(String text) {
        if (text.length() == 10) {
            return parseDate(text);
        }
        return new Date(LocalDateTimeUtil.toEpochMilli(DateTimeFormatter.ISO_DATE_TIME.parse(text)));
    }

    /**
     * 解析 ISO 或空格分隔的本地日期时间。
     *
     * @param text 非空日期时间文本
     * @return 解析结果
     */
    public static LocalDateTime parseLocalDateTime(CharSequence text) {
        return LocalDateTimeUtil.parse(text);
    }

    /**
     * 格式化为系统时区内的时分秒。
     *
     * @param date 非空日期
     * @return 时间文本
     */
    public static String formatTime(Date date) {
        return format(date, "HH:mm:ss");
    }

    /**
     * 将日期格式化为 HTTP 的 GMT 日期文本。
     *
     * @param date 非空日期
     * @return IMF-fixdate 日期文本
     */
    public static String formatHttpDate(Date date) {
        return HTTP_DATE.format(toInstant(date));
    }

    /**
     * 按时间单位移动日期。较大的日期单位遵循系统时区日历规则。
     *
     * @param date 非空日期
     * @param unit 非空时间单位
     * @param amount 位移量，可为负
     * @return 独立日期对象
     */
    public static Date offset(Date date, ChronoUnit unit, long amount) {
        return Date.from(toInstant(date).atZone(ZoneId.systemDefault()).plus(amount, unit).toInstant());
    }

    /**
     * 按秒移动日期。
     *
     * @param date 非空日期
     * @param amount 秒数增量，可为负
     * @return 独立日期对象
     */
    public static Date offsetSecond(Date date, long amount) {
        return offset(date, ChronoUnit.SECONDS, amount);
    }

    /**
     * 按小时移动日期。
     *
     * @param date 非空日期
     * @param amount 小时数增量，可为负
     * @return 独立日期对象
     */
    public static Date offsetHour(Date date, long amount) {
        return offset(date, ChronoUnit.HOURS, amount);
    }

    /**
     * 按周移动日期。
     *
     * @param date 非空日期
     * @param amount 周数增量，可为负
     * @return 独立日期对象
     */
    public static Date offsetWeek(Date date, long amount) {
        return offset(date, ChronoUnit.WEEKS, amount);
    }

    /**
     * 按月移动日期。
     *
     * @param date 非空日期
     * @param amount 月数增量，可为负
     * @return 独立日期对象
     */
    public static Date offsetMonth(Date date, long amount) {
        return offset(date, ChronoUnit.MONTHS, amount);
    }

    /**
     * 按年移动日期。
     *
     * @param date 非空日期
     * @param amount 年数增量，可为负
     * @return 独立日期对象
     */
    public static Date offsetYear(Date date, long amount) {
        return offset(date, ChronoUnit.YEARS, amount);
    }

    /**
     * 读取与当前本地时间对应的前一日时间。
     *
     * @return 前一日时间
     */
    public static Date yesterday() {
        return offsetDay(date(), -1);
    }

    /**
     * 读取与当前本地时间对应的后一日时间。
     *
     * @return 后一日时间
     */
    public static Date tomorrow() {
        return offsetDay(date(), 1);
    }

    /**
     * 取得所在周的最早有效时间，周从周一开始。
     *
     * @param date 非空日期
     * @return 所在周的时间起点
     */
    public static Date beginOfWeek(Date date) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate start = toInstant(date).atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return Date.from(start.atStartOfDay(zone).toInstant());
    }

    /**
     * 取得所在周的最后一毫秒，周于周日结束。
     *
     * @param date 非空日期
     * @return 所在周的时间终点
     */
    public static Date endOfWeek(Date date) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate next = toInstant(date).atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(1);
        return Date.from(next.atStartOfDay(zone).toInstant().minusMillis(1));
    }

    /**
     * 取得所在月的最早有效时间，周从周一开始。
     *
     * @param date 非空日期
     * @return 所在月的时间起点
     */
    public static Date beginOfMonth(Date date) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate start = toInstant(date).atZone(zone).toLocalDate().withDayOfMonth(1);
        return Date.from(start.atStartOfDay(zone).toInstant());
    }

    /**
     * 取得所在月的最后一毫秒，周于周日结束。
     *
     * @param date 非空日期
     * @return 所在月的时间终点
     */
    public static Date endOfMonth(Date date) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate next = toInstant(date).atZone(zone).toLocalDate().withDayOfMonth(1).plusMonths(1);
        return Date.from(next.atStartOfDay(zone).toInstant().minusMillis(1));
    }

    /**
     * 取得所在年的最早有效时间，周从周一开始。
     *
     * @param date 非空日期
     * @return 所在年的时间起点
     */
    public static Date beginOfYear(Date date) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate start = toInstant(date).atZone(zone).toLocalDate().withDayOfYear(1);
        return Date.from(start.atStartOfDay(zone).toInstant());
    }

    /**
     * 取得所在年的最后一毫秒，周于周日结束。
     *
     * @param date 非空日期
     * @return 所在年的时间终点
     */
    public static Date endOfYear(Date date) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate next = toInstant(date).atZone(zone).toLocalDate().withDayOfYear(1).plusYears(1);
        return Date.from(next.atStartOfDay(zone).toInstant().minusMillis(1));
    }

    /**
     * 按系统时区读取公历年份。
     *
     * @param date 非空日期
     * @return 对应年份
     */
    public static int year(Date date) {
        return toLocalDateTime(date).getYear();
    }

    /**
     * 读取从零开始的月份序号。
     *
     * @param date 非空日期
     * @return 一月为零，十二月为十一
     */
    public static int month(Date date) {
        return toLocalDateTime(date).getMonthValue() - 1;
    }

    /**
     * 读取日期在当月的日序号。
     *
     * @param date 非空日期
     * @return 从一开始的序号
     */
    public static int dayOfMonth(Date date) {
        return toLocalDateTime(date).getDayOfMonth();
    }

    /**
     * 按 Calendar 的定义读取星期。
     *
     * @param date 非空日期
     * @return 周日为一，周六为七
     */
    public static int dayOfWeek(Date date) {
        return toLocalDateTime(date).getDayOfWeek().getValue() % 7 + 1;
    }

    /**
     * 判断本地日期是否为周末。
     *
     * @param date 非空日期
     * @return 周六或周日时返回 true
     */
    public static boolean isWeekend(Date date) {
        return LocalDateTimeUtil.isWeekend(toLocalDateTime(date));
    }

    /**
     * 在同一系统时区解释两个日期并比较日期部分。
     *
     * @param first 非空第一个日期
     * @param second 非空第二个日期
     * @return 同一天时返回 true
     */
    public static boolean isSameDay(Date first, Date second) {
        ZoneId zone = ZoneId.systemDefault();
        return toInstant(first).atZone(zone).toLocalDate().equals(toInstant(second).atZone(zone).toLocalDate());
    }

    /**
     * 计算两个日期的绝对毫秒差。
     *
     * @param start 非空起点
     * @param end 非空终点
     * @return 非负毫秒数
     */
    public static long betweenMs(Date start, Date end) {
        return Duration.between(toInstant(start), toInstant(end)).abs().toMillis();
    }

    /**
     * 按日历日期或完整二十四小时计算绝对天数。
     *
     * @param start 非空起点
     * @param end 非空终点
     * @param reset 为 true 时按系统时区比较本地日期
     * @return 非负天数
     */
    public static long betweenDay(Date start, Date end, boolean reset) {
        if (!reset) {
            return Duration.between(toInstant(start), toInstant(end)).abs().toDays();
        }
        ZoneId zone = ZoneId.systemDefault();
        return Math.abs(ChronoUnit.DAYS.between(
                toInstant(start).atZone(zone).toLocalDate(), toInstant(end).atZone(zone).toLocalDate()));
    }

    /**
     * 判断时间点是否在闭区间内，支持反向提供端点。
     *
     * @param date 非空日期
     * @param start 非空起点
     * @param end 非空终点
     * @return 包含起止时间的判断结果
     */
    public static boolean isIn(Date date, Date start, Date end) {
        long millis = date.getTime();
        long startMillis = start.getTime();
        long endMillis = end.getTime();
        return millis >= Math.min(startMillis, endMillis) && millis <= Math.max(startMillis, endMillis);
    }

    /**
     * 按公历规则判断年份是否为闰年。
     *
     * @param year 公历年份
     * @return 闰年时返回 true
     */
    public static boolean isLeapYear(int year) {
        return Year.isLeap(year);
    }

    /**
     * 从固定起点逐步枚举闭区间内的日期。
     *
     * @param start 非空起点
     * @param end 非空终点
     * @param unit 非空步进单位
     * @return 升序日期列表
     */
    public static List<Date> rangeToList(Date start, Date end, ChronoUnit unit) {
        return rangeToList(start, end, unit, 1);
    }

    /**
     * 以同一起点计算每个步进位置，避免月底日期调整累积。
     *
     * @param start 非空起点
     * @param end 非空终点
     * @param unit 非空步进单位，最小为毫秒
     * @param step 正的步进倍数
     * @return 升序日期列表，逆序区间返回空列表
     * @throws IllegalArgumentException 步进倍数或单位无效时抛出
     */
    public static List<Date> rangeToList(Date start, Date end, ChronoUnit unit, int step) {
        if (step <= 0 || unit.compareTo(ChronoUnit.MILLIS) < 0 || unit == ChronoUnit.FOREVER) {
            throw new IllegalArgumentException("无效日期步进");
        }
        List<Date> result = new ArrayList<>();
        var base = toInstant(start).atZone(ZoneId.systemDefault());
        Instant last = toInstant(end);
        for (long offset = 0; ; offset = Math.addExact(offset, step)) {
            Instant point = offset == 0 ? base.toInstant() : base.plus(offset, unit).toInstant();
            if (point.isAfter(last)) {
                break;
            }
            result.add(Date.from(point));
            if (point.equals(last)) {
                break;
            }
        }
        return result;
    }

}
