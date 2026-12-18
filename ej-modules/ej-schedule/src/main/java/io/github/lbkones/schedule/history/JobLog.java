package io.github.lbkones.schedule.history;

import io.github.lbkones.pure.time.SystemClock;

/**
 * 将业务日志绑定到当前线程正在执行的任务，供本地执行端或 Worker 在结束时一次性提交。
 * 作用域由执行框架创建并按栈顺序关闭，线程池复用不会带入上次的内容。
 * 业务自行启动的线程不继承当前任务，作用域外的日志调用安全忽略。
 */
public final class JobLog {

    static final int MAX_LENGTH = 16 * 1024;
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    /**
     * 工具类仅提供静态入口。
     */
    private JobLog() {
    }

    /**
     * 在调用线程开启一个独立的任务日志缓冲区，嵌套执行时暂存外层作用域。
     *
     * @return 当前线程应在任务结束时通过 try-with-resources 关闭的作用域
     */
    public static Scope open() {
        Scope scope = new Scope(CURRENT.get());
        CURRENT.set(scope);
        return scope;
    }

    /**
     * 在当前执行流水中追加时间戳和消息，累计超过 16 Ki 个 UTF-16 代码单元时截断。
     * 不执行网络或磁盘操作，日志进入执行详情后可由控制台读取，调用方应避免写入敏感数据。
     *
     * @param message 单条业务日志，空值或作用域外调用会被忽略
     */
    public static void log(String message) {
        Scope scope = CURRENT.get();
        if (scope == null || message == null || scope.text.length() >= MAX_LENGTH) {
            return;
        }
        StringBuilder text = scope.text;
        text.append('[').append(SystemClock.now()).append("] ");
        int available = MAX_LENGTH - text.length();
        if (message.length() < available) {
            text.append(message).append('\n');
            return;
        }

        /*
         * 避免复制超长消息。保留截断标记，不从中间拆开补充平面的字符。
         */
        if (available > 1) {
            int end = available - 1;
            text.append(message, 0, Character.isHighSurrogate(message.charAt(end - 1)) ? end - 1 : end);
        }
        text.setLength(Math.min(text.length(), MAX_LENGTH - 1));
        text.append('…');
    }

    /**
     * 单次执行持有的日志缓冲区，仅限创建线程读写。
     * 关闭时恢复外层执行的日志绑定，最外层关闭后移除线程本地变量。
     */
    public static final class Scope implements AutoCloseable {

        private final Scope previous;
        private final StringBuilder text = new StringBuilder();

        /**
         * 保存嵌套前的作用域，供关闭时恢复。
         *
         * @param previous 外层任务作用域，最外层传空
         */
        private Scope(Scope previous) {
            this.previous = previous;
        }

        /**
         * 获取用来随任务结果上报的日志快照，不清空已收集的内容。
         *
         * @return 日志文本，未记录时为空字符串
         */
        public String content() {
            return text.toString();
        }

        /**
         * 仅解绑当前作用域，忽略重复关闭及其他线程发起的关闭。
         */
        @Override
        public void close() {
            if (CURRENT.get() == this) {
                if (previous == null) {
                    CURRENT.remove();
                } else {
                    CURRENT.set(previous);
                }
            }
        }
    }
}
