package easy4j.infra.rpc.client;

import easy4j.infra.rpc.exception.RpcTimeoutException;
import easy4j.infra.rpc.utils.Host;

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
