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
package io.github.lbkones.pure.jdbc;

import io.github.lbkones.pure.text.StrUtil;

/**
 * 为已有调用保留仅接受 JDBC 地址的驱动识别入口。新代码通过 {@link SqlType} 统一解析，
 * 无需引入 Spring Boot 或在当前进程中安装对应驱动。
 */
public final class JdbcUrlUtil {
    /**
     * 通过静态方法识别驱动。
     */
    private JdbcUrlUtil() {
    }

    /**
     * 从 JDBC URL 提取驱动类型，不尝试连接数据库。
     *
     * @param url 数据库 JDBC URL，可为空
     * @return 驱动类名，未知时返回 null
     */
    public static String identifyDriver(String url) {
        return StrUtil.startWithIgnoreCase(url, SqlType.JDBC_PREFIX)
                ? SqlType.getDriverClassNameByUrl(url) : null;
    }
}
