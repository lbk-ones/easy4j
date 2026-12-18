/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.lbkones.pure.shell;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 提供本地进程执行、输出读取、超时终止及最小重复执行间隔。
 * 子类提供命令参数并处理标准输出。每个实例应由同一线程依次调用，执行过程负责清理进程和读取资源。
 */
public abstract class AbstractShell {

    private static final Logger LOGGER = LoggerFactory.getLogger(AbstractShell.class);

    /**
     * 子进程最长运行时长，单位为毫秒，零或负数时不调度超时终止。
     */
    protected long timeOutInterval = 0L;
    /**
     * 标记本次进程是否触发超时终止。
     */
    private AtomicBoolean timedOut;

    /**
     * 两次执行之间允许的最短间隔，单位为毫秒。
     */
    private long interval;

    /**
     * 上一次进程清理完成时的毫秒时间戳。
     */
    private long lastTime;

    /**
     * 要覆盖或追加到子进程的环境变量。
     */
    private Map<String, String> environment;
    private File dir;

    /**
     * 最近一次启动的子进程。
     */
    private Process process;
    private int exitCode;

    /**
     * 标记进程及其输出读取是否正常结束。
     */
    private AtomicBoolean completed;

    /**
     * 创建不限制重复执行间隔的命令执行器。
     */
    public AbstractShell() {
        this(0L);
    }

    /**
     * 创建带重复执行间隔的命令执行器。
     *
     * @param interval 执行间隔，单位为毫秒，小于等于零时不限制重复执行
     */
    public AbstractShell(long interval) {
        this.interval = interval;
        this.lastTime = (interval < 0) ? 0 : -interval;
    }

    /**
     * 设置要覆盖或追加到子进程的环境变量。
     *
     * @param env 环境变量映射，可为空
     */
    protected void setEnvironment(Map<String, String> env) {
        this.environment = env;
    }

    /**
     * 设置子进程的工作目录。
     *
     * @param dir 工作目录，为空时沿用当前进程工作目录
     */
    protected void setWorkingDirectory(File dir) {
        this.dir = dir;
    }

    /**
     * 达到最短执行间隔时运行命令，并等待进程及输出读取结束。
     *
     * @throws IOException 执行失败、等待被中断、退出码非零或标准错误有内容时抛出
     */
    protected void run() throws IOException {
        if (lastTime + interval > System.currentTimeMillis()) {
            return;
        }
        exitCode = 0;
        runCommand();
    }

    /**
     * 启动子进程，调度超时任务并并行读取输出。执行结束后释放任务、流与进程资源。
     *
     * @throws IOException 进程执行失败、报告错误或等待被中断时抛出
     */
    private void runCommand() throws IOException {
        ProcessBuilder builder = new ProcessBuilder(getExecString());
        ScheduledExecutorService timeoutExecutor = null;
        ScheduledFuture<?> timeoutTask = null;
        timedOut = new AtomicBoolean(false);
        completed = new AtomicBoolean(false);

        if (environment != null) {
            builder.environment().putAll(this.environment);
        }
        if (dir != null) {
            builder.directory(this.dir);
        }

        process = builder.start();
        ProcessContainer.putProcess(process);

        if (timeOutInterval > 0) {
            timeoutExecutor = Easy4jThreads.newSingleThreadScheduledExecutor(
                    "shell-timeout-", task -> Easy4jThreads.newThread(task, "shell-timeout", false));
            timeoutTask = timeoutExecutor.schedule(this::terminateOnTimeout, timeOutInterval, TimeUnit.MILLISECONDS);
        }
        final BufferedReader errReader =
                new BufferedReader(
                        new InputStreamReader(process.getErrorStream()));
        BufferedReader inReader =
                new BufferedReader(
                        new InputStreamReader(process.getInputStream()));
        final StringBuilder errMsg = new StringBuilder();

        /*
         * 同时读取标准错误和标准输出，避免子进程因输出缓冲区已满而阻塞。
         */
        boolean daemon = Thread.currentThread().isDaemon();
        Thread errThread = Easy4jThreads.newThread(() -> {
            try {
                String line = errReader.readLine();
                while (line != null && !Thread.currentThread().isInterrupted()) {
                    errMsg.append(line);
                    errMsg.append(System.lineSeparator());
                    line = errReader.readLine();
                }
            } catch (IOException ioe) {
                LOGGER.warn("Error reading the error stream", ioe);
            }
        }, "shell-stderr", daemon);
        Thread inThread = Easy4jThreads.newThread(() -> {
            try {
                parseExecResult(inReader);
            } catch (IOException ioe) {
                LOGGER.warn("Error reading the in stream", ioe);
            }
        }, "shell-stdout", daemon);
        try {
            errThread.start();
            inThread.start();
        } catch (IllegalStateException ise) {
            LOGGER.warn("Illegal while starting the error and in thread", ise);
        }
        try {
            exitCode = process.waitFor();
            try {
                /*
                 * 等待读取线程结束后再检查标准错误，以接收进程退出前的最后一段输出。
                 */
                errThread.join();
                inThread.join();
            } catch (InterruptedException ie) {
                LOGGER.warn("Interrupted while reading the error and in stream", ie);
            }
            completed.compareAndSet(false, true);
            if (exitCode != 0 || errMsg.length() > 0) {
                throw new ExitCodeException(exitCode, errMsg.toString());
            }
        } catch (InterruptedException ie) {
            throw new IOException(ie.toString());
        } finally {
            if (timeoutTask != null) {
                timeoutTask.cancel(false);
                timeoutExecutor.shutdown();
            }
            /*
             * 取消超时任务后关闭输出流，并将已结束的进程从全局容器中移除。
             */
            try {
                inReader.close();
            } catch (IOException ioe) {
                LOGGER.warn("Error while closing the input stream", ioe);
            }
            if (!completed.get()) {
                errThread.interrupt();
            }
            try {
                errReader.close();
            } catch (IOException ioe) {
                LOGGER.warn("Error while closing the error stream", ioe);
            }
            ProcessContainer.removeProcess(process);
            process.destroy();
            lastTime = System.currentTimeMillis();
        }
    }

