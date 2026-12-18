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
package io.github.lbkones.sauth.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.dbaccess.annotations.JdbcIgnore;
import io.github.lbkones.sauth.authentication.*;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 将一些不存入库的字段放在这里 且标注 @JdbcIgnore 不要写入数据库去 数据库没这些字段
 *
 * @author bokun.li
 * @date 2025-07-26
 */
@Data
public abstract class AbstractSecurityEasy4jUser implements ISecurityEasy4jUser {


    @Desc("错误代码")
    @JdbcIgnore
    @JsonIgnore
    @Schema(description = "错误代码")
    private String errorCode;

    @Desc("最终请求token")
    @JdbcIgnore
    @Schema(description = "返回给客户端（前端）保存之后后续使用的token")
    private String shaToken;

    @Desc("验证码")
    @JdbcIgnore
    @Schema(description = "验证码")
    private String verifyCode;

    @Desc("did身份验证")
    @JdbcIgnore
    @Schema(description = "did身份验证")
    private String did;


    @Desc("请求IP")
    @JdbcIgnore
    @Schema(description = "请求IP")
    private String ip;

    @Desc("附加信息")
    @JdbcIgnore
    @Schema(description = "附加信息")
    private Map<String, Object> extMap;

    @Desc("设备信息")
    @JdbcIgnore
    @Schema(description = "客户端设备信息")
    private String deviceInfo;

    @Desc("平台信息，PC、PHONE、APPLET等")
    @JdbcIgnore
    @Schema(description = "平台信息，PC、PHONE、APPLET等")
    private String platform;

    @Desc("是否是超级管理员")
    @JdbcIgnore
    @Schema(description = "是否是超级管理员")
    private boolean superAdmin = false;

    @Desc("认证类型")
    @JdbcIgnore
    @Schema(description = "认证类型，username，jwt，basic，simple")
    private String authenticationType = AuthenticationType.UserNamePassword.name();


    @Desc("作用域")
    @JdbcIgnore
    @JsonIgnore
    @Schema(description = "作用域，（认证、拦截）")
    private AuthenticationScopeType scope = AuthenticationScopeType.Authentication;


    @Desc("是否是openApi认证")
    @JdbcIgnore
    @JsonIgnore
    @Schema(description = "是否是openApi认证")
    private Boolean openApiAuthenticationIs = false;

    @Desc("其他鉴权方式")
    @JdbcIgnore
    @Schema(description = "其他鉴权方式")
    private LoadAuthentication loadAuthentication;

    @Desc("BearerToken鉴权方式")
    @JdbcIgnore
    @Schema(description = "BearerToken鉴权方式")
    private IBearerAuthentication bearerAuthentication;


    @Desc("自定义验证码验证器")
    @JdbcIgnore
    @Schema(description = "自定义验证码验证器")
    private CaptchaVerify captchaVerify;

    @Desc("传入的验证码")
    @JdbcIgnore
    @Schema(description = "传入的验证码")
    private String captcha;


    @Desc("是否检查session默认为true 如果设置为false那么就共享session不会报错")
    @JdbcIgnore
    @Schema(description = "是否检查session默认为true 如果设置为false那么就共享session不会报错")
    private Boolean checkSession = true;

    @Desc("访问码AccessToken")
    @JdbcIgnore
    @Schema(description = "访问码AccessToken")
    private String accessToken;

    @Desc("租户ID")
    @JdbcIgnore
    @Schema(description = "租户ID")
    private Long tenantId;



    @Desc("用户Agent")
    @JdbcIgnore
    @Schema(description = "用户Agent")
    private String userAgent;


    @Desc("用户设备唯一ID")
    @JdbcIgnore
    @Schema(description = "用户设备唯一ID")
    private String deviceId;


    @Desc("拥有角色代码列表")
    @JdbcIgnore
    @Schema(description = "拥有角色代码列表")
    private List<String> roleCodeList;

}
