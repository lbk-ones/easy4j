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

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.diagnostics.StartupFailure;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import java.util.Map;

/**
 * 将启用的 Redis 连接简写转换为 Spring Data Redis 属性。
 * 单机和集群可使用 ACL 用户，Sentinel 的用户名位置表示主节点名。
 * 每次调用只写入传入的配置载体，不持有连接或凭据。
 */
public class RedisPropertiesResolve extends ObjectMapStrObjectAbstractResovle {

    public static final String SINGLE = "Single";
    public static final String SENTINEL = "Sentinel";
    public static final String CLUSTER = "Cluster";

    /**
     * 按连接模式映射地址和认证信息，未启用或未提供地址时保留原配置。
     *
     * @param t 接收 Spring 属性的 Map 或 Properties
     * @param map 当前引导阶段可用的配置，允许与输出共用同一映射
     * @return 原配置载体
     * @throws StartupFailure.InvalidProperty 连接模式不受支持
     * @throws IllegalArgumentException 连接简写缺少地址
     */
    @Override
    public Object handler(Object t, Map<String, Object> map) {
        String value = Convert.toStr(map.get(SysConstant.EASY4J_REDIS_URL));
        if (StrUtil.isBlank(value) || !Convert.toBool(map.get(SysConstant.EASY4J_REDIS_ENABLE), false)) {
            return t;
        }
        ConnectionString connection = parseConnection(SysConstant.EASY4J_REDIS_URL, value);
        String type = Easy4j.getProperty(map, SysConstant.EASY4J_REDIS_CONNECTION_TYPE, String.class);
        String password = Easy4j.getProperty(map, SysConstant.SPRING_REDIS_PASSWORD, String.class);
        String nodePassword = connection.password();
        switch (type) {
            case SINGLE:
                setSpringProperty(t, SysConstant.SPRING_REDIS_HOST, connection.host());
                setSpringProperty(t, SysConstant.SPRING_REDIS_PORT, String.valueOf(connection.port(6379)));
                setSpringProperty(t, SysConstant.SPRING_REDIS_USERNAME, connection.username());
                break;
            case SENTINEL:
                /*
                 * 单段表示无密码的主节点名。数据节点密码与哨兵密码可以独立配置，
                 * 没有单独指定哨兵密码时沿用数据节点凭据。
                 */
                String master = connection.username();
                if (master == null) {
                    master = nodePassword;
                    nodePassword = null;
                }
                String sentinelPassword = Convert.toStr(map.get(SysConstant.EASY4J_REDIS_SENTINEL_PASSWORD));
                setSpringProperty(t, SysConstant.SPRING_REDIS_SENTINEL_MASTER, master);
                setSpringProperty(t, SysConstant.SPRING_REDIS_SENTINEL_NODES, connection.url());
                setSpringProperty(t, SysConstant.SPRING_REDIS_SENTINEL_PASSWORD,
                        StrUtil.firstNonBlank(sentinelPassword, nodePassword, password));
                break;
            case CLUSTER:
                setSpringProperty(t, SysConstant.SPRING_REDIS_CLUSTER_NODES, connection.url());
                setSpringProperty(t, SysConstant.SPRING_REDIS_USERNAME, connection.username());
                setSpringProperty(t, SysConstant.SPRING_REDIS_CLUSTER_MAX_REDIRECTS, "5");
                break;
            default:
                throw new StartupFailure.InvalidProperty("不支持 " + SysConstant.EASY4J_REDIS_CONNECTION_TYPE
                        + " 指定的 Redis 连接模式。", "请将 " + SysConstant.EASY4J_REDIS_CONNECTION_TYPE
                        + " 设置为 " + SINGLE + "、" + SENTINEL + " 或 " + CLUSTER + "，注意大小写。");
        }
        setSpringProperty(t, SysConstant.SPRING_REDIS_PASSWORD, nodePassword == null ? password : nodePassword);

        /*
         * 连接简写只改变地址和认证信息，继续沿用原有的连接池与超时配置。
         */
        setSpringProperty(t, SysConstant.SPRING_REDIS_LETTUCE_POOL_ENABLE, "false");
        setSpringProperty(t, SysConstant.SPRING_REDIS_LETTUCE_POOL_MAX_ACTIVE, 1000);
        setSpringProperty(t, SysConstant.SPRING_REDIS_LETTUCE_POOL_MAX_IDLE, 200);
        setSpringProperty(t, SysConstant.SPRING_REDIS_LETTUCE_POOL_MIN_IDLE, 100);
        setSpringProperty(t, SysConstant.SPRING_REDIS_LETTUCE_POOL_SHUTDOWN_TIMEOUT, 1000);
        setSpringProperty(t, SysConstant.SPRING_REDIS_LETTUCE_POOL_MAX_WAIT, 5000);
        setSpringProperty(t, SysConstant.SPRING_REDIS_TIMEOUT, 1000);
        setSpringProperty(t, SysConstant.SPRING_REDIS_CONNECT_TIMEOUT, 2000);
        setSpringProperty(t, SysConstant.EASY4J_REDIS_ENABLE, true);

        return t;
    }
}
