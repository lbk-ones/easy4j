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

import io.github.lbkones.base.diagnostics.StartupFailure;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.system.SysConstant;
import java.security.InvalidParameterException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 转换引导阶段的特殊参数，在正式绑定前为无法解析的端口提供启动诊断。
 */
public class BootStrapSpecialVsResolve extends MapStringObjectAbstractResolve {
    /**
     * 保留引导阶段的端口异常类型，诊断中不展示原始输入。
     */
    private static final class InvalidServerPort extends InvalidParameterException implements StartupFailure {

        /**
         * 保留端口转换异常，便于在调试时定位引导阶段的失败。
         *
         * @param cause 转换失败的原始原因
         */
        private InvalidServerPort(Exception cause) {
            super(SysConstant.EASY4J_SERVER_PORT + " 无法解析为整数。");
            initCause(cause);
        }

        /**
         * 给出端口示例和环境占位符的检查方法。
         *
         * @return 可展示的操作建议
         */
        @Override
        public String getAction() {
            return "请设置 " + SysConstant.EASY4J_SERVER_PORT + "=8080 等整数端口。"
                    + "若使用占位符，请确认引导阶段能够读取对应的环境变量。";
        }
    }

    /**
     * 转换引导阶段的 Easy4j 配置，在原映射中写入 Redis、端口、服务名和数据源等 Spring 属性。
     *
     * @param mapProperties 用于读取原始键并保存派生属性的映射
     * @param p 解析器接口保留的上下文参数
     * @return 追加派生属性后的原映射
     * @throws InvalidParameterException 服务端口无法转换为整数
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
                    int port;
                    try {
                        port = Integer.parseInt(StrUtil.toStringOrNull(o));
                    } catch (NumberFormatException e) {
                        throw new InvalidServerPort(e);
                    }
                    mapProperties.put(SysConstant.SPRING_SERVER_PORT, port);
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
