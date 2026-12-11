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
package easy4j.infra.common.utils.lambda;

/**
 * 保留旧包中的可序列化函数类型，仍可直接接收 Lambda 表达式和方法引用。
 *
 * @param <T> 输入值类型
 * @param <R> 返回值类型
 */
@FunctionalInterface
public interface SFunction<T, R> extends io.github.lbkones.pure.bean.SFunction<T, R> {
}
