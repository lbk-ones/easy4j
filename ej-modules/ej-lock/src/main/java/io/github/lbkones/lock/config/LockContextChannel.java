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
package io.github.lbkones.lock.config;

import io.github.lbkones.context.ContextChannel;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.lock.DbLock;
import io.github.lbkones.context.api.lock.RedissonLock;
import io.github.lbkones.context.api.lock.ZkLock;
import io.github.lbkones.lock.db.DbLockImpl;
import io.github.lbkones.lock.redisson.RedissonLockImpl;
import io.github.lbkones.lock.zk.ZkLockImpl;

public class LockContextChannel implements ContextChannel {
    public static Easy4jContext easy4jContext2;

    @Override
    public <T> T listener(String name, Class<T> aclass) {

        if (aclass == null) {
            return null;
        }

        if (DbLock.class == aclass || getDefaultName(DbLock.class).equals(name)) {
            DbLockImpl dbLock = new DbLockImpl();
            return aclass.cast(dbLock);
        } else if (RedissonLock.class == aclass || getDefaultName(RedissonLock.class).equals(name)) {
            RedissonLockImpl dbLock = new RedissonLockImpl();
            return aclass.cast(dbLock);
        } else if (ZkLock.class == aclass || getDefaultName(ZkLock.class).equals(name)) {
            ZkLockImpl dbLock = new ZkLockImpl();
            return aclass.cast(dbLock);
        }
        return null;
    }

    @Override
    public void init(Easy4jContext easy4jContext) {
        easy4jContext2 = easy4jContext;
    }
}
