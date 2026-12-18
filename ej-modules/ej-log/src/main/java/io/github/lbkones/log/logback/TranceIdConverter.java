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
package io.github.lbkones.log.logback;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * 为没有链路插件的文本日志提供占位符。转换器不保存事件和线程状态。
 *
 * @author bokun.li
 * @date 2025-05
 */
public class TranceIdConverter extends ClassicConverter {

    /**
     * 保留文本模板中的链路位置，不创建或修改请求标识。
     *
     * @param iLoggingEvent 当前日志事件，占位转换无需读取事件内容
     * @return 表示没有链路标识的空方括号
     */
    @Override
    public String convert(ILoggingEvent iLoggingEvent) {
        return "[]";
    }
}
