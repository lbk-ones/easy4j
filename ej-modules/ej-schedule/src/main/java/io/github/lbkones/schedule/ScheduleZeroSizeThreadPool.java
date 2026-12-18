/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.lbkones.schedule;

import org.quartz.simpl.ZeroSizeThreadPool;

/**
 * 工作节点沿用 Spring Boot 的调度器装配，但不提供获取和执行 Quartz 触发器的线程。
 * 任务由节点自己的工作池执行。
 */
public class ScheduleZeroSizeThreadPool extends ZeroSizeThreadPool {
    private static final int UNSPECIFIED_THREAD_COUNT = -1;

    /**
     * 兼容 Quartz 配置绑定的线程数属性，工作节点忽略该设置。
     *
     * @param count 应用传入的线程数量，不用于分配资源
     */
    public void setThreadCount(int count) {
        /*
         * 零线程池始终不创建工作线程。
         */
    }

    /**
     * 供 Quartz 在绑定阶段读取兼容属性。
     *
     * @return 固定返回 -1 表示未指定
     */
    public int getThreadCount() {
        return UNSPECIFIED_THREAD_COUNT;
    }
}
