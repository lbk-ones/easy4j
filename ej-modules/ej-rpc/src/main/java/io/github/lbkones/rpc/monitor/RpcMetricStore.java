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
package io.github.lbkones.rpc.monitor;

/**
 * 接收已封存的 RPC 指标窗口和实例快照，供 JDBC、Elasticsearch、MongoDB 等后端实现。
 * 采集器只交付不可变批次。后端负责设计文档、集合或表结构，以及索引、批量写入和保留策略。
 * Spring 应用可通过自定义实现 Bean 接入其他后端，实现持有的连接和客户端由其创建方释放。
 */
public interface RpcMetricStore {
    /**
     * 保存一次上报。批次中的每个原始窗口都是该上报者对该窗口的完整记录，包含空窗口。
     * 窗口用环境、上报者和开始时间确定身份，序列维度可用于文档 ID 或存储内的复合键。
     * 实例快照用环境、服务名和实例标识确定身份，采样时间用于判断先后。
     * 成功返回表示存储已接受完整批次。部分成功时仍需抛出异常，采集器会重试同一批次，
     * 后端应通过覆盖写或稳定 ID 等机制实现幂等。
     *
     * @param batch 与调用线程隔离的不可变数据，包含原始调用窗口和实例快照
     * @throws Exception 本次上报失败，需要按原批次重试
     */
    void write(RpcMetricBatch batch) throws Exception;

    /**
     * 清理指定环境已过期的监控数据。使用 Elasticsearch 索引生命周期或 MongoDB TTL 索引时，
     * 可保留默认实现，由后端自动清理。
     *
     * @param environment 当前写入的监控环境
     * @param now 当前时间，单位为纪元毫秒
     * @throws Exception 清理未完成，需要后续重试
     */
    default void cleanup(String environment, long now) throws Exception {
    }
}
