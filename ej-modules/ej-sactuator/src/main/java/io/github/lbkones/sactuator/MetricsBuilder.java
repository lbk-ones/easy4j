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
package io.github.lbkones.sactuator;


import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;

/**
 * 指标构建器
 * 时间指标，指数指标
 * @author bokun.li
 * @date 2025/9/18
 */
public interface MetricsBuilder {

    /**
     * 构建counter指标
     * @param name 指标名称
     * @param desc 指标描述
     * @param tags 指标tag
     * @return io.micrometer.core.instrument.Counter
     */
    Counter buildCounter(String name, String desc, Iterable<Tag> tags);

    /**
     * 构建Timer指标
     * @param name 指标名称
     * @param desc 指标描述
     * @param tags 指标tag
     * @return io.micrometer.core.instrument.Timer
     */
    Timer buildTimer(String name, String desc, Iterable<Tag> tags);


    /**
     * 根据name获取Counter指标
     * @param name
     * @return
     */
    Counter getCounter(String name);


    /**
     *
     * @param name
     * @return
     */
    Timer getTimer(String name);

}
