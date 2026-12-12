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
package easy4j.modules.ltl.transactional;

/**
 * 处理一个本地消息主题，由应用注册为 Spring Bean。
 * 同一消息 ID 可能被多次投递，实现应使用消息 ID 做幂等处理。
 * 多个应用实例可并行处理不同消息，同一主题的消息没有全局执行顺序。
 */
public interface LocalMessageHandler {
    /**
     * 声明当前处理器的主题。每个 Spring 上下文内的主题必须唯一。
     *
     * @return 与生产者约定的非空主题
     */
    String topic();

    /**
     * 处理已提交的消息。方法正常返回后投递器才标记成功，异步调用应等待处理结果。
     *
     * @param message 非空的投递记录，包含稳定消息 ID、业务键、主题和 JSON 内容
     * @throws Exception 处理失败，投递器按该消息的预算重试或保存为死信
     */
    void handle(LocalMessage message) throws Exception;
}
