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

import java.security.SecureRandom;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 提供应用常用随机值。随机字符串使用安全随机源，数值分布使用线程独立随机源。
 */
public final class RandomUtil {
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 通过静态入口产生随机值。
     */
    private RandomUtil() {
    }

    /**
     * 产生指定区间内随机整数。
     *
     * @param start 起始值，包含
     * @param end 结束值，不包含
     * @return 区间内随机值
     */
    public static int randomInt(int start, int end) {
        return ThreadLocalRandom.current().nextInt(start, end);
    }

    /**
     * 产生随机长整数。
     *
     * @return 任意有符号长整数
     */
    public static long randomLong() {
        return ThreadLocalRandom.current().nextLong();
    }

    /**
     * 产生包含小写拉丁字母和数字的随机文本。
     *
     * @param length 长度，至少为零
     * @return 指定长度的文本
     */
    public static String randomString(int length) {
        if (length < 0) {
            throw new IllegalArgumentException("随机文本长度不能为负数");
        }
        char[] result = new char[length];
        for (int index = 0; index < result.length; index++) {
            result[index] = ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length()));
        }
        return new String(result);
    }
}
