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
package io.github.lbkones.config.httpnacos;

import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * ==================== 核心接口 ====================
 */

/**
 * 配置监听策略接口 - 抽象不同版本的监听逻辑
 */
public interface ConfigListenerStrategy {
    
    /**
     * 启动监听
     */
    void startListening(String dataId, String group, ConfigChangeCallback callback) throws Exception;
    
    /**
     * 停止监听
     */
    void stopListening(String dataId, String group);
    
    /**
     * 获取策略名称
     */
    String getStrategyName();
}
