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

import io.github.lbkones.pure.math.NumberUtil;
import io.github.lbkones.pure.text.StrUtil;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 实现 Convert 的英文、中文数字和人民币金额表示。所有操作基于不可变数字，
 * 小数金额按人民币分舍入，中文整数按照十进制组和数量级处理。
 */
final class ConvertNumberText {
    private static final String[] EN_SMALL = {"ZERO", "ONE", "TWO", "THREE", "FOUR", "FIVE", "SIX", "SEVEN", "EIGHT",
            "NINE", "TEN", "ELEVEN", "TWELVE", "THIRTEEN", "FOURTEEN", "FIFTEEN", "SIXTEEN", "SEVENTEEN",
            "EIGHTEEN", "NINETEEN"};
    private static final String[] EN_TENS = {"", "", "TWENTY", "THIRTY", "FORTY", "FIFTY", "SIXTY", "SEVENTY",
            "EIGHTY", "NINETY"};
    private static final String[] EN_GROUPS = {"", "THOUSAND", "MILLION", "BILLION", "TRILLION", "QUADRILLION",
            "QUINTILLION", "SEXTILLION", "SEPTILLION", "OCTILLION", "NONILLION", "DECILLION"};
    private static final String CN_NORMAL = "零一二三四五六七八九";
    private static final String CN_FINANCIAL = "零壹贰叁肆伍陆柒捌玖";
    private static final String[] CN_GROUPS = {"", "万", "亿", "万亿", "京"};
    private static final BigInteger THOUSAND = BigInteger.valueOf(1_000);
    private static final BigInteger TEN_THOUSAND = BigInteger.valueOf(10_000);

    /**
     * 通过静态方法处理数字文本。
     */
    private ConvertNumberText() {
    }

    /**
     * 将数值以千进位的英文数字表示，币值后半段读取两位小数。
     *
     * @param value 原数值，可为空
     * @return 英文金额表示，空值返回空字符串
     * @throws ArithmeticException 整数超出可命名的数量级时抛出
     */
    static String english(Number value) {
        if (value == null) {
            return "";
        }
        BigDecimal original = limitDigits(NumberUtil.toBigDecimal(value), EN_GROUPS.length * 3);
        BigDecimal amount = original.abs().setScale(2, RoundingMode.DOWN);
        BigInteger whole = amount.toBigInteger();
        StringBuilder words = new StringBuilder();
        if (original.signum() < 0) {
            words.append("MINUS ");
        }
        if (whole.signum() == 0) {
            words.append(EN_SMALL[0]);
        } else {
            String[] groups = new String[EN_GROUPS.length];
            int count = 0;
            while (whole.signum() != 0) {
                BigInteger[] section = whole.divideAndRemainder(THOUSAND);
                int group = section[1].intValue();
                if (group != 0) {
                    String word = englishGroup(group);
                    groups[count] = count == 0 ? word : word + " " + EN_GROUPS[count];
                }
                whole = section[0];
                count++;
            }
            for (int index = count - 1; index >= 0; index--) {
                if (groups[index] != null) {
                    words.append(groups[index]).append(' ');
                }
            }
            words.setLength(words.length() - 1);
        }
        int cents = amount.remainder(BigDecimal.ONE).movePointRight(2).intValue();
        return words + " AND CENTS " + (cents == 0 ? "" : englishGroup(cents)) + " ONLY";
    }

    /**
     * 格式化一个三位英文数字组。
     *
     * @param value 1 至 999 的组内整数
     * @return 组内数字读法
     */
    private static String englishGroup(int value) {
        String hundreds = value < 100 ? "" : EN_SMALL[value / 100] + " HUNDRED";
        int remainder = value % 100;
        if (remainder == 0) {
            return hundreds;
        }
        String tail = remainder < 20 ? EN_SMALL[remainder]
                : EN_TENS[remainder / 10] + (remainder % 10 == 0 ? "" : " " + EN_SMALL[remainder % 10]);
        return hundreds.isEmpty() ? tail : hundreds + " " + tail;
    }

    /**
     * 使用千或万为单位展示较大的正整数。
     *
     * @param value 非空数值，先按长整数读取
     * @return 数字文本，较大的正整数带 k 或 w 后缀
     */
    static String compact(Number value) {
        long integer = Objects.requireNonNull(value, "数值").longValue();
        if (integer < 1_000) {
            return Long.toString(integer);
        }
        int scale = integer < 10_000 ? 3 : 4;
        return BigDecimal.valueOf(integer, scale).setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString() + (scale == 3 ? "k" : "w");
    }

