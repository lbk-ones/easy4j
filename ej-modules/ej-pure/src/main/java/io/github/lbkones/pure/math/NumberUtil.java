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
package io.github.lbkones.pure.math;

import io.github.lbkones.pure.text.StrUtil;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 提供数值文本校验、精确十进制运算和数值比较。整数校验直接扫描字符并检测溢出。
 * 十进制运算以 BigDecimal 表示结果，浮点参数按其十进制文本解释。工具类无共享可变状态。
 */
public final class NumberUtil {

    private static final int DEFAULT_DIVISION_SCALE = 10;

    /**
     * 通过静态方法使用数值工具。
     */
    private NumberUtil() {
    }

    /**
     * 校验十进制整数文本能否表示为 int，支持可选的正负号。
     *
     * @param value 待校验文本，可为空，不接受首尾空白
     * @return 格式及范围均有效时返回 true
     */
    public static boolean isInteger(String value) {
        return isIntegral(value, Integer.MIN_VALUE, Integer.MAX_VALUE, 10);
    }

    /**
     * 校验十进制整数文本能否表示为 long，支持可选的正负号。
     *
     * @param value 待校验文本，可为空，不接受首尾空白
     * @return 格式及范围均有效时返回 true
     */
    public static boolean isLong(String value) {
        return isIntegral(value, Long.MIN_VALUE, Long.MAX_VALUE, 18);
    }

    /**
     * 判断是否使用了可识别的数值写法，支持十进制、科学计数和带前缀的十六进制整数。
     * 十进制文本可携带 D、F 或 L 后缀，后缀只用于识别文本。
     * 该方法校验文本写法，实际转换时还需要满足目标类型的范围及指数约束。
     *
     * @param value 待校验文本，可为空，不接受首尾空白
     * @return 语法有效时返回 true
     */
    public static boolean isNumber(CharSequence value) {
        if (StrUtil.isEmpty(value)) {
            return false;
        }
        int end = value.length();
        char first = value.charAt(0);
        int index = first == '+' || first == '-' ? 1 : 0;
        if (index == end) {
            return false;
        }
        int prefix = hexPrefixLength(value, index);
        if (prefix > 0) {
            return hasOnlyDigits(value, index + prefix, end, 16);
        }
        if ("dDfFlL".indexOf(value.charAt(end - 1)) >= 0) {
            end--;
        }
        boolean hasDigit = false;
        boolean hasPoint = false;
        for (; index < end; index++) {
            char character = value.charAt(index);
            if (decimalDigit(character) >= 0) {
                hasDigit = true;
            } else if (character == '.' && !hasPoint) {
                hasPoint = true;
            } else if ((character == 'e' || character == 'E') && hasDigit) {
                int start = index + 1;
                if (start < end && (value.charAt(start) == '+' || value.charAt(start) == '-')) {
                    start++;
                }
                return hasOnlyDigits(value, start, end, 10);
            } else {
                return false;
            }
        }
        return hasDigit;
    }

