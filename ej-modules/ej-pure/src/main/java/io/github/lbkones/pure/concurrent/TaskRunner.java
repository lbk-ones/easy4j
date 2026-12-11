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
package io.github.lbkones.pure.concurrent;

/**
 * 接收业务数据的任务回调。执行线程及任务生命周期由调用该回调的执行器决定。
 *
 * @param <T> 任务数据类型
 */
@FunctionalInterface
public interface TaskRunner<T> {

    /**
     * 执行给定数据对应的任务。
     *
     * @param data 任务数据，是否允许为空由业务实现决定
     */
    void run(T data);

}
