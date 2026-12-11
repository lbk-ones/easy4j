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
package easy4j.infra.common.utils;

import io.github.lbkones.pure.text.StrUtil;

/**
 * 保留旧包中的正则转义入口，逐字符转义规则由 ej-pure 的 StrUtil 维护。
 */
public class RegexEscapeUtils {

    /**
     * 保留旧类的公开无参构造器。
     */
    public RegexEscapeUtils() {
    }

    /**
     * 转义文本中原本具有正则含义的字符。
     *
     * @param input 待转义文本，可为空
     * @return 转义后的文本，空引用和空字符串原样返回
     */
    public static String escapeRegex(String input) {
        return StrUtil.escapeRegex(input);
    }
}
