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
package io.github.lbkones.sauth.authentication.repeat;

import io.github.lbkones.sauth.authentication.AuthenticationContext;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;

/**
 * 会话共存，每次登录都拿取同一个会话，同时刷新会话，如果上一个会话失效那么生成新会话
 *
 * @author bokun.li
 * @date 2025/7/31
 */
public class PublicSessionStrategy extends AbstractRepeatAuthenticationStrategy{

    @Override
    public boolean checkRepeat(AuthenticationContext authenticationContext) {
        ISecurityEasy4jSession dbSession = authenticationContext.getDbSession();
        if(null!=dbSession){
            String shaToken = dbSession.getShaToken();
            if(dbSession.isValid()){
                getSessionStrategy().refreshSession(shaToken,null,null);
            }else{
                getSessionStrategy().deleteSession(shaToken);
                newSession(authenticationContext);
            }
        }
        return true;
    }

}
