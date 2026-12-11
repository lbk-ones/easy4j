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

/**
 * 保留旧包中的阶段计时工具入口，计时记录和 SLF4J 日志由 ej-pure 实现。
 */
public class EStopWatch extends io.github.lbkones.pure.time.EStopWatch {

    /**
     * 使用默认任务名称创建计时器并开始计时。
     */
    public EStopWatch() {
        super();
    }

    /**
     * 使用给定任务名称创建计时器并开始计时。
     *
     * @param taskName 日志中的任务名称，可为空
     */
    public EStopWatch(String taskName) {
        super(taskName);
    }
}
