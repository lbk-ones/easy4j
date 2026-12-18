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
package io.github.lbkones.base.properties;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import lombok.Data;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 请求日志的采集、写入和清理配置。
 */
@Data
public class EjLogProperties {
    /**
     * 写库方式，sync 保留开始时插入，async 在请求完成后批量插入。
     */
    private String writeMode = "async";
    /**
     * 异步模式下普通成功请求的保留比例。
     */
    private double sampleRate = 1.0;
    /**
     * 慢请求阈值，达到阈值的记录不参与采样。
     */
    private long slowMillis = 1000;
    /**
     * 序列化后的请求参数大小上限，单位为字节。
     */
    private int maxParameterBytes = 16384;
    /**
     * 路径规则按配置顺序匹配，include-unannotated 控制是否采集无注解的接口。
     */
    private List<Map<String, String>> rules = new ArrayList<>();
    private Batch batch = new Batch();
    private Executor executor = new Executor();
    private Cleanup cleanup = new Cleanup();

    @Data
    public static class Batch {
        /**
         * 待写入队列容量。
         */
        private int queueSize = 10000;
        /**
         * 每次批量写入的最大记录数。
         */
        private int size = 100;
        /**
         * 等待聚合记录的最长时间，单位为毫秒。
         */
        private long flushMillis = 1000;
    }

    @Data
    public static class Executor {
        /**
         * 同步模式下完成日志更新线程池的核心线程数。
         */
        private int coreSize = 2;
        /**
         * 完成日志更新线程池的最大线程数。
         */
        private int maxSize = 4;
        /**
         * 完成日志更新线程池的队列容量。
         */
        private int queueSize = 500;
    }

    @Data
    public static class Cleanup {
        /**
         * 是否启用定时清理。
         */
        private boolean enabled = true;
        /**
         * 清理任务的执行时间。
         */
        private String cron = "0 0 2 * * *";
        /**
         * 执行清理和计算保留期时使用的时区。
         */
        private String zone = ZoneId.systemDefault().getId();
        /**
         * 日志保留的自然日天数。
         */
        private int retentionDays = 7;
        /**
         * 单次删除的最大记录数。
         */
        private int batchSize = 500;
        /**
         * 每轮清理的最大批次数。
         */
        private int maxBatches = 20;
    }

    /**
     * 从当前绑定的 Easy4j 环境读取请求日志配置。
     *
     * @return 本次环境对应的请求日志配置
     */
    public static EjLogProperties current() {
        if (Easy4j.currentEnvironment() == null) {
            return new EjLogProperties();
        }
        return Easy4j.getEjSysProperties().getRequestLog();
    }

    /**
     * 兼容原有 easy4j.db-request-log-enable 全局开关。
     */
    public static boolean isDbRequestLogEnabled() {
        return Boolean.TRUE.equals(Easy4j.getProperty(SysConstant.EASY4J_ENABLE_DB_REQUEST_LOG, Boolean.class));
    }

    /**
     * 兼容原有 easy4j.operate-log-enable 全局开关。
     */
    public static boolean isOperateLogEnabled() {
        return Boolean.TRUE.equals(Easy4j.getProperty(SysConstant.EASY4J_ENABLE_OPERATE_LOG, Boolean.class));
    }
}
