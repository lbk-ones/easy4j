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

import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.sauth.authentication.AuthenticationContext;

import java.util.Map;

/**
 * 重复会话策略选择
 *
 * @author bokun.li
 * @date 2025/7/31
 */
public class RepeatAuthentication {

    private static final Map<String, RepeatAuthenticationStrategy> authenticationStrategyMap = MapUtil.newHashMap();

    static {
        authenticationStrategyMap.put("default", new PublicSessionStrategy());
        authenticationStrategyMap.put("new", new NewSessionStrategy());
        authenticationStrategyMap.put("reject", new RejectSessionStrategy());
        authenticationStrategyMap.put("public", new PublicSessionStrategy());
        authenticationStrategyMap.put("kick", new KickSessionStrategy());
    }

    public static void register(String name, RepeatAuthenticationStrategy strategy) {
        authenticationStrategyMap.putIfAbsent(name, strategy);
    }


    /**
     * 按当前应用的重复登录策略处理已有会话，允许策略续期、撤销或替换会话。
     *
     * @param ctx 当前认证上下文，关闭会话检查时始终使用默认策略
     * @return 策略是否允许继续登录
     */
    public static boolean check(AuthenticationContext ctx) {
        String type = ctx.isCheckSession() ? Easy4j.getSauthProperties().getSessionRepeatStrategy() : "default";
        RepeatAuthenticationStrategy repeatAuthenticationStrategy = authenticationStrategyMap.get(type);
        return repeatAuthenticationStrategy.checkRepeat(ctx);
    }
}
