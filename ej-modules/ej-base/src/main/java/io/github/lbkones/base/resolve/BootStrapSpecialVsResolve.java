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
package io.github.lbkones.base.resolve;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.system.SysConstant;
import java.security.InvalidParameterException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 引导阶段特殊参数对照
 */
public class BootStrapSpecialVsResolve extends MapStringObjectAbstractResolve {
    /**
     * 转换引导阶段的 Easy4j 配置，在原映射中写入 Redis、端口、服务名和数据源等 Spring 属性。
     *
     * @param mapProperties 用于读取原始键并保存派生属性的映射
     * @param p 解析器接口保留的上下文参数
     * @return 追加派生属性后的原映射
     */
    @Override
    public Map<String, Object> handler(Map<String, Object> mapProperties, String p) {
        Set<String> setCopy = new HashSet<>(mapProperties.keySet());
        RedisPropertiesResolve redisPropertiesResolve = new RedisPropertiesResolve();
        redisPropertiesResolve.handler(mapProperties, mapProperties);
        for (String key : setCopy) {
            Object o = mapProperties.get(key);
            switch (key) {
                case SysConstant.EASY4J_SERVER_PORT:
                    try {
                        Integer port = Integer.parseInt(o.toString());
                        mapProperties.put(SysConstant.SPRING_SERVER_PORT, port);
                    } catch (Exception e) {
                        throw new InvalidParameterException("Invalid value for " + SysConstant.EASY4J_SERVER_PORT);
                    }
                    break;
                case SysConstant.EASY4J_BOOT_ADMIN_SERVER_URL:
                    String string = StrUtil.toStringOrNull(o);
                    BootAdminPropertiesResolve.get().handler(mapProperties, string);
                    break;
                case SysConstant.EASY4J_SERVER_NAME:
                    mapProperties.put(SysConstant.SPRING_SERVER_NAME, Convert.toStr(o));
                    break;
                /*
                 * 配置订阅必须在 Config Data 导入前可见。只转换显式设置的开关，
                 * 使未声明简写的应用继续使用原生配置及组件默认值。
                 */
                case SysConstant.EASY4J_NACOS_CONFIG_ENABLE:
                    mapProperties.put(SysConstant.SPRING_CLOUD_NACOS_CONFIG_ENABLED, o);
                    break;
                case SysConstant.EASY4J_NACOS_DISCOVERY_ENABLE:
                    mapProperties.put(SysConstant.SPRING_CLOUD_NACOS_DISCOVERY_ENABLED, o);
                    break;
                case SysConstant.DB_URL_STR_NEW:
                    DataSourceUrlResolve dataSourceUrlResolve = new DataSourceUrlResolve();
                    dataSourceUrlResolve.handler(mapProperties, Convert.toStr(o));
                    break;
                default:
                    break;
            }
        }
        return mapProperties;
    }
}
