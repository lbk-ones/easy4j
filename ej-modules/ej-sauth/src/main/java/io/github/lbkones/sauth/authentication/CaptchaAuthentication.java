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

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.webmvc.WebContextUtil;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.SecurityUser;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 验证码，其实验证码和其他类似，考虑到太常用了，单独拉一个出来
 *
 * @author bokun.li
 */
public class CaptchaAuthentication extends UserNamePasswordAuthentication {


    @Override
    public String getName() {
        return AuthenticationType.Captcha.name();
    }

    @Override
    public void verify(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        CaptchaVerify captchaVerify = reqUser.getCaptchaVerify();
        if (captchaVerify == null) {
            context.setErrorCode(BusCode.A00033);
        } else {
            if (!captchaVerify.verify(reqUser)) {
                context.setErrorCode(BusCode.A00033);
            }
        }

    }

    @Override
    public void verifyPre(ISecurityEasy4jUser user) {
        if (null == user) {
            user = new SecurityUser();
            user.setErrorCode(BusCode.A00004 + ",user");
            return;
        }
        HttpServletRequest servletRequest = WebContextUtil.getRequest();
        String method = servletRequest.getMethod();
        if (!"post".equalsIgnoreCase(method)) {
            user.setErrorCode(BusCode.A00030);
            return;
        }
        String username = user.getUsername();
        String captcha = user.getCaptcha();
        if (StrUtil.isBlank(username)) {
            user.setErrorCode(BusCode.A00031);
            return;
        }
        if (StrUtil.isBlank(captcha)) {
            user.setErrorCode(BusCode.A00066);
        }
    }
}
