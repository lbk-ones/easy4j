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

import io.github.lbkones.rpc.domain.RpcResponse;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 等待结果，处理超时
 *
 * @author bokun
 * @since 2.0.1
 */
@Slf4j
@Data
public class ResFuture {
    /**
     * 按请求 ID 关联同步等待者与 Netty 响应。
     */
    private static final ConcurrentHashMap<Long, ResFuture> FUTURE_TABLE = new ConcurrentHashMap<>();

    /**
     * 调用帧的唯一请求标识。
     */
    private final long msgId;

    // remove the timeout
    /**
     * 本次等待的剩余预算，单位为毫秒。
     */
    private final long timeoutMillis;

    /**
     * 同步调用线程等待终止事件的锁存器。
     */
    private final CountDownLatch latch = new CountDownLatch(1);

    /**
     * 等待对象创建时间，单位为毫秒。
     */
    private final long beginTimestamp = System.currentTimeMillis();

    /**
     * 终止事件成功时保存的响应对象。
     */
    private RpcResponse rpcResponse;

    /**
     * 调用结束时是否有传输或解码失败。
     */
    private volatile boolean sendOk = true;

    /**
     * 未取得响应时的底层失败原因。
     */
    private Throwable cause;

    /**
     * 发送失败、连接关闭和响应成功只允许其中一个完成等待。
     */
    private boolean completed;

    /**
     * 注册请求的等待对象。
     */
    public ResFuture(long msgId, long timeoutMillis) {
        this.msgId = msgId;
        this.timeoutMillis = timeoutMillis;
        FUTURE_TABLE.put(msgId, this);
    }

    /**
     * wait for response
     *
     * @return command
     */
    public RpcResponse waitResponse() throws InterruptedException {
        if (!latch.await(timeoutMillis, TimeUnit.MILLISECONDS)) {
            log.error("Wait response in {}/ms timeout, msgId {}", timeoutMillis, msgId);
        }
        return this.rpcResponse;
    }

    /**
     * 接收成功解码的响应。
     */
    public synchronized void putResponse(RpcResponse response) {
        complete(response, null);
    }

    /**
     * 尽快唤醒等待中的请求，调用结果仍按未知处理。
     */
    public synchronized void fail(Throwable error) {
        complete(null, error);
    }

    /**
     * 只接受第一个终止事件，避免断链覆盖已经收到的响应。
     */
    private void complete(RpcResponse response, Throwable error) {
        if (!completed) {
            completed = true;
            rpcResponse = response;
            cause = error;
            sendOk = error == null;
            latch.countDown();
            remove();
        }
    }

    /**
     * 按对象身份移除等待记录，防止清除其他请求。
     */
    public void remove() {
        FUTURE_TABLE.remove(msgId, this);
    }

    /**
     * 按请求 ID 查找等待对象。
     */
    public static ResFuture getFuture(long opaque) {
        return FUTURE_TABLE.get(opaque);
    }

    /**
     * whether timeout
     *
     * @return timeout
     */
    public boolean isTimeout() {
        long diff = System.currentTimeMillis() - this.beginTimestamp;
        return diff > this.timeoutMillis;
    }

}
