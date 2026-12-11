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

import java.time.format.DateTimeFormatter;

/**
 * 集中定义常见易读日期和日期时间格式。
 */
public final class DatePattern {
    public static final String NORM_DATE_PATTERN = "yyyy-MM-dd";
    public static final String NORM_DATETIME_PATTERN = "yyyy-MM-dd HH:mm:ss";
    public static final String NORM_DATETIME_MS_PATTERN = "yyyy-MM-dd HH:mm:ss.SSS";
    public static final DateTimeFormatter NORM_DATETIME_FORMATTER = LocalDateTimeUtil.formatter(NORM_DATETIME_PATTERN);

    /**
     * 通过静态常量使用日期格式。
     */
    private DatePattern() {
    }
}
