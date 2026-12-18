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
package io.github.lbkones.sauth.encryption;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.crypto.PBKDF2;
import java.util.Arrays;
import java.util.Base64;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;


/**
 * 内置账号的密码派生服务。新账号使用独立随机盐，历史账号按原盐格式验证。
 *
 * @author bokun.li
 * @date 2025-05
 */
public class PwdEncryptionService implements IPwdEncryptionService {
    /**
     * 生成新密码的随机盐及算法标记。
     *
     * @return 可直接写入用户盐字段的值
     */
    public static String newSalt() {
        return "pbkdf2$" + Base64.getEncoder().encodeToString(PBKDF2.generateSalt());
    }

    /**
     * 按账号盐中记录的算法派生密码摘要。
     *
     * @param pwd 用户提供的原始密码
     * @param securityUser 持有独立随机盐的账号
     * @return 存储或比较使用的摘要
     */
    @Override
    public String encrypt(String pwd, ISecurityEasy4jUser securityUser) {
        String shalt = securityUser.getPwdSalt();

        if (StrUtil.isBlank(shalt)) {
            throw new EasyException(BusCode.A00043);
        }

        if (shalt.startsWith("pbkdf2$")) {
            char[] input = pwd.toCharArray();
            try {
                byte[] salt = Base64.getDecoder().decode(shalt.substring("pbkdf2$".length()));
                return Base64.getEncoder().encodeToString(PBKDF2.encrypt(input, salt));
            } finally {
                Arrays.fill(input, '\0');
            }
        }
        return DigestUtil.sha1Hex(pwd + shalt);
    }

    @Override
    public String decrypt(String str, ISecurityEasy4jUser securityUser) {
        return str;
    }
}
