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
package io.github.lbkones.sauth.authentication;

/**
 * 认证器方式
 *
 * @author bokun.li
 * @date 2025-07-27
 */
public enum AuthenticationType {

    /**
     * shaToken 认证 这个认证方式一般用来拦截
     * @see ShaTokenAuthentication
     */
    ShaToken,

    /**
     * 基于用户名和密码
     * @see UserNamePasswordAuthentication
     */
    UserNamePassword,

    /**
     * 基于邮箱验证码
     * @see CaptchaAuthentication
     */
    Captcha,

    /**
     * 其他方式认证
     * @see OtherAuthentication
     */
    Other,

    /**
     * 基于 BasicAuth
     * @see BasicAuthAuthentication
     */
    Basic,

    /**
     * 基于 BearerToken
     * @see BearerTokenAuthentication
     */
    BearerToken,

    /**
     * 以AccessToken来访问系统
     * @see AccessTokenAuthentication
     */
    AccessToken,

    /**
     * 基于 BearerToken 和 JwtToken
     * @see BearerJwtTokenAuthAuthentication
     */
    BearerJwtToken,

    /**
     * 基于JWTToken
     * @see JwtAuthAuthentication
     */
    Jwt,

    /**
     * 仅按固定账号列表中的登录名和密码进行认证。
     * @see SimpleUserAuthentication
     */
    Simple,

}