    /**
     * 将数值表示为中文数字或财务金额，并在组间补足缺失位上的零。
     *
     * @param input 非空数值
     * @param financial 是否采用中文财务大写数字
     * @param money 是否使用元、角、分标记
     * @return 中文表示
     * @throws ArithmeticException 整数超出可命名的数量级时抛出
     */
    static String chinese(BigDecimal input, boolean financial, boolean money) {
        BigDecimal rounded = limitDigits(input, CN_GROUPS.length * 4).setScale(2, RoundingMode.HALF_UP);
        limitDigits(rounded, CN_GROUPS.length * 4);
        BigDecimal absolute = rounded.abs();
        BigInteger whole = absolute.toBigInteger();
        int cents = absolute.remainder(BigDecimal.ONE).movePointRight(2).intValue();
        String digits = financial ? CN_FINANCIAL : CN_NORMAL;
        StringBuilder result = new StringBuilder();
        if (rounded.signum() < 0) {
            result.append('负');
        }
        if (whole.signum() > 0 || !money || cents == 0) {
            appendChineseInteger(result, whole, digits, financial ? " 拾佰仟" : " 十百千");
            if (money) {
                result.append('元');
            }
        }
        if (cents == 0) {
            if (money) {
                result.append('整');
            }
        } else if (money) {
            if (cents >= 10) {
                result.append(digits.charAt(cents / 10)).append('角');
            } else if (whole.signum() > 0) {
                result.append('零');
            }
            if (cents % 10 != 0) {
                result.append(digits.charAt(cents % 10)).append('分');
            }
        } else {
            result.append('点').append(digits.charAt(cents / 10));
            if (cents % 10 != 0) {
                result.append(digits.charAt(cents % 10));
            }
        }
        return result.toString();
    }

    /**
     * 按万进位拆分整数。相邻非零组间有空组，或低位组不足四位时补零。
     *
     * @param output 输出目标
     * @param whole 非负整数部分
     * @param digits 使用的数字表
     * @param units 组内的十、百、千单位表
     */
    private static void appendChineseInteger(StringBuilder output, BigInteger whole, String digits, String units) {
        if (whole.signum() == 0) {
            output.append('零');
            return;
        }
        int[] groups = new int[CN_GROUPS.length];
        int size = 0;
        while (whole.signum() > 0) {
            BigInteger[] section = whole.divideAndRemainder(TEN_THOUSAND);
            groups[size++] = section[1].intValue();
            whole = section[0];
        }
        boolean gap = false;
        for (int index = size - 1; index >= 0; index--) {
            if (groups[index] == 0) {
                gap = true;
                continue;
            }
            if (index < size - 1 && (gap || groups[index] < 1_000)) {
                output.append('零');
            }
            appendChineseGroup(output, groups[index], digits, units);
            output.append(CN_GROUPS[index]);
            gap = false;
        }
    }

    /**
     * 写出四位内的中文数字，省略起始和结束空位。
     *
     * @param output 输出目标
     * @param group 1 至 9999 的组内数值
     * @param digits 使用的数字表
     * @param units 组内单位表
     */
    private static void appendChineseGroup(StringBuilder output, int group, String digits, String units) {
        int divisor = 1_000;
        boolean wroteDigit = false;
        boolean gap = false;
        for (int place = 3; place >= 0; place--) {
            int digit = group / divisor % 10;
            if (digit == 0) {
                gap = wroteDigit;
            } else {
                if (gap) {
                    output.append('零');
                }
                output.append(digits.charAt(digit));
                if (place > 0) {
                    output.append(units.charAt(place));
                }
                wroteDigit = true;
                gap = false;
            }
            divisor /= 10;
        }
    }

    /**
     * 解析中文整数或财务大写整数，支持常用的末位省略写法。
     *
     * @param value 非空文本，首尾空白忽略
     * @return 无精度损失的整数
     * @throws IllegalArgumentException 发现非法字符、连续非零数字或单位顺序错误时抛出
     */
    static BigInteger parseInteger(String value) {
        String text = Objects.requireNonNull(value, "中文数值").strip();
        if (text.isEmpty()) {
            return BigInteger.ZERO;
        }
        boolean negative = text.charAt(0) == '负' || text.charAt(0) == '負' || text.charAt(0) == '-';
        BigInteger amount = BigInteger.ZERO;
        BigInteger lastGroup = null;
        int section = 0;
        int previousUnit = 10_000;
        int pending = -1;
        boolean explicitZero = false;
        int start = negative ? 1 : 0;
        if (start == text.length()) {
            throw badChinese(text);
        }
        for (int index = start; index < text.length(); index++) {
            char character = text.charAt(index);
            int digit = chineseDigit(character);
            if (digit >= 0) {
                if (pending >= 0) {
                    throw badChinese(text);
                }
                if (digit == 0) {
                    explicitZero = true;
                } else {
                    pending = digit;
                }
                continue;
            }
            int place = switch (character) {
                case '十', '拾' -> 10;
                case '百', '佰' -> 100;
                case '千', '仟' -> 1_000;
                default -> 0;
            };
            if (place != 0) {
                if (place >= previousUnit || pending < 0 && place != 10) {
                    throw badChinese(text);
                }
                section += (pending < 0 ? 1 : pending) * place;
                pending = -1;
                previousUnit = place;
                explicitZero = false;
                continue;
            }
            int exponent = switch (character) {
                case '万', '萬' -> 4;
                case '亿', '億' -> 8;
                case '兆' -> 12;
                case '京' -> 16;
                default -> 0;
            };
            if (exponent == 4 && index + 1 < text.length()
                    && (text.charAt(index + 1) == '亿' || text.charAt(index + 1) == '億')) {
                exponent = 12;
                index++;
            }
            if (exponent == 0) {
                throw badChinese(text);
            }
            BigInteger scale = BigInteger.TEN.pow(exponent);
            int group = pending < 0 ? section : section + pending;
            if (group == 0 || lastGroup != null && scale.compareTo(lastGroup) >= 0) {
                throw badChinese(text);
            }
            amount = amount.add(scale.multiply(BigInteger.valueOf(group)));
            lastGroup = scale;
            section = 0;
            previousUnit = 10_000;
            pending = -1;
            explicitZero = false;
        }
        if (pending >= 0 && section == 0 && lastGroup != null && !explicitZero) {
            amount = amount.add(lastGroup.divide(BigInteger.TEN).multiply(BigInteger.valueOf(pending)));
        } else {
            if (pending >= 0) {
                section += pending * (explicitZero || previousUnit == 10_000 ? 1 : previousUnit / 10);
            }
            amount = amount.add(BigInteger.valueOf(section));
        }
        return negative ? amount.negate() : amount;
    }

