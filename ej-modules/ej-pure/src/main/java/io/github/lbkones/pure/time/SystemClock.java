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

import java.sql.Timestamp;

/**
 * 提供系统墙钟时间，适用于时间戳及日志。系统校时可能影响返回值的前后顺序，计算耗时使用 nanoTime。
 */
public final class SystemClock {
    /**
     * 通过静态方法读取时间。
     */
    private SystemClock() {
    }

    /**
     * 读取当前系统墙钟毫秒数。
     *
     * @return 从 Unix 纪元起算的毫秒数
     */
    public static long now() {
        return System.currentTimeMillis();
    }

    /**
     * 获取用于计算耗时的单调时钟读数。
     *
     * @return JVM 单调时钟读数，单位为纳秒
     */
    public static long nanoTime() {
        return System.nanoTime();
    }

    /**
     * 用系统时区表示当前系统时间。
     *
     * @return JDBC 时间戳格式的字符串
     */
    public static String nowDate() {
        return new Timestamp(now()).toString();
    }
}