    /**
     * 将数值转换为可用于精确计算的十进制数，整数直接按原数值构造。
     *
     * @param value 原数值，为空时按零处理
     * @return 十进制数，BigDecimal 实例直接复用
     * @throws NumberFormatException 原数值的文本表示无法转换时抛出，包括 NaN 与无穷大
     */
    public static BigDecimal toBigDecimal(Number value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            return BigDecimal.valueOf(value.longValue());
        }
        if (value instanceof BigInteger integer) {
            return new BigDecimal(integer);
        }
        return new BigDecimal(value.toString());
    }

    /**
     * 将文本转换为十进制数，支持十进制、科学计数和带前缀的十六进制整数。
     *
     * @param value 原数值文本，首尾空白忽略，空文本或空引用按零处理
     * @return 数值文本对应的十进制数
     * @throws NumberFormatException 非空文本无法转换或超出 BigDecimal 表示范围时抛出
     */
    public static BigDecimal toBigDecimal(String value) {
        String text = value == null ? "" : value.strip();
        return text.isEmpty() ? BigDecimal.ZERO : parseDecimal(text);
    }

    /**
     * 计算两个数的精确和，无需为两个参数创建数组。
     *
     * @param left  第一个加数，空引用按零处理
     * @param right 第二个加数，空引用按零处理
     * @return 两个值的和
     */
    public static BigDecimal add(Number left, Number right) {
        return toBigDecimal(left).add(toBigDecimal(right));
    }

    /**
     * 计算任意多个数的精确和。逐项累加并忽略空引用，保留参与运算的数值精度。
     *
     * @param numbers 加数数组，可为空或包含 null
     * @return 各数值的和，无有效加数时返回零
     */
    public static BigDecimal add(Number... numbers) {
        BigDecimal sum = null;
        if (numbers != null) {
            for (Number number : numbers) {
                if (number != null) {
                    BigDecimal decimal = toBigDecimal(number);
                    sum = sum == null ? decimal : sum.add(decimal);
                }
            }
        }
        return sum == null ? BigDecimal.ZERO : sum;
    }

    /**
     * 计算两个数的精确差。
     *
     * @param left  被减数，空引用按零处理
     * @param right 减数，空引用按零处理
     * @return 被减数减去减数后的结果
     */
    public static BigDecimal sub(Number left, Number right) {
        return toBigDecimal(left).subtract(toBigDecimal(right));
    }

    /**
     * 计算两个数的精确积。
     *
     * @param left  第一个乘数，空引用按零处理
     * @param right 第二个乘数，空引用按零处理
     * @return 两个值的积
     */
    public static BigDecimal mul(Number left, Number right) {
        return toBigDecimal(left).multiply(toBigDecimal(right));
    }

    /**
     * 使用 10 位小数和四舍五入计算除法结果。
     *
     * @param left  被除数，空引用按零处理
     * @param right 非空且非零的除数
     * @return 指定默认小数位数的商
     * @throws ArithmeticException 除数为零时抛出
     */
    public static BigDecimal div(Number left, Number right) {
        return div(left, right, DEFAULT_DIVISION_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * 使用四舍五入计算指定小数位数的商。
     *
     * @param left  被除数，空引用按零处理
     * @param right 非空且非零的除数
     * @param scale 结果的小数位数，可为负数
     * @return 指定精度的商
     * @throws ArithmeticException 除数为零或精度超限时抛出
     */
    public static BigDecimal div(Number left, Number right, int scale) {
        return div(left, right, scale, RoundingMode.HALF_UP);
    }

    /**
     * 按指定小数位数和舍入规则计算商。负小数位数按 BigDecimal 约定表示舍入至十位及更高位。
     *
     * @param left  被除数，空引用按零处理
     * @param right 非空且非零的除数
     * @param scale 结果的小数位数，可为负数
     * @param mode  非空舍入模式
     * @return 指定精度的商
     * @throws ArithmeticException 除数为零、精度超限或不允许必要舍入时抛出
     */
    public static BigDecimal div(Number left, Number right, int scale, RoundingMode mode) {
        return toBigDecimal(left).divide(toBigDecimal(Objects.requireNonNull(right, "除数")), scale, mode);
    }

    /**
     * 以四舍五入方式保留指定小数位数。
     *
     * @param value 待舍入的数值，为空时按零处理
     * @param scale 结果的小数位数，可为负数
     * @return 舍入后的数值
     */
    public static BigDecimal round(Number value, int scale) {
        return round(value, scale, RoundingMode.HALF_UP);
    }

    /**
     * 按指定小数位数和舍入规则舍入数值。
     *
     * @param value 待舍入的数值，为空时按零处理
     * @param scale 结果的小数位数，可为负数
     * @param mode  非空舍入模式
     * @return 舍入后的数值
     * @throws ArithmeticException 精度超限或舍入模式不允许精度损失时抛出
     */
    public static BigDecimal round(Number value, int scale, RoundingMode mode) {
        return toBigDecimal(value).setScale(scale, mode);
    }

    /**
     * 按实际数值大小比较有限数，不受包装类型和 BigDecimal 尾随零的影响。
     *
     * @param left  第一个非空数值
     * @param right 第二个非空数值
     * @return 第一个值较小、相等、较大时分别返回负数、零或正数
     * @throws NumberFormatException 数值没有有效十进制表示时抛出
     */
    public static int compare(Number left, Number right) {
        Objects.requireNonNull(left, "第一个数值");
        Objects.requireNonNull(right, "第二个数值");
        return toBigDecimal(left).compareTo(toBigDecimal(right));
    }

    /**
     * 判断两个有限数的实际数值是否相等，支持不同包装类型。
     *
     * @param left  第一个数值，可为空
     * @param right 第二个数值，可为空
     * @return 两个空引用或两个数值相等时返回 true
     * @throws NumberFormatException 参与比较的数值没有有效十进制表示时抛出
     */
    public static boolean equals(Number left, Number right) {
        return left == null || right == null ? left == right : compare(left, right) == 0;
    }

    /**
     * 解析统一的十进制文本格式，供 Convert 的通用数值转换共用。
     *
     * @param text 非空且已去掉首尾空白的文本
     * @return 对应的十进制数
     * @throws NumberFormatException 文本无法解析时抛出
     */
    public static BigDecimal parseDecimal(String text) {
        char first = text.charAt(0);
        int start = first == '+' || first == '-' ? 1 : 0;
        if (start < text.length()) {
            int prefix = hexPrefixLength(text, start);
            if (prefix != 0) {
                String digits = text.substring(start + prefix);
                if (digits.isEmpty() || digits.charAt(0) == '+' || digits.charAt(0) == '-') {
                    throw new NumberFormatException("无效的十六进制数 " + text);
                }
                BigDecimal decimal = new BigDecimal(new BigInteger(digits, 16));
                return first == '-' ? decimal.negate() : decimal;
            }
        }
        if (text.length() > 1 && "dDfFlL".indexOf(text.charAt(text.length() - 1)) >= 0) {
            text = text.substring(0, text.length() - 1);
        }
        return new BigDecimal(text);
    }

    /**
     * 按指定有符号范围逐位检查整数。使用负数累积以覆盖最小负数的非对称范围。
     *
     * @param value      待校验的十进制文本，可为空
     * @param min        允许的最小负数
     * @param max        允许的最大正数
     * @param safeDigits 可先在 long 中累积、再比较范围的最大常见位数
     * @return 文本可在给定范围内完整解析时返回 true
     */
    private static boolean isIntegral(String value, long min, long max, int safeDigits) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        char first = value.charAt(0);
        int index = first == '+' || first == '-' ? 1 : 0;
        if (index == value.length()) {
            return false;
        }
        long limit = first == '-' ? min : -max;
        int length = value.length();
        long result = 0;
        /*
         * 常见长度的整数可先在 long 中累积，最后一次检查目标类型范围。
         * 较长的文本需要逐位检查，以允许前导零并避免累积本身溢出。
         */
        if (length - index <= safeDigits) {
            for (; index < length; index++) {
                int digit = decimalDigit(value.charAt(index));
                if (digit < 0) {
                    return false;
                }
                result = result * 10 - digit;
            }
            return result >= limit;
        }
        long multiplyLimit = limit / 10;
        for (; index < length; index++) {
            int digit = decimalDigit(value.charAt(index));
            if (digit < 0 || result < multiplyLimit) {
                return false;
            }
            result *= 10;
            if (result < limit + digit) {
                return false;
            }
            result -= digit;
        }
        return true;
    }

    /**
     * 识别数值文本的十六进制前缀。
     *
     * @param value 非空文本
     * @param start 第一个有效字符的位置，调用方已跳过正负号
     * @return 前缀长度，未匹配时返回零
     */
    private static int hexPrefixLength(CharSequence value, int start) {
        char first = value.charAt(start);
        if (first == '#') {
            return 1;
        }
        if (first == '0' && start + 1 < value.length()) {
            char second = value.charAt(start + 1);
            if (second == 'x' || second == 'X') {
                return 2;
            }
        }
        return 0;
    }

    /**
     * 判断指定范围是否至少有一个数字且全部符合进制。
     *
     * @param value 非空待检查文本
     * @param start 范围起点，包含
     * @param end   范围终点，不包含
     * @param radix 进制，使用十进制或十六进制
     * @return 范围内容全部为有效数字时返回 true
     */
    private static boolean hasOnlyDigits(CharSequence value, int start, int end, int radix) {
        if (start >= end) {
            return false;
        }
        for (int index = start; index < end; index++) {
            char character = value.charAt(index);
            if ((radix == 10 ? decimalDigit(character) : Character.digit(character, radix)) < 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * 读取十进制数字，常见的 ASCII 字符直接计算，其余字符按 JDK 的 Unicode 规则处理。
     *
     * @param character 待识别的字符
     * @return 十进制数字，无法识别时返回负数
     */
    private static int decimalDigit(char character) {
        if (character <= 127) {
            return character >= '0' && character <= '9' ? character - '0' : -1;
        }
        return Character.digit(character, 10);
    }
}