    /**
     * 向 ProcessBuilder 提供待执行命令和参数。
     *
     * @return 非空数组，首项为可执行程序，其余项为程序参数
     */
    protected abstract String[] getExecString();

    /**
     * 在读取线程中处理子进程的标准输出。
     *
     * @param lines 标准输出读取器，由执行过程负责关闭
     * @throws IOException 无法读取输出时抛出
     */
    protected abstract void parseExecResult(BufferedReader lines) throws IOException;

    /**
     * 取得最近一次启动的子进程。
     *
     * @return 子进程实例，未启动时返回 null
     */
    public Process getProcess() {
        return process;
    }

    /**
     * 取得最近一次完成的子进程退出码。
     *
     * @return 进程退出码，尚未取得退出状态时为零
     */
    public int getExitCode() {
        return exitCode;
    }

    /**
     * 将本次进程标记为超时。
     */
    private void setTimedOut() {
        this.timedOut.set(true);
    }

    /**
     * 在超时任务触发时终止仍在运行且尚未完成清理的进程。
     */
    private void terminateOnTimeout() {
        Process activeProcess = getProcess();
        if (activeProcess != null && activeProcess.isAlive() && !completed.get()) {
            setTimedOut();
            activeProcess.destroy();
        }
    }

    /**
     * 记录子进程退出码及标准错误文本的 I/O 异常。
     */
    public static class ExitCodeException extends IOException {

        int exitCode;

        /**
         * 创建带进程退出信息的异常。
         *
         * @param exitCode 进程退出码
         * @param message  标准错误文本，可为空字符串
         */
        public ExitCodeException(int exitCode, String message) {
            super(message);
            this.exitCode = exitCode;
        }

        /**
         * 返回子进程退出码。
         *
         * @return 触发异常的退出码
         */
        public int getExitCode() {
            return exitCode;
        }
    }

    /**
     * 在当前类加载器内并发保存已启动的子进程，供正常退出或集中清理时移除。
     */
    public static class ProcessContainer extends ConcurrentHashMap<Integer, Process> {

        private static final ProcessContainer container = new ProcessContainer();

        /**
         * 创建共享的进程登记容器。
         */
        private ProcessContainer() {
            super();
        }

        /**
         * 获取当前类加载器中的共享进程登记容器。
         *
         * @return 保存登记进程的并发映射
         */
        public static final ProcessContainer getInstance() {
            return container;
        }

        /**
         * 登记新启动的进程。
         *
         * @param process 非空子进程
         */
        public static void putProcess(Process process) {
            getInstance().put(process.hashCode(), process);
        }

        /**
         * 读取当前登记的进程数量。
         *
         * @return 容器中记录的进程数
         */
        public static int processSize() {
            return getInstance().size();
        }

        /**
         * 移除已结束或已清理的子进程。
         *
         * @param process 非空子进程
         */
        public static void removeProcess(Process process) {
            getInstance().remove(process.hashCode());
        }

        /**
         * 尝试终止调用时可见的子进程，终止单个进程失败时记录日志并继续。
         */
        public static void destroyAllProcess() {
            Set<Entry<Integer, Process>> set = getInstance().entrySet();
            for (Entry<Integer, Process> entry : set) {
                try {
                    entry.getValue().destroy();
                } catch (Exception e) {
                    LOGGER.error("Destroy All Processes error", e);
                }
            }

            LOGGER.info("close {} executing process tasks", set.size());
        }
    }
}