    /**
     * 解析人民币金额，校验元、角、分顺序，支持传统用字以及负金额。
     *
     * @param value 中文金额，可为空
     * @return 以元为单位且固定两位小数的结果，空白时返回 null
     */
    static BigDecimal parseMoney(String value) {
        if (StrUtil.isBlank(value)) {
            return null;
        }
        String text = value.strip();
        boolean negative = text.startsWith("负") || text.startsWith("負") || text.startsWith("-");
        int start = negative ? 1 : 0;
        int previousUnit = 1000;
        BigInteger cents = BigInteger.ZERO;
        for (int index = start; index < text.length(); index++) {
            char character = text.charAt(index);
            int unit = switch (character) {
                case '元', '圆', '圓' -> 100;
                case '角' -> 10;
                case '分' -> 1;
                default -> 0;
            };
            if (unit > 0) {
                if (unit >= previousUnit || start == index) {
                    throw badChinese(value);
                }
                BigInteger part = parseInteger(text.substring(start, index));
                if (part.signum() < 0 || unit < 100 && part.compareTo(BigInteger.TEN) >= 0) {
                    throw badChinese(value);
                }
                cents = cents.add(part.multiply(BigInteger.valueOf(unit)));
                previousUnit = unit;
                start = index + 1;
            }
        }
        if (start < text.length()) {
            String tail = text.substring(start);
            if (previousUnit == 1000 && (tail.equals("零") || tail.equals("〇"))) {
                return BigDecimal.ZERO.setScale(2);
            }
            if (!(previousUnit < 1000 && ("整".equals(tail) || "正".equals(tail)))) {
                throw badChinese(value);
            }
        } else if (previousUnit == 1000) {
            throw badChinese(value);
        }
        return new BigDecimal(negative ? cents.negate() : cents, 2);
    }

    /**
     * 识别常用简体、财务大写及繁体数字。
     *
     * @param character 待识别的字符
     * @return 数字值，无法识别时返回 -1
     */
    private static int chineseDigit(char character) {
        int digit = CN_NORMAL.indexOf(character);
        if (digit >= 0) {
            return digit;
        }
        return switch (character) {
            case '〇' -> 0;
            case '两', '兩', '貳', '弐' -> 2;
            case '參', '弎' -> 3;
            case '陸' -> 6;
            default -> CN_FINANCIAL.indexOf(character);
        };
    }

    /**
     * 在计算和分组前限制整数位数，避免极端指数造成不必要的大数分配。
     *
     * @param value 原十进制数
     * @param maxDigits 可以表示的最多整数位数
     * @return 原值
     * @throws ArithmeticException 整数超出可表示范围时抛出
     */
    private static BigDecimal limitDigits(BigDecimal value, int maxDigits) {
        if (value.signum() == 0) {
            return BigDecimal.ZERO;
        }
        if ((long) value.precision() - value.scale() > maxDigits) {
            throw new ArithmeticException("数字整数部分超过 " + maxDigits + " 位");
        }
        /*
         * 极小数在该工具保留的两位小数内必定为零，无需计算巨大的十的幂。
         */
        return (long) value.precision() - value.scale() < -2 ? BigDecimal.ZERO : value;
    }

    /**
     * 生成包含原文本的中文数值错误。
     *
     * @param text 出现格式错误的原文本
     * @return 供调用方抛出的异常
     */
    private static IllegalArgumentException badChinese(String text) {
        return new IllegalArgumentException("无效中文数值 " + text);
    }
}
