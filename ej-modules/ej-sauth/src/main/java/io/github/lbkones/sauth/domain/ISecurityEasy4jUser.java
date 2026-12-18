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

import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.sauth.authentication.AuthenticationScopeType;
import io.github.lbkones.sauth.authentication.CaptchaVerify;
import io.github.lbkones.sauth.authentication.IBearerAuthentication;
import io.github.lbkones.sauth.authentication.LoadAuthentication;

import java.io.Serializable;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 做一个用户适配器
 *
 * @author bokun.li
 * @date 2025-07-26
 */
public interface ISecurityEasy4jUser extends Serializable {

    /**
     * 用户唯一ID
     *
     * @return
     */
    @Desc("用户唯一ID")
    Long getUserId();

    /**
     * 用户名（用户CODE）
     *
     * @return
     */
    @Desc("用户名（用户CODE）")
    String getUsername();

    /**
     * 设置用户名
     *
     * @param username
     */
    @Desc("设置用户名")
    void setUsername(String username);


    /**
     * 获取出生年月日
     *
     * @return
     */
    @Desc("获取出生年月日")
    Date getBirthDate();

    /**
     * 设置出生年月日
     *
     * @return
     */
    @Desc("设置出生年月日")
    void setBirthDate(Date birthDate);

    /**
     * 获取性别
     *
     * @return
     */
    @Desc("获取性别")
    Integer getSex();

    /**
     * 设置性别
     *
     * @return
     */
    @Desc("设置性别")
    void setSex(Integer sex);

    /**
     * 获取电话号码
     *
     * @return
     */
    @Desc("获取电话号码")
    String getPhone();

    /**
     * 设置电话号码
     *
     * @return
     */
    @Desc("设置电话号码")
    void setPhone(String phone);

    /**
     * 获取身份证号
     *
     * @return
     */
    @Desc("获取身份证号")
    String getIdCard();

    /**
     * 设置身份证号
     *
     * @return
     */
    @Desc("设置身份证号")
    void setIdCard(String idCard);

    /**
     * 获取地址
     *
     * @return
     */
    @Desc("获取地址")
    String getAddress();

    /**
     * 设置地址
     *
     * @return
     */
    @Desc("设置地址")
    void setAddress(String address);

    /**
     * 密码（加密/不加密都可以具体取决加密逻辑）
     *
     * @return
     */
    @Desc("密码（加密/不加密都可以具体取决加密逻辑）")
    String getPassword();


    /**
     * 设置验证码
     *
     * @return
     */
    @Desc("设置验证码")
    void setCaptcha(String captcha);

    /**
     * 获取验证码
     *
     * @return
     */
    @Desc("获取验证码")
    String getCaptcha();

    /**
     * 中文姓名
     *
     * @return
     */
    @Desc("中文姓名")
    String getUsernameCn();


    /**
     * 设置用户名
     *
     * @param usernameCn
     */
    @Desc("设置用户名")
    void setUsernameCn(String usernameCn);

    /**
     * 英文姓名
     *
     * @return
     */
    @Desc("英文姓名")
    String getUsernameEn();

    /**
     * 昵称
     *
     * @return
     */
    @Desc("昵称")
    String getNickName();

    /**
     * 部门代码
     *
     * @return
     */
    @Desc("部门代码")
    String getDeptCode();

    /**
     * 部门名称
     *
     * @return
     */
    @Desc("部门名称")
    String getDeptName();



    /**
     * 租户ID
     *
     * @return
     */
    //@Desc("租户ID")
    //Long getTenantId();

    /**
     * 租户名称
     *
     * @return
     */
    //@Desc("租户名称")
    //String getTenantName();

    /**
     * 账户是否过期（true：没过期，false：过期）
     *
     * @return
     */
    @Desc("账户是否过期（true：没过期，false：过期）")
    boolean isAccountNonExpired();

    /**
     * 账户是否被锁定（true：没锁定，false：锁定了）
     *
     * @return
     */
    @Desc("账户是否被锁定（true：没锁定，false：锁定了）")
    boolean isAccountNonLocked();

    /**
     * 密码是否过期（true：没过期，false：过期了）
     *
     * @return
     */
    @Desc("密码是否过期（true：没过期，false：过期了）")
    boolean isCredentialsNonExpired();

    /**
     * 是否启用 true启用 false未启用
     *
     * @return
     */
    @Desc("是否启用 true启用 false未启用")
    boolean isEnabled();

    /**
     * 密码加密随机数
     *
     * @return
     */
    @Desc("密码加密随机数")
    String getPwdSalt();

    /**
     * 设置密码加密随机数
     *
     * @return
     */
    @Desc("设置密码加密随机数")
    void setPwdSalt(String pwdSalt);


    /**
     * 创建时间
     *
     * @return
     */
    @Desc("创建时间")
    Date getCreateTime();

    /**
     * 创建时间
     *
     * @return
     */
    @Desc("创建人代码")
    String getCreateBy();

    /**
     * 获取创建人姓名
     *
     * @return
     */
    @Desc("获取创建人姓名")
    String getCreateName();

    /**
     * 更新时间
     *
     * @return
     */
    @Desc("更新时间")
    Date getLastUpdateTime();

