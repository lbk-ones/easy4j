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
 * 保留同一类加载器内的共享延时执行器入口，使用方可通过实例的 shutdown 方法结束其生命周期。
 */
public class DelayExecutor {

    public final static DelayTaskExecutor instance = new DelayTaskExecutor();

    /**
     * 保留原类的公开无参构造器，执行器实例仍由类加载器共享。
     */
    public DelayExecutor() {
    }
}
