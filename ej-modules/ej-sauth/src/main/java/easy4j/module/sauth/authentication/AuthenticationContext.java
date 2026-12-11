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
package easy4j.module.sauth.authentication;

import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.common.annotations.Desc;
import easy4j.infra.common.exception.EasyException;
import easy4j.infra.common.utils.BusCode;
import easy4j.module.sauth.domain.ISecurityEasy4jSession;
import easy4j.module.sauth.domain.ISecurityEasy4jUser;
import easy4j.module.sauth.domain.OnlineUserInfo;
import lombok.Data;

/**
 * 认证上下文
 *
 * @author bokun.li
 * @date 2025-07-27
 */
@Data
public class AuthenticationContext {

    /**
     * 传过来的用户信息
     */
    @Desc("传过来的用户信息")
    private ISecurityEasy4jUser reqUser;

    /**
     * 查询出来的用户信息
     */
    @Desc("查询出来的用户信息")
    private ISecurityEasy4jUser dbUser;


    /**
     * 查询出来的会话信息
     */
    @Desc("查询出来的会话信息")
    private ISecurityEasy4jSession dbSession;


    /**
     * 在线用户信息 这个的生成会比较靠后
     */
    @Desc("在线用户信息 这个的生成会比较靠后")
    private OnlineUserInfo onlineUserInfo;

    /**
     * 认证器名称
     */
    private String name;


    /**
     * 预校验结果
     */
    private boolean preVerifyResult;

    /**
     * 正校验结果
     */
    private boolean verifyResult;

    /**
     * 错误代码
     */
    private String errorCode;

    private boolean checkSession = true;

    public ISecurityEasy4jUser getReqUser() {
        if (reqUser == null) {
            throw EasyException.wrap(BusCode.A00004,"【AuthenticationContext of reqUser】");
        }
        return reqUser;
    }

    public void checkError() {
        if (StrUtil.isNotBlank(this.errorCode)) {
            if (this.reqUser != null) {
                this.reqUser.setErrorCode(errorCode);
            }
            throw new EasyException(this.errorCode);
        }
    }

    public void checkError(String code) {
        if (StrUtil.isNotBlank(this.errorCode)) {
            if (this.reqUser != null) {
                this.reqUser.setErrorCode(EasyException.getCodeFromMessage(this.errorCode));
            }
            throw new EasyException(code);
        }
    }
}
