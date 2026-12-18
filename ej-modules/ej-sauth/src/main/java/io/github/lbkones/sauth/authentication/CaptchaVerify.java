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

import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;

public interface CaptchaVerify {

    /**
     * 将传进来的用户信息回传回去
     * @param iSecurityEasy4jUser 用户信息
     * @return 是否通过
     */
    boolean verify(ISecurityEasy4jUser iSecurityEasy4jUser);

}
