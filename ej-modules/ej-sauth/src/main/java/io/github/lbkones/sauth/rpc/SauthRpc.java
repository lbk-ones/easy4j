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
package io.github.lbkones.sauth.rpc;

import io.github.lbkones.sauth.domain.SecurityAuthority;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.util.List;

/**
 * 认证服务与业务客户端共享的同步 RPC 契约。凭据验证、租户解析和会话变更均在服务端完成。
 * 应用在受信的内部 RPC 网络显式导出此接口，无需开放用户表、密码摘要或会话写入接口。
 */
public interface SauthRpc {

    /**
     * 校验账号密码并创建会话。
     *
     * @param username 登录账号
     * @param password 登录密码，不应写入调用日志
     * @param tenantId 登录租户，只有一个有效租户时可空
     * @param ip 客户端来源地址，可空
     * @param userAgent 浏览器标识，可空
     * @param deviceId 设备编号，可空
     * @return 登录身份或认证失败码
     */
    Identity login(String username, String password, Long tenantId, String ip, String userAgent, String deviceId);

    /**
     * 校验令牌，依据持久化会话重新加载该租户的有效授权并按服务端策略自动续期。
     *
     * @param token 访问令牌或 JWT
     * @param jwt 是否按 JWT 验签
     * @return 当前身份或认证失败码
     */
    Identity verify(String token, boolean jwt);

    /**
     * 撤销精确匹配的会话。
     *
     * @param token 本地会话访问令牌
     * @return 撤销前存在有效会话时返回真
     */
    boolean revoke(String token);

    /**
     * 按服务端的剩余时间窗口处理续期。
     *
     * @param token 本地会话访问令牌
     * @param seconds 期望的续期秒数，由服务端限制最大值
     * @return 有效会话的到期毫秒时间戳，失效时为空
     */
    Long refresh(String token, int seconds);

    /**
     * 可在业务应用还原的身份快照。仅传输访问令牌、公开身份与授权，
     * 不携带原始 JWT、口令摘要、盐或数据库实体。避免生成含令牌的字符串表示。
     */
    @Getter
    @Setter
    class Identity implements Serializable {
        private static final long serialVersionUID = 1L;
        private String errorCode;
        private Long userId;
        private Long tenantId;
        private String username;
        private String name;
        private String token;
        private Long expiresAt;
        private List<SecurityAuthority> authorities;
    }
}
