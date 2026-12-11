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
package easy4j.module.datasource.dynamic;

import easy4j.infra.context.DataSourceContextHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.lang.Nullable;

/**
 * 继承 AbstractRoutingDataSource，重写数据源路由逻辑
 */
@Slf4j
public class DynamicDataSource extends AbstractRoutingDataSource {

    /**
     * 核心方法：返回当前线程绑定的数据源标识，实现动态路由
     */
    @Override
    @Nullable
    protected Object determineCurrentLookupKey() {
        String dataSourceKey = DataSourceContextHolder.getDataSourceKey();
        if (log.isDebugEnabled()) {
            log.debug("【current thread " + Thread.currentThread().getId() + " 】change datasource to：" + dataSourceKey);
        }
        return dataSourceKey;
    }
}