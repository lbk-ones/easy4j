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

import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.sauth.authentication.AuthenticationContext;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.session.SessionStrategy;

/**
 * 重复登录策略由认证工厂共享，每次操作只使用当前容器的会话存储。
 */
public abstract class AbstractRepeatAuthenticationStrategy implements RepeatAuthenticationStrategy {

    /**
     * 应用重建后原内存会话已销毁，共享策略不能缓存上一次使用的存储。
     *
     * @return 当前应用装配的会话策略
     */
    protected SessionStrategy getSessionStrategy() {
        return SpringUtil.getBean(SessionStrategy.class);
    }

    protected void saveSession(SecuritySession securitySession){
        getSessionStrategy().saveSession(securitySession);
    }


    protected void newSession(AuthenticationContext authenticationContext) {
        ISecurityEasy4jUser reqUser = authenticationContext.getReqUser();
        SecuritySession init = new SecuritySession().init(reqUser);
        saveSession(init);
        authenticationContext.setDbSession(init);
    }

}
