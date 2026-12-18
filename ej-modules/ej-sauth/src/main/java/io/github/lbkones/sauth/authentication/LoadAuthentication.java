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
/**
 * 其他鉴权方式
 * 自定义鉴权
 * 主要负责查询用户信息，验证是否通过
 *
 * @author bokun.li
 * @date 2025/11/13
 */
public interface LoadAuthentication {

    /**
     * 查询用户信息
     * @param req 传入的用户信息
     * @return
     */
    ISecurityEasy4jUser getUserBy(ISecurityEasy4jUser req);

    /**
     * 鉴权
     * @param req 传入的用户信息
     * @return 返回true代表认证成功
     */
    boolean verify(ISecurityEasy4jUser req);

}
