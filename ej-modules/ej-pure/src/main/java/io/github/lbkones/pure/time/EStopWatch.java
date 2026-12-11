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
package io.github.lbkones.pure.time;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * 记录一个任务的起始时间和各阶段结束时间，并可通过 SLF4J 输出耗时。
 * 所有时间以毫秒为单位，读写通过同一把锁保护，重启任务会丢弃此前的阶段记录。
 *
 * @author bokun.li
 * @date 2025-06-03 21:32:33
 */
public class EStopWatch {
    private static final Logger LOGGER = LoggerFactory.getLogger("easy4j.infra.common.utils.EStopWatch");

    private final List<Long> timestamps = new ArrayList<>();
    private final List<String> stepNames = new ArrayList<>();
    private final Object lock = new Object();

    private String taskName;

    /**
     * 使用默认任务名称创建计时器并记录起始时间。
     */
    public EStopWatch() {
        startTask("estop-start-first");
    }

    /**
     * 使用指定任务名称创建计时器并记录起始时间。
     *
     * @param taskName 日志中的任务名称，可为空
     */
    public EStopWatch(String taskName) {
        startTask(taskName);
    }

    /**
     * 清除上一次任务的阶段记录，并将当前时间设为新任务的起始时间。
     *
     * @param taskName 新任务名称，可为空
     */
    public void startTask(String taskName) {
        synchronized (lock) {
            this.taskName = taskName;
            timestamps.clear();
            stepNames.clear();
            timestamps.add(System.currentTimeMillis());
        }
    }

    /**
     * 记录一个阶段的结束，计算与上一阶段的时间间隔
     *
     * @param stepName 要记录的阶段名称，可为空
     * @return 距上一次记录的毫秒数，计时器尚未初始化时返回零
     */
    public long step(String stepName) {
        synchronized (lock) {
            if (timestamps.isEmpty()) {
                return 0L;
            }
            long currentTime = System.currentTimeMillis();
            long previousTime = timestamps.get(timestamps.size() - 1);
            stepNames.add(stepName);
            timestamps.add(currentTime);
            return currentTime - previousTime;
        }

    }

    /**
     * 获取所有阶段的耗时日志
     *
     * @return 阶段耗时列表（格式："阶段名称: 耗时 ms"）
     */
    public List<String> getLog() {
        synchronized (lock) {
            List<String> messages = new ArrayList<>(stepNames.size());
            for (int index = 0; index < stepNames.size(); index++) {
                long elapsed = timestamps.get(index + 1) - timestamps.get(index);
                messages.add(stepNames.get(index) + ": " + elapsed + " ms");
            }
            return messages;
        }
    }

    /**
     * 快照当前任务及其阶段，并使用同一个日志类别输出任务总耗时和各阶段耗时。
     */
    public void prettyPrint() {
        String summary;
        List<String> messages;
        /*
         * 在同一把锁内获取任务和阶段快照，释放锁后再写日志。
         */
        synchronized (lock) {
            summary = "[" + taskName + "]计时日志（总耗时：" + getTotalTime() + " ms）";
            messages = getLog();
        }
        LOGGER.info(summary);
        for (String message : messages) {
            LOGGER.info("- {}", message);
        }
    }

    /**
     * 取得从当前任务开始到调用时已经经过的时间。
     *
     * @return 总耗时（毫秒）
     */
    public long getTotalTime() {
        synchronized (lock) {
            return timestamps.isEmpty() ? 0L : System.currentTimeMillis() - timestamps.get(0);
        }
    }
}
