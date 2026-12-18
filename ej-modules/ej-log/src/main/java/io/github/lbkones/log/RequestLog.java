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
package io.github.lbkones.log;

import java.lang.annotation.*;

/**
 * 按接口配置采集 HTTP 请求日志。设置 {@code easy4j.disabled.db.autoddl=true} 时，
 * 跳过采集、打印和数据库写入，路径规则也不会触发记录。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Target({ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequestLog {

    /**
     * 是否写入数据库，关闭时输出到应用日志。
     */
    boolean writeToDb() default true;

    String tag() default "";

    String tagDesc() default "";
}
