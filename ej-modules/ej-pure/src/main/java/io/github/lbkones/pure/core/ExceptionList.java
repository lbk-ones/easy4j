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
package io.github.lbkones.pure.core;

import java.util.ArrayList;

/**
 * 保存并按列表顺序拼接异常信息，适用于把多条校验消息合并为一行。
 * 写入及遍历的线程使用约束与 ArrayList 一致，由调用方负责同步。
 *
 * @param <E> 消息或可转换为消息的元素类型
 * @author bokun.li
 * @date 2025-05
 */
public class ExceptionList<E> extends ArrayList<E> {

    private static final long serialVersionUID = -694749170467810026L;

    /**
     * 创建可修改的空消息列表。
     */
    public ExceptionList() {
    }

    /**
     * 按列表顺序连接元素的字符串表示，以逗号分隔消息。
     *
     * @return 拼接后的文本，列表无元素时返回空字符串
     * @throws NullPointerException 列表中含有 null 元素时抛出
     */
    @Override
    public String toString() {
        StringBuilder result = new StringBuilder();
        for (E element : this) {
            result.append(element.toString()).append(',');
        }
        if (result.length() > 0) {
            result.setLength(result.length() - 1);
        }
        return result.toString();
    }

}
