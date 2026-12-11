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

import net.sourceforge.pinyin4j.PinyinHelper;
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat;
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType;
import net.sourceforge.pinyin4j.format.HanyuPinyinVCharType;
import net.sourceforge.pinyin4j.format.exception.BadHanyuPinyinOutputFormatCombination;

/**
 * 使用项目拼音字典转换汉字，沿用第一读音，标点和非汉字按原样保留。
 */
public final class PinyinUtil {
    private static final HanyuPinyinOutputFormat FORMAT = format();

    /**
     * 通过静态方法使用拼音工具。
     */
    private PinyinUtil() {
    }

    /**
     * 获取各字首字母。
     *
     * @param text 原文本，可为空
     * @param separator 字间分隔符
     * @return 拼音首字母文本
     */
    public static String getFirstLetter(String text, String separator) {
        return transform(text, separator, true);
    }

    /**
     * 使用空格分隔汉字拼音。
     *
     * @param text 原文本，可为空
     * @return 拼音文本
     */
    public static String getPinyin(String text) {
        return transform(text, " ", false);
    }

    /**
     * 逐个读取字符的字典读音。
     *
     * @param text 原文本，可为空
     * @param separator 分隔符
     * @param initials 是否仅保留字首字母
     * @return 转换结果
     */
    private static String transform(String text, String separator, boolean initials) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        StringBuilder result = new StringBuilder(text.length());
        try {
            for (int index = 0; index < text.length(); index++) {
                if (index > 0) {
                    result.append(separator);
                }
                char value = text.charAt(index);
                String[] pinyin = PinyinHelper.toHanyuPinyinStringArray(value, FORMAT);
                if (pinyin == null || pinyin.length == 0) {
                    result.append(value);
                } else if (initials) {
                    result.append(pinyin[0].charAt(0));
                } else {
                    result.append(pinyin[0]);
                }
            }
            return result.toString();
        } catch (BadHanyuPinyinOutputFormatCombination failure) {
            throw new IllegalStateException("拼音格式配置无效", failure);
        }
    }

    /**
     * 初始化不带声调且使用 v 的字典输出格式。
     *
     * @return 可私有复用的格式对象
     */
    private static HanyuPinyinOutputFormat format() {
        HanyuPinyinOutputFormat format = new HanyuPinyinOutputFormat();
        format.setToneType(HanyuPinyinToneType.WITHOUT_TONE);
        format.setVCharType(HanyuPinyinVCharType.WITH_V);
        return format;
    }
}
