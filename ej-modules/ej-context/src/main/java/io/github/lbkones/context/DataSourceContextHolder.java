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
package io.github.lbkones.context;

/**
 * 数据源上下文（适配自定义数据源标识）
 */
public class DataSourceContextHolder {

    public static final String DEFAULT_KEY = "$easy4j_default";

    // 线程隔离的数据源标识存储
    private static final ThreadLocal<String> CONTEXT_HOLDER = new InheritableThreadLocal<>();

    /**
     * 设置当前线程的数据源标识
     */
    public static void setDataSourceKey(String key) {
        CONTEXT_HOLDER.set(key);
    }

    /**
     * 获取当前线程的数据源标识（无则返回默认）
     */
    public static String getDataSourceKey() {
        return CONTEXT_HOLDER.get() == null ? DEFAULT_KEY : CONTEXT_HOLDER.get();
    }

    /**
     * 清除当前线程的数据源标识
     */
    public static void clearDataSourceKey() {
        CONTEXT_HOLDER.remove();
    }
}