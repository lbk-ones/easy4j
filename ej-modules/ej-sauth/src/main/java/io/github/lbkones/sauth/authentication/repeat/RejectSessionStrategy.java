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

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.sauth.authentication.AuthenticationContext;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;

public class RejectSessionStrategy extends AbstractRepeatAuthenticationStrategy{

    @Override
    public boolean checkRepeat(AuthenticationContext authenticationContext) {
        ISecurityEasy4jSession dbSession = authenticationContext.getDbSession();
        if(null!=dbSession){
            if(dbSession.isValid()){
                authenticationContext.setErrorCode(BusCode.A00044);
                return false;
            }else{
                // inValid delete session
                String shaToken = dbSession.getShaToken();
                if (StrUtil.isNotBlank(shaToken)) getSessionStrategy().deleteSession(shaToken);
                authenticationContext.setDbSession(null);
            }
        }
        return true;
    }
}
