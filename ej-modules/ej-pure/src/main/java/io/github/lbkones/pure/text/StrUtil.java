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
package io.github.lbkones.pure.text;

import io.github.lbkones.pure.collection.ListTs;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 提供字符串查找、转换、拆分、连接与随机文本生成。
 * 集合转换按输入遍历顺序执行回调，调用方负责同步对共享输入的修改。
 */
public class StrUtil {

    private static final String EMPTY = "";
    private static final String NULL_STR = "null";
    private static final int INDEX_NOT_FOUND = -1;
    private static final String RANDOM_CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final String REGEX_META_CHARACTERS = ".^$*+?()[]{}|\\<>";

    // ==================== 判断相关 ====================

    /**
     * 判断字符串是否为空（包括 null 和空字符串）
     */
    public static boolean isEmpty(CharSequence str) {
        return str == null || str.isEmpty();
    }

    /**
     * 判断字符串是否不为空
     */
    public static boolean isNotEmpty(CharSequence str) {
        return !isEmpty(str);
    }

    public static String blankToDefault(CharSequence str, String defaultStr) {
        return isBlank(str) ? defaultStr : str.toString();
    }

    /**
     * 判断字符串是否为空白（包括 null、空字符串和只有空格）
     */
    public static boolean isBlank(CharSequence str) {
        if (isEmpty(str)) {
            return true;
        }
        for (int i = 0; i < str.length(); i++) {
            if (!Character.isWhitespace(str.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * 判断字符串是否不为空白
     */
    public static boolean isNotBlank(CharSequence str) {
        return !isBlank(str);
    }

    /**
     * 使用字符串映射和类型转换的空白规则判断文本是否有内容。
     * 该规则识别 Unicode 空格和旧数据中常见的不可见占位字符。
     *
     * @param text 待判断字符串，可为空
     * @return 包含至少一个非空白字符时返回 true
     */
    public static boolean hasNonBlankText(String text) {
        return !isBlankText(text);
    }

    /**
     * 按文本映射规则识别空白，额外兼容不间断空格和历史数据中的不可见占位字符。
     * 只需 Java 空白字符规则时使用 {@link #isBlank(CharSequence)}。
     *
     * @param text 待检查的文本，可为空
     * @return 空引用、空串或全部由空白和占位字符组成时返回 true
     */
    public static boolean isBlankText(CharSequence text) {
        if (text == null) {
            return true;
        }
        for (int index = 0; index < text.length(); index++) {
            if (!isBlankChar(text.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * 统一文本判空与首尾裁剪的字符范围，保留历史数据中的特殊空白规则。
     *
     * @param character 待判断的字符
     * @return 字符为空白、空格分隔符或受支持的不可见占位符时返回 true
     */
    private static boolean isBlankChar(char character) {
        return Character.isWhitespace(character) || Character.isSpaceChar(character)
                || "\uFEFF\u202A\0\u3164\u2800\u200C\u180E".indexOf(character) >= 0;
    }

    /**
     * 按 {@link #isBlankText(CharSequence)} 的规则回退到默认值，非空白文本原样保留。
     *
     * @param text 待检查文本，可为空
     * @param defaultValue 空白时返回的默认值，可为空
     * @return 非空白文本的字符串表示或默认值
     */
    public static String blankTextToDefault(CharSequence text, String defaultValue) {
        return isBlankText(text) ? defaultValue : text.toString();
    }

    /**
     * 判断字符串是否为 null
     */
    public static boolean isNull(CharSequence str) {
        return str == null;
    }


    public static boolean equals(CharSequence str1, CharSequence str2) {
        return equals(str1, str2, false);
    }
    public static boolean equals(CharSequence str1, CharSequence str2, boolean ignoreCase) {
        if (null == str1) {
            // 只有两个都为null才判断相等
            return str2 == null;
        }
        if (null == str2) {
            // 字符串2空，字符串1非空，直接false
            return false;
        }

        if (ignoreCase) {
            return str1.toString().equalsIgnoreCase(str2.toString());
        } else {
            return str1.toString().contentEquals(str2);
        }
    }

    /**
     * 判断集合中是否存在与指定字符串忽略大小写相等的元素。
     *
     * @param values 待查找的集合，可为空
     * @param name   目标字符串，可为空，此时匹配集合中的空元素
     * @return 存在匹配元素时返回 true
     */
    public static boolean equalIgnoreCase(Collection<String> values, String name) {
        if (values == null) {
            return false;
        }
        for (String value : values) {
            if (equals(value, name, true)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判断字符串是否不为 null
     */
    public static boolean isNotNull(CharSequence str) {
        return !isNull(str);
    }

    /**
     * 判断字符串是否全为大写字母
     */
    public static boolean isUpperCase(CharSequence str) {
        if (isEmpty(str)) {
            return false;
        }
        for (int i = 0; i < str.length(); i++) {
            if (Character.isLowerCase(str.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * 判断字符串是否全为小写字母
     */
    public static boolean isLowerCase(CharSequence str) {
        if (isEmpty(str)) {
            return false;
        }
        for (int i = 0; i < str.length(); i++) {
            if (Character.isUpperCase(str.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * 判断字符串是否为纯数字
     */
    public static boolean isNumeric(CharSequence str) {
        if (isEmpty(str)) {
            return false;
        }
        for (int i = 0; i < str.length(); i++) {
            if (!Character.isDigit(str.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    // ==================== 转换相关 ====================

    /**
     * 转换为字符串，null 返回空字符串
     */
    public static String str(Object obj) {
        return null == obj ? EMPTY : obj.toString();
    }

    /**
     * 转换为字符串，null 返回指定的默认值
     */
    public static String str(Object obj, String defaultValue) {
        return null == obj ? defaultValue : obj.toString();
    }

    /**
     * 按集合遍历顺序收集映射得到的非空白字符串，保留重复值。
     *
     * @param source 输入集合，可为空，集合中的空元素交给映射函数处理
     * @param mapper 字符串映射函数，可为空
     * @param <T>    源元素类型
     * @return 可修改的新列表，输入或映射函数为空时返回空列表
     */
    public static <T> List<String> mapStringToList(Collection<T> source, Function<T, String> mapper) {
        return ListTs.collectMapped(source, mapper, StrUtil::hasNonBlankText, false);
    }

    /**
     * 按集合遍历顺序收集非空白的字符串映射结果，重复值保留第一次出现的位置。
     *
     * @param source 输入集合，可为空，集合中的空元素交给映射函数处理
     * @param mapper 字符串映射函数，可为空
     * @param <T>    源元素类型
     * @return 可修改的新列表，输入或映射函数为空时返回空列表
     */
    public static <T> List<String> mapStrDistToList(Collection<T> source, Function<T, String> mapper) {
        return ListTs.collectMapped(source, mapper, StrUtil::hasNonBlankText, true);
    }

    /**
     * 将集合映射为字符串列表，保留输入遍历顺序及映射产生的空值。
     *
     * @param source 输入集合，可为空
     * @param mapper 字符串映射函数，输入非空时必填
     * @param <T>    源元素类型
     * @return 可修改的新列表
     * @throws NullPointerException 输入非空且映射函数为空时抛出
     */
    public static <T> List<String> tListToListString(Collection<T> source, Function<T, String> mapper) {
        if (ListTs.isEmpty(source)) {
            return new ArrayList<>();
        }
        return source.stream().map(mapper).collect(Collectors.toCollection(ArrayList::new));
    }

    /**
     * 字符串转换为大写
     */
    public static String toUpperCase(CharSequence str) {
        return isEmpty(str) ? EMPTY : str.toString().toUpperCase();
    }

    /**
     * 字符串转换为小写
     */
    public static String toLowerCase(CharSequence str) {
        return isEmpty(str) ? EMPTY : str.toString().toLowerCase();
    }

    /**
     * 首字母转换为大写
     */
    public static String upperFirst(CharSequence str) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        char c = str.charAt(0);
        return Character.isUpperCase(c) ? str.toString() : Character.toUpperCase(c) + str.subSequence(1, str.length()).toString();
    }

    /**
     * 首字母转换为小写
     */
    public static String lowerFirst(CharSequence str) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        char c = str.charAt(0);
        return Character.isLowerCase(c) ? str.toString() : Character.toLowerCase(c) + str.subSequence(1, str.length()).toString();
    }

    // ==================== 截取相关 ====================

    /**
     * 截取字符串前面的部分
     */
    public static String sub(CharSequence str, int start) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        int len = str.length();
        if (start < 0) {
            start = len + start;
        }
        if (start < 0) {
            start = 0;
        }
        if (start >= len) {
            return EMPTY;
        }
        return str.subSequence(start, len).toString();
    }

    /**
     * 截取字符串的部分
     */
    public static String sub(CharSequence str, int start, int end) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        int len = str.length();
        if (start < 0) {
            start = len + start;
        }
        if (end < 0) {
            end = len + end;
        }
        if (start > end) {
            int tmp = start;
            start = end;
            end = tmp;
        }
        if (start < 0) {
            start = 0;
        }
        if (end > len) {
            end = len;
        }
        if (start >= end) {
            return EMPTY;
        }
        return str.subSequence(start, end).toString();
    }

    /**
     * 取前 n 个字符
     */
    public static String subPre(CharSequence str, int len) {
        return sub(str, 0, len);
    }

    /**
     * 取最后 n 个字符
     */
    public static String subSuf(CharSequence str, int len) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        return sub(str, -len);
    }

    // ==================== 查找相关 ====================

    /**
     * 查找字符在字符串中的位置
     */
    public static int indexOf(CharSequence str, char ch) {
        return indexOf(str, ch, 0);
    }

    /**
     * 查找字符在字符串中的位置
     */
    public static int indexOf(CharSequence str, char ch, int start) {
        if (isEmpty(str)) {
            return INDEX_NOT_FOUND;
        }
        return str.toString().indexOf(ch, start);
    }

    /**
     * 查找子字符串在字符串中的位置
     */
    public static int indexOf(CharSequence str, CharSequence searchStr) {
        return indexOf(str, searchStr, 0);
    }

    /**
     * 查找子字符串在字符串中的位置
     */
    public static int indexOf(CharSequence str, CharSequence searchStr, int start) {
        if (isEmpty(str) || isEmpty(searchStr)) {
            return INDEX_NOT_FOUND;
        }
        return str.toString().indexOf(searchStr.toString(), start);
    }

    /**
     * 最后一次出现的位置
     */
    public static int lastIndexOf(CharSequence str, char ch) {
        if (isEmpty(str)) {
            return INDEX_NOT_FOUND;
        }
        return str.toString().lastIndexOf(ch);
    }

    /**
     * 最后一次出现的位置
     */
    public static int lastIndexOf(CharSequence str, CharSequence searchStr) {
        if (isEmpty(str) || isEmpty(searchStr)) {
            return INDEX_NOT_FOUND;
        }
        return str.toString().lastIndexOf(searchStr.toString());
    }

    // ==================== 替换相关 ====================

    /**
     * 替换字符串
     */
    public static String replace(CharSequence str, CharSequence searchStr, CharSequence replacement) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        return str.toString().replace(searchStr, replacement);
    }

    /**
     * 替换指定位置的字符
     */
    public static String replace(CharSequence str, int pos, char replacement) {
        if (isEmpty(str) || pos < 0 || pos >= str.length()) {
            return str == null ? EMPTY : str.toString();
        }
        char[] chars = str.toString().toCharArray();
        chars[pos] = replacement;
        return new String(chars);
    }

    /**
     * 使用正则表达式替换
     */
    public static String replaceAll(CharSequence str, String regex, String replacement) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        return str.toString().replaceAll(regex, replacement);
    }

    /**
     * 在正则表达式元字符前添加反斜杠，使输入可以作为字面内容匹配。
     * 同时保留对尖括号逐字符转义的历史约定。
     *
     * @param input 待转义文本，可为空
     * @return 转义后的文本，空引用和空字符串原样返回
     */
    public static String escapeRegex(String input) {
        if (isEmpty(input)) {
            return input;
        }
        StringBuilder escaped = new StringBuilder(input.length());
        for (int index = 0; index < input.length(); index++) {
            char character = input.charAt(index);
            if (REGEX_META_CHARACTERS.indexOf(character) >= 0) {
                escaped.append('\\');
            }
            escaped.append(character);
        }
        return escaped.toString();
    }

    /**
     * 使用正则表达式替换第一个
     */
    public static String replaceFirst(CharSequence str, String regex, String replacement) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        return str.toString().replaceFirst(regex, replacement);
    }

    // ==================== 去空格相关 ====================

    /**
     * 去掉字符串两端的空格
     */
    public static String trim(CharSequence str) {
        return isEmpty(str) ? EMPTY : str.toString().trim();
    }

    /**
     * 按文本映射的空白规则去掉首尾占位字符，保留中间内容，并区分未传值和空文本。
     *
     * @param text 原始文本，可为空
     * @return 空引用返回 null，全为空白时返回空串，其余返回裁剪后的文本
     */
    public static String trimBlank(CharSequence text) {
        if (text == null) {
            return null;
        }
        int start = 0;
        int end = text.length();
        while (start < end && isBlankChar(text.charAt(start))) {
            start++;
        }
        while (end > start && isBlankChar(text.charAt(end - 1))) {
            end--;
        }
        return text.subSequence(start, end).toString();
    }

    /**
     * 清理文本首尾的空白和不可见占位符，将清理后为空的输入视为未提供。
     *
     * @param text 原始文本，可为空
     * @return 裁剪后的非空字符串，未提供或全为空白时返回 null
     */
    public static String trimBlankToNull(CharSequence text) {
        String trimmed = trimBlank(text);
        return isEmpty(trimmed) ? null : trimmed;
    }

    /**
     * 去掉字符串左边的空格
     */
    public static String trimStart(CharSequence str) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        String s = str.toString();
        int start = 0;
        while (start < s.length() && Character.isWhitespace(s.charAt(start))) {
            start++;
        }
        return s.substring(start);
    }

    /**
     * 去掉字符串右边的空格
     */
    public static String trimEnd(CharSequence str) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        String s = str.toString();
        int end = s.length();
        while (end > 0 && Character.isWhitespace(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(0, end);
    }

    /**
     * 去掉所有空格
     */
    public static String removeAllBlank(CharSequence str) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        return str.toString().replaceAll("\\s+", "");
    }

    /**
     * 去掉所有指定的字符
     */
    public static String remove(CharSequence str, char ch) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        return str.toString().replace(String.valueOf(ch), EMPTY);
    }

    // ==================== 分割相关 ====================

    /**
     * 分割字符串
     */
    public static String[] split(CharSequence str, char separator) {
        if (isEmpty(str)) {
            return new String[0];
        }
        return str.toString().split(String.valueOf(separator));
    }

    /**
     * 分割字符串
     */
    public static String[] split(CharSequence str, String separator) {
        if (isEmpty(str)) {
            return new String[0];
        }
        return str.toString().split(separator);
    }

    /**
     * 分割字符串为列表
     */
    public static List<String> splitToList(CharSequence str, char separator) {
        if (isEmpty(str)) {
            return new ArrayList<>();
        }
        return Arrays.asList(split(str, separator));
    }

    /**
     * 分割字符串为列表
     */
    public static List<String> splitToList(CharSequence str, String separator) {
        if (isEmpty(str)) {
            return new ArrayList<>();
        }
        return Arrays.asList(split(str, separator));
    }

    /**
     * 按字面分隔符拆分字符串，保留开头和中间的空段，丢弃末尾的空段。
     *
     * @param value     待拆分字符串，可为空
     * @param separator 字面分隔符，可为空，为空时将原字符串作为唯一元素
     * @return 拆分结果数组，输入字符串为空时返回空数组
     */
    public static String[] splitLiteral(String value, String separator) {
        return splitLiteralToList(value, separator).toArray(String[]::new);
    }

    /**
     * 按字面分隔符拆分字符串，以可修改的列表保留拆分顺序。
     *
     * @param value     待拆分字符串，可为空
     * @param separator 字面分隔符，可为空，为空时将原字符串作为唯一元素
     * @return 可修改的列表，丢弃末尾的空段，输入字符串为空时返回空列表
     */
    public static List<String> splitLiteralToList(String value, String separator) {
        if (isEmpty(value)) {
            return new ArrayList<>();
        }
        int match = isEmpty(separator) ? -1 : value.indexOf(separator);
        if (match < 0) {
            return ListTs.singletonList(value);
        }

        /*
         * 按完整分隔符推进，避免正则转义及编译，保留历史上丢弃末尾空段的行为。
         */
        List<String> result = new ArrayList<>();
        int start = 0;
        do {
            result.add(value.substring(start, match));
            start = match + separator.length();
            match = value.indexOf(separator, start);
        } while (match >= 0);
        result.add(value.substring(start));
        int end = result.size();
        while (end > 0 && result.get(end - 1).isEmpty()) {
            end--;
        }
        if (end < result.size()) {
            result.subList(end, result.size()).clear();
        }
        return result;
    }

    /**
     * 按字面分隔符拆分字段，保留开头、中间和末尾的空字段。
     *
     * @param value 待拆分文本，可为空
     * @param separator 非空字面分隔符
     * @return 可修改的字段列表
     */
    public static List<String> splitFields(CharSequence value, CharSequence separator) {
        if (value == null) {
            return new ArrayList<>();
        }
        String text = value.toString();
        String delimiter = separator.toString();
        List<String> result = new ArrayList<>();
        int start = 0;
        if (!delimiter.isEmpty()) {
            int next;
            while ((next = text.indexOf(delimiter, start)) >= 0) {
                result.add(text.substring(start, next));
                start = next + delimiter.length();
            }
        }
        result.add(text.substring(start));
        return result;
    }

    /**
     * 按指定字符拆分字段并保留空字段。
     *
     * @param value 待拆分文本，可为空
     * @param separator 分隔字符
     * @return 可修改的字段列表
     */
    public static List<String> splitFields(CharSequence value, char separator) {
        return splitFields(value, String.valueOf(separator));
    }

    /**
     * 按原来的字面分隔符拆分，再使用新的分隔符连接。
     *
     * @param value        输入字符串，可为空
     * @param oldSeparator 原分隔符，可为空
     * @param newSeparator 新分隔符，拆分结果非空时必填
     * @return 用新分隔符连接的字符串，拆分规则与 {@link #splitLiteralToList} 相同
     * @throws NullPointerException 拆分结果非空且新分隔符为空时抛出
     */
    public static String splitToStr(String value, String oldSeparator, String newSeparator) {
        return joinNonNull(newSeparator, splitLiteralToList(value, oldSeparator));
    }

    // ==================== 连接相关 ====================

    /**
     * 用指定分隔符连接数组
     */
    public static String join(CharSequence separator, Object... objs) {
        if (null == objs || objs.length == 0) {
            return EMPTY;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < objs.length; i++) {
            if (i > 0) {
                sb.append(separator);
            }
            sb.append(objs[i]);
        }
        return sb.toString();
    }

    /**
     * 用指定分隔符连接集合
     */
    public static String join(CharSequence separator, Iterable<?> iterable) {
        if (null == iterable) {
            return EMPTY;
        }
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Object obj : iterable) {
            if (!first) {
                sb.append(separator);
            }
            sb.append(obj);
            first = false;
        }
        return sb.toString();
    }

    /**
     * 按集合遍历顺序连接非空元素的字符串表示。
     *
     * @param separator 分隔符，输入非空时必填
     * @param elements  待连接的集合，可为空，集合中的空元素会跳过
     * @return 拼接后的字符串，空集合返回空字符串
     * @throws NullPointerException 集合非空且分隔符为空时抛出
     */
    public static String joinNonNull(String separator, Collection<?> elements) {
        if (ListTs.isEmpty(elements)) {
            return EMPTY;
        }
        return elements.stream()
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .collect(Collectors.joining(separator));
    }

    /**
     * 按集合遍历顺序连接元素，空元素以字符串 "null" 表示。
     *
     * @param separator 分隔符，输入非空时必填
     * @param elements  待连接的集合，可为空
     * @return 拼接后的字符串，空集合返回空字符串
     * @throws NullPointerException 集合非空且分隔符为空时抛出
     */
    public static String joinWithNulls(String separator, Collection<?> elements) {
        if (ListTs.isEmpty(elements)) {
            return EMPTY;
        }
        return join(Objects.requireNonNull(separator), elements);
    }

    // ==================== 其他相关 ====================

    /**
     * 从十进制数字及大小写英文字母中选取随机字符，每个字符作为一个字符串返回。
     * 使用调用线程的随机生成器，适用于无需密码学安全性的场景。
     *
     * @param length 结果长度，小于等于零时生成空列表
     * @return 可修改的随机字符串列表
     */
    public static List<String> randomStrList(int length) {
        List<String> result = new ArrayList<>(Math.max(0, length));
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int index = 0; index < length; index++) {
            int characterIndex = random.nextInt(RANDOM_CHARACTERS.length());
            result.add(String.valueOf(RANDOM_CHARACTERS.charAt(characterIndex)));
        }
        return result;
    }

    /**
     * 字符串长度
     */
    public static int length(CharSequence str) {
        return null == str ? 0 : str.length();
    }

    /**
     * 字符串是否以指定字符串开头
     */
    public static boolean startWith(CharSequence str, CharSequence prefix) {
        if (isEmpty(str) || isEmpty(prefix)) {
            return false;
        }
        return str.toString().startsWith(prefix.toString());
    }

    /**
     * 字符串是否以指定字符串结尾
     */
    public static boolean endWith(CharSequence str, CharSequence suffix) {
        if (isEmpty(str) || isEmpty(suffix)) {
            return false;
        }
        return str.toString().endsWith(suffix.toString());
    }

    /**
     * 字符串是否包含指定字符串
     */
    public static boolean contains(CharSequence str, CharSequence searchStr) {
        if (isEmpty(str) || isEmpty(searchStr)) {
            return false;
        }
        return str.toString().contains(searchStr);
    }

    /**
     * 字符串是否包含空格
     */
    public static boolean containsBlank(CharSequence str) {
        if (isEmpty(str)) {
            return false;
        }
        for (int i = 0; i < str.length(); i++) {
            if (Character.isWhitespace(str.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------------ contains

    /**
     * 指定字符是否在字符串中出现过
     *
     * @param str        字符串
     * @param searchChar 被查找的字符
     * @return 是否包含
     * @since 3.1.2
     */
    public static boolean contains(CharSequence str, char searchChar) {
        return indexOf(str, searchChar) > -1;
    }


    /**
     * 重复字符串
     */
    public static String repeat(CharSequence str, int count) {
        if (isEmpty(str) || count <= 0) {
            return EMPTY;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            sb.append(str);
        }
        return sb.toString();
    }

    /**
     * 反转字符串
     */
    public static String reverse(CharSequence str) {
        if (isEmpty(str)) {
            return EMPTY;
        }
        return new StringBuilder(str).reverse().toString();
    }

    /**
     * 获取字符串的字节数组
     */
    public static byte[] getBytes(CharSequence str, Charset charset) {
        if (isEmpty(str)) {
            return new byte[0];
        }
        return str.toString().getBytes(charset == null ? StandardCharsets.UTF_8 : charset);
    }

    /**
     * 获取字符串的字节数组（默认 UTF-8）
     */
    public static byte[] getBytes(CharSequence str) {
        return getBytes(str, StandardCharsets.UTF_8);
    }

    /**
     * 把字节数组转换为字符串
     */
    public static String str(byte[] bytes, Charset charset) {
        if (null == bytes || bytes.length == 0) {
            return EMPTY;
        }
        return new String(bytes, charset == null ? StandardCharsets.UTF_8 : charset);
    }

    /**
     * 把字节数组转换为字符串（默认 UTF-8）
     */
    public static String str(byte[] bytes) {
        return str(bytes, StandardCharsets.UTF_8);
    }

    /**
     * 格式化字符串（使用 String.format）
     */
    public static String format(String template, Object... params) {
        if (isEmpty(template)) {
            return template;
        }
        return String.format(template, params);
    }

    public static String toUnderlineCase(String name){
        return NamingCase.toUnderlineCase(name);
    }

    /**
     * 将字符序列转换为下划线命名。
     *
     * @param name 名称，可为空
     * @return 转换后的名称
     */
    public static String toUnderlineCase(CharSequence name) {
        return NamingCase.toUnderlineCase(name);
    }

    /**
     * 判断空引用或空白文本，其他对象保持有值。
     *
     * @param value 待检查对象
     * @return 空引用或空白文本时返回 true
     */
    public static boolean isBlankIfStr(Object value) {
        return value == null || value instanceof CharSequence text && isBlank(text);
    }

    /**
     * 对类型不固定的字段按文本映射规则判空。数字和其他非文本对象不做字符串转换。
     *
     * @param value 待检查的字段值，可为空
     * @return 空引用或符合 {@link #isBlankText(CharSequence)} 的文本返回 true，其他值返回 false
     */
    public static boolean isBlankText(Object value) {
        return value == null || value instanceof CharSequence text && isBlankText(text);
    }

    /**
     * 校验一组必填文本，缺少整组参数或任一字段为空白时均视为缺失。
     *
     * @param values 必填文本，数组和元素均可为空
     * @return 未提供参数或存在符合 {@link #isBlankText(CharSequence)} 的文本时返回 true
     */
    public static boolean hasBlankText(CharSequence... values) {
        if (values == null || values.length == 0) {
            return true;
        }
        for (CharSequence value : values) {
            if (isBlankText(value)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 检查参数中是否至少有一个空白文本。
     *
     * @param values 文本列表，可含空引用
     * @return 存在空白文本时返回 true
     */
    public static boolean hasBlank(CharSequence... values) {
        if (values != null) {
            for (CharSequence value : values) {
                if (isBlank(value)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 检查参数中是否至少有一个空文本。
     *
     * @param values 文本列表，可含空引用
     * @return 存在空文本时返回 true
     */
    public static boolean hasEmpty(CharSequence... values) {
        if (values != null) {
            for (CharSequence value : values) {
                if (isEmpty(value)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 判断文本参数均有至少一个非空白字符。
     *
     * @param values 文本列表
     * @return 所有文本都非空白时返回 true
     */
    public static boolean isAllNotBlank(CharSequence... values) {
        return !hasBlank(values);
    }

    /**
     * 检查所有候选文本是否均为空白，适用于至少需要提供一个有效值的校验。
     *
     * @param values 候选文本，数组和元素均可为空
     * @return 未提供候选项，或每项均符合 {@link #isBlankText(CharSequence)} 时返回 true
     */
    public static boolean isAllBlank(CharSequence... values) {
        if (values != null) {
            for (CharSequence value : values) {
                if (!isBlankText(value)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * 忽略大小写比较两个文本。
     *
     * @param left 左侧文本，可为空
     * @param right 右侧文本，可为空
     * @return 内容大小写等价时返回 true
     */
    public static boolean equalsIgnoreCase(CharSequence left, CharSequence right) {
        return left == right || left != null && right != null && left.toString().equalsIgnoreCase(right.toString());
    }

    /**
     * 按字符内容逐项匹配，区分大小写，两个空引用视为相等。
     *
     * @param value 待检查文本，可为空
     * @param candidates 候选文本，数组和元素均可为空
     * @return 存在匹配项时返回 true，未提供候选项时返回 false
     */
    public static boolean equalsAny(CharSequence value, CharSequence... candidates) {
        if (candidates != null) {
            for (CharSequence candidate : candidates) {
                if (equals(value, candidate)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 查找大小写不敏感的等值文本。
     *
     * @param value 待检查文本
     * @param candidates 候选文本
     * @return 至少一个候选等价时返回 true
     */
    public static boolean equalsAnyIgnoreCase(CharSequence value, CharSequence... candidates) {
        for (CharSequence candidate : candidates) {
            if (equalsIgnoreCase(value, candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 忽略大小写查找一个文本片段。
     *
     * @param value 原文本，可为空
     * @param fragment 待查片段，可为空
     * @return 包含片段时返回 true
     */
    public static boolean containsIgnoreCase(CharSequence value, CharSequence fragment) {
        if (value == null || fragment == null || fragment.length() > value.length()) {
            return false;
        }
        String actual = value.toString();
        String search = fragment.toString();
        for (int index = 0; index <= actual.length() - search.length(); index++) {
            if (actual.regionMatches(true, index, search, 0, search.length())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判断文本是否包含任意候选片段，忽略大小写。
     *
     * @param value 原文本，可为空
     * @param fragments 候选片段
     * @return 匹配任一片段时返回 true
     */
    public static boolean containsAnyIgnoreCase(CharSequence value, CharSequence... fragments) {
        for (CharSequence fragment : fragments) {
            if (containsIgnoreCase(value, fragment)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 忽略大小写检查前缀。
     *
     * @param value 原文本，可为空
     * @param prefix 待检查前缀
     * @return 存在相同前缀时返回 true
     */
    public static boolean startWithIgnoreCase(CharSequence value, CharSequence prefix) {
        return value != null && prefix != null
                && value.toString().regionMatches(true, 0, prefix.toString(), 0, prefix.length());
    }

    /**
     * 取第一个非空白文本。
     *
     * @param values 候选文本，可含空引用
     * @return 第一个非空白文本，未找到时返回 null
     */
    public static String firstNonBlank(CharSequence... values) {
        for (CharSequence value : values) {
            if (isNotBlank(value)) {
                return value.toString();
            }
        }
        return null;
    }

    /**
     * 保留空引用或取得对象文本表示。
     *
     * @param value 原对象，可为空
     * @return 原值的文本表示或 null
     */
    public static String toStringOrNull(Object value) {
        return value == null ? null : value.toString();
    }

    /**
     * 将空引用文本替换为空字符串。
     *
     * @param value 原文本，可为空
     * @return 文本或空字符串
     */
    public static String nullToEmpty(CharSequence value) {
        return value == null ? "" : value.toString();
    }

    /**
     * 移除首尾空白，空结果返回 null。
     *
     * @param value 原文本，可为空
     * @return 处理后的文本或 null
     */
    public static String trimToNull(CharSequence value) {
        String result = value == null ? null : value.toString().strip();
        return isEmpty(result) ? null : result;
    }

    /**
     * 移除匹配的单个前缀。
     *
     * @param value 原文本，可为空
     * @param prefix 前缀，可为空
     * @return 处理后的文本
     */
    public static String removePrefix(CharSequence value, CharSequence prefix) {
        return value != null && prefix != null && value.toString().startsWith(prefix.toString())
                ? value.toString().substring(prefix.length()) : toStringOrNull(value);
    }

    /**
     * 移除匹配的单个后缀。
     *
     * @param value 原文本，可为空
     * @param suffix 后缀，可为空
     * @return 处理后的文本
     */
    public static String removeSuffix(CharSequence value, CharSequence suffix) {
        return value != null && suffix != null && value.toString().endsWith(suffix.toString())
                ? value.toString().substring(0, value.length() - suffix.length()) : toStringOrNull(value);
    }

    /**
     * 补齐未出现的前缀。
     *
     * @param value 原文本，可为空
     * @param prefix 前缀，可为空
     * @return 处理后的文本
     */
    public static String addPrefixIfNot(CharSequence value, CharSequence prefix) {
        return value == null || prefix == null || value.toString().startsWith(prefix.toString())
                ? toStringOrNull(value) : prefix.toString() + value;
    }

    /**
     * 补齐未出现的后缀。
     *
     * @param value 原文本，可为空
     * @param suffix 后缀，可为空
     * @return 处理后的文本
     */
    public static String addSuffixIfNot(CharSequence value, CharSequence suffix) {
        return value == null || suffix == null || value.toString().endsWith(suffix.toString())
                ? toStringOrNull(value) : value.toString() + suffix;
    }

    /**
     * 拼接成对的文本定界符。
     *
     * @param value 内部文本，可为空
     * @param left 左侧定界符，可为空
     * @param right 右侧定界符，可为空
     * @return 包裹后的文本
     */
    public static String wrap(CharSequence value, CharSequence left, CharSequence right) {
        return nullToEmpty(left) + nullToEmpty(value) + nullToEmpty(right);
    }

    /**
     * 检查两个边界均匹配且不重叠。
     *
     * @param value 原文本，可为空
     * @param left 左侧定界符
     * @param right 右侧定界符
     * @return 两个边界均匹配时返回 true
     */
    public static boolean isWrap(CharSequence value, CharSequence left, CharSequence right) {
        return value != null && left != null && right != null && value.length() >= left.length() + right.length()
                && value.toString().startsWith(left.toString()) && value.toString().endsWith(right.toString());
    }

    /**
     * 在两个边界均匹配时移除定界符。
     *
     * @param value 原文本，可为空
     * @param left 左侧定界符
     * @param right 右侧定界符
     * @return 去除定界符后的文本或原文本
     */
    public static String unWrap(CharSequence value, CharSequence left, CharSequence right) {
        return isWrap(value, left, right) ? value.toString().substring(left.length(), value.length() - right.length())
                : toStringOrNull(value);
    }

    /**
     * 从文本中去除成对字符。
     *
     * @param value 原文本，可为空
     * @param left 左侧字符
     * @param right 右侧字符
     * @return 去除定界符后的文本或原文本
     */
    public static String unWrap(CharSequence value, char left, char right) {
        return unWrap(value, String.valueOf(left), String.valueOf(right));
    }

    /**
     * 替换最后一次出现的字面文本片段。
     *
     * @param value 原文本，可为空
     * @param search 要匹配的非空片段
     * @param replacement 替换文本，空引用按空字符串处理
     * @return 替换后的文本
     */
    public static String replaceLast(CharSequence value, CharSequence search, CharSequence replacement) {
        if (value == null || isEmpty(search)) {
            return toStringOrNull(value);
        }
        String original = value.toString();
        int index = original.lastIndexOf(search.toString());
        return index < 0 ? original : original.substring(0, index) + nullToEmpty(replacement)
                + original.substring(index + search.length());
    }

    /**
     * 将下划线文本转换为驼峰命名。
     *
     * @param value 待转换文本，可为空
     * @return 转换后的名称
     */
    public static String toCamelCase(CharSequence value) {
        return NamingCase.toCamelCase(value);
    }
}
