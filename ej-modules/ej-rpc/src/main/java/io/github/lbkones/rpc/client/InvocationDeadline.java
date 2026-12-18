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
package io.github.lbkones.rpc.client;

import io.github.lbkones.rpc.exception.RpcTimeoutException;
import io.github.lbkones.rpc.utils.Host;

import java.util.concurrent.TimeUnit;

/**
 * 使用单调时钟计算一次调用的剩余等待预算。
 */
public final class InvocationDeadline {
    private final long started = System.nanoTime();
    private final long totalMillis;
    private final Host host;

    public InvocationDeadline(long totalMillis, Host host) {
        this.totalMillis = totalMillis;
        this.host = host;
    }

    public long elapsedMillis() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    public long totalMillis() {
        return totalMillis;
    }

    public boolean isExpired() {
        return elapsedMillis() >= totalMillis;
    }

    public long remainingMillis() {
        long remaining = totalMillis - elapsedMillis();
        if (remaining <= 0) {
            throw new RpcTimeoutException(host.getAddress(), totalMillis);
        }
        return remaining;
    }
}