    /**
     * 更新人代码
     *
     * @return
     */
    @Desc("更新人代码")
    String getUpdateBy();

    /**
     * 更新人姓名
     *
     * @return
     */
    @Desc("更新人姓名")
    String getUpdateName();


    /**
     * 设置错误代码通常为i18n代码
     *
     * @return
     */
    @Desc("设置错误代码通常为i18n代码")
    void setErrorCode(String errorCode);

    /**
     * 获取错误代码通常为i18n代码
     *
     * @return
     */
    @Desc("获取错误代码通常为i18n代码")
    String getErrorCode();

    /**
     * 设置密码（不要传加了密的密码）
     *
     * @return
     */
    @Desc("设置密码（不要传加了密的密码）")
    void setPassword(String pwd);

    /**
     * 设置前端使用的token
     *
     * @return
     */
    @Desc("设置前端使用的token")
    void setShaToken(String shatToken);

    /**
     * 获取前端使用的token
     *
     * @return
     */
    @Desc("获取前端使用的token")
    String getShaToken();


    /**
     * 获取用户扩展信息
     *
     * @return
     */
    @Desc("获取用户扩展信息")
    Map<String, Object> getExtMap();

    /**
     * 设置扩展信息
     *
     * @return
     */
    @Desc("设置扩展信息")
    void setExtMap(Map<String, Object> extMap);


    /**
     * 获取平台信息，PC、PHONE、APPLET等
     */
    @Desc("获取平台信息，PC、PHONE、APPLET等")
    String getPlatform();

    /**
     * 平台信息，PC、PHONE、APPLET等
     */
    @Desc("设置平台信息，PC、PHONE、APPLET等")
    void setPlatform(String platform);

    /**
     * 获取IP
     *
     * @return
     */
    @Desc("获取IP")
    String getIp();

    /**
     * 设置IP
     *
     * @return
     */
    @Desc("设置IP")
    void setIp(String ip);

    /**
     * 是否是超级管理员
     *
     * @return
     */
    @Desc("是否是超级管理员")
    boolean isSuperAdmin();


    /**
     * 获取认证器类型，默认为用户名密码认证
     *
     * @return
     */
    @Desc("获取认证器类型，默认为用户名密码认证")
    String getAuthenticationType();

    /**
     * 设置认证器类型，默认为用户名密码认证
     *
     * @return
     */
    @Desc("设置认证器类型，默认为用户名密码认证")
    void setAuthenticationType(String authenticationType);

    /**
     * 作用于哪里 拦截器或者认证
     *
     * @return
     */
    @Desc("作用于哪里 拦截器或者认证 默认是认证")
    AuthenticationScopeType getScope();

    /**
     * 设置作用于哪里 拦截器或者认证
     *
     * @param scope
     */
    @Desc("作用于哪里 拦截器或者认证")
    void setScope(AuthenticationScopeType scope);

    /**
     * 获取验证码
     * @return
     */
    String getVerifyCode();

    /**
     * 设置验证码
     * @return
     */
    void setVerifyCode(String verifyCode);

    /**
     * 获取did身份验证码
     * @return
     */
    String getDid();

    /**
     * 设置did身份验证
     * @return
     */
    void setDid(String did);

    /**
     * 设置其他鉴权方式
     * @param loadAuthentication
     */
    void setLoadAuthentication(LoadAuthentication loadAuthentication);
    /**
     * 获取其他鉴权方式
     */
    LoadAuthentication getLoadAuthentication();

    /**
     * 获取BearerToken鉴权方式
     */
    IBearerAuthentication getBearerAuthentication();

    /**
     * 设置BearerToken鉴权方式
     */
    void setBearerAuthentication(IBearerAuthentication bearerAuthentication);

    /**
     * 是否检查session默认为true 如果设置为false那么就共享session不会报错
     */
    Boolean getCheckSession();
    /**
     * 是否检查session默认为true 如果设置为false那么就共享session不会报错
     */
    void setCheckSession(Boolean checkSession);

    /**
     * 获取访问码
     */
    String getAccessToken();
    /**
     * 输入访问码
     */
    void setAccessToken(String accessToken);

    /**
     * 租户ID
     */
    Long getTenantId();
    /**
     * 输入租户ID
     */
    void setTenantId(Long tenantId);

    /**
     * 获取用户UA
     */
    String getUserAgent();

    /**
     * 设置用户UA
     * @param userAgent
     */
    void setUserAgent(String userAgent);


    /**
     * 获取用户设备ID
     */
    String getDeviceId();

    /**
     * 设置用户设备ID
     * @param deviceId
     */
    void setDeviceId(String deviceId);

    /**
     * 获取角色列表
     */
    List<String> getRoleCodeList();

    /**
     * 设置角色列表
     */
    void setRoleCodeList(List<String> roleCodeList);

    /**
     * 获取是否是从OpenApi过来的
     */
    Boolean getOpenApiAuthenticationIs();

    /**
     * 设置自定义验证码验证器
     */
    void setCaptchaVerify(CaptchaVerify captchaVerify);

    /**
     * 获取自定义验证码验证器
     */
    CaptchaVerify getCaptchaVerify();

    String getEmail();

    void setEmail(String email);
}
