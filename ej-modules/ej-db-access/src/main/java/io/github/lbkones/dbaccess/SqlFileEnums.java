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
package io.github.lbkones.dbaccess;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.dbaccess.domain.OperationLogs;
import lombok.Getter;

/**
 * 标识系统表的初始化方式。SQL 脚本按方言查找，单个框架实体直接引用，业务实体组由所在模块的 SPI 解析。
 */
@Getter
public enum SqlFileEnums {

    DB_LOG("db/log","日志记录",true,null),
    DB_SIMPLE_LOCK("db/simplelock","数据库锁",true,null),
    DB_IDEMPOTENT("db/idempotent","幂等",true,null),
    DB_LEAF("db/leaf","美团分布式主键需要建的表",true,null),
    DB_SNOW_IP("db/snowip","雪花算法存IP的",true,null),
    DB_AUTH_USER("db/auth-user", "权限用户信息"),
    DB_AUTH_USER_SESSION("db/auth", "权限用户会话"),
    DB_AUTH_RBAC("db/auth-rbac", "租户权限与组织目录"),
    DB_AUTH_LOGIN("db/auth-login", "登录一次性校验凭据"),
    DB_AUTH_OAUTH("db/auth-oauth", "单点登录授权码与访问令牌"),
    DB_STORAGE("db/storage", "托管文件元信息"),
    DB_RPC_MONITOR("db/rpc-monitor", "主库 RPC 监控窗口与实例"),
    DB_FENCE("db/fence","seata的Tcc消息表",false,null),
    DB_OPERATE_LOG("","记录操作日志的日志表",false, OperationLogs.class),
    DB_LT("db/lt","本地消息表实现",false,null),
    ;
    private final String path;
    private final String desc;
    private final boolean isFixed;
    private final Class<?> autoDDLClass;
    private final boolean modelGroup;

    /**
     * 注册子模块提供的实体组，保留原路径作为查找标识，不再拼接方言脚本。
     *
     * @param path 组的唯一标识
     * @param desc 用于说明用途的中文名称
     */
    SqlFileEnums(String path, String desc) {
        this.path = path;
        this.desc = desc;
        this.isFixed = false;
        this.autoDDLClass = null;
        this.modelGroup = true;
    }

    /**
     * 声明框架直接持有的脚本或单个实体。
     *
     * @param path 方言脚本目录，单个实体时为空字符串
     * @param desc 表的用途
     * @param isFixed 是否为固定初始化项
     * @param autoDDLClass 单个建表实体，执行脚本时为空
     */
    SqlFileEnums(String path, String desc, boolean isFixed, Class<?> autoDDLClass) {
        this.path = path;
        this.desc = desc;
        this.isFixed = isFixed;
        this.autoDDLClass = autoDDLClass;
        this.modelGroup = false;
    }

    /**
     * 根据脚本路径或实体组标识查找初始化项。
     *
     * @param path 配置中的路径或组标识
     * @return 匹配的初始化项，未找到时返回空
     */
    public static SqlFileEnums of(String path) {
        for (SqlFileEnums value : values()) {
            if (StrUtil.equals(value.getPath(), path)) {
                return value;
            }
        }
        return null;
    }
}
