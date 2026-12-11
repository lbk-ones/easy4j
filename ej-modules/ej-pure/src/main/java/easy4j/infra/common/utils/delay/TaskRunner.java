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
package easy4j.infra.common.utils.delay;

/**
 * 保留旧包中的任务回调类型，行为与 ej-pure 的任务回调一致。
 *
 * @param <T> 任务数据类型
 */
@FunctionalInterface
public interface TaskRunner<T> extends io.github.lbkones.pure.concurrent.TaskRunner<T> {
}
