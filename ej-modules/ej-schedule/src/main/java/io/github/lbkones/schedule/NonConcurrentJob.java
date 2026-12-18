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
package io.github.lbkones.schedule;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.PersistJobDataAfterExecution;

/**
 * 按任务键在本地和 JDBC 集群内串行执行。
 * 分发时等待完成回调或执行超时再释放 Quartz 对该任务键的互斥约束。
 */
@DisallowConcurrentExecution
public class NonConcurrentJob extends RoutingJob {

    /**
     * 同时要求串行和保存状态的任务，由 Quartz 写回本地执行后更新的任务数据。
     */
    @PersistJobDataAfterExecution
    public static class Persisting extends NonConcurrentJob {
    }
}
