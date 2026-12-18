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

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.util.Map;

/**
 * 执行本地命令并保留原始标准输出，适用于命令、工作目录和环境在实例生命周期内固定的场景。
 * 执行期间将输出保存在内存中，适合输出规模可控的命令。调用方按顺序使用实例。
 */
public class ShellExecutor extends AbstractShell {

    private String[] command;
    private StringBuffer output;

    /**
     * 创建使用当前进程环境及工作目录的执行器。
     *
     * @param execString 命令及参数，首项为可执行程序
     */
    public ShellExecutor(String... execString) {
        this(execString, null);
    }

    /**
     * 创建在指定目录执行命令的执行器。
     *
     * @param execString 命令及参数，首项为可执行程序
     * @param dir        子进程工作目录，为空时沿用当前工作目录
     */
    public ShellExecutor(String[] execString, File dir) {
        this(execString, dir, null);
    }

    /**
     * 创建在指定目录及环境中执行命令的执行器。
     *
     * @param execString 命令及参数，首项为可执行程序
     * @param dir        子进程工作目录，可为空
     * @param env        要追加或覆盖的环境变量，可为空
     */
    public ShellExecutor(String[] execString, File dir, Map<String, String> env) {
        this(execString, dir, env, 0L);
    }

    /**
     * 配置命令、环境、工作目录及超时时间，并复制命令参数数组供后续执行。
     *
     * @param execString 非空命令参数数组，首项为可执行程序
     * @param dir        子进程工作目录，为空时沿用当前工作目录
     * @param env        要追加或覆盖的环境变量，为空时继承当前环境
     * @param timeout    进程运行的超时时间，单位为毫秒，小于等于零时不限制
     */
    public ShellExecutor(String[] execString, File dir, Map<String, String> env, long timeout) {
        command = execString.clone();
        if (dir != null) {
            setWorkingDirectory(dir);
        }
        if (env != null) {
            setEnvironment(env);
        }
        timeOutInterval = timeout;
    }

    /**
     * 使用当前环境及工作目录执行命令并收集标准输出。
     *
     * @param cmd 命令及参数，首项为可执行程序
     * @return 进程的标准输出
     * @throws IOException 进程无法执行或报告错误时抛出
     */
    public static String execCommand(String... cmd) throws IOException {
        return execCommand(null, cmd, 0L);
    }

    /**
     * 在给定环境和超时约束下执行命令，并收集标准输出。
     *
     * @param env     要追加或覆盖的环境变量，可为空
     * @param cmd     命令及参数，首项为可执行程序
     * @param timeout 最长运行时间，单位为毫秒，小于等于零时不限制
     * @return 进程的标准输出
     * @throws IOException 进程无法执行或报告错误时抛出
     */
    public static String execCommand(Map<String, String> env, String[] cmd, long timeout) throws IOException {
        ShellExecutor exec = new ShellExecutor(cmd, null, env, timeout);
        exec.execute();
        return exec.getOutput();
    }

    /**
     * 使用给定环境变量执行命令并收集标准输出，采用默认的运行时长设置。
     *
     * @param env 要追加或覆盖的环境变量，可为空
     * @param cmd 命令及参数，首项为可执行程序
     * @return 进程的标准输出
     * @throws IOException 进程无法执行或报告错误时抛出
     */
    public static String execCommand(Map<String, String> env, String... cmd) throws IOException {
        return execCommand(env, cmd, 0L);
    }

    /**
     * 同步运行当前实例配置的命令，结束后可读取本次标准输出。
     *
     * @throws IOException 进程无法执行或报告错误时抛出
     */
    public void execute() throws IOException {
        this.run();
    }

    /**
     * 为底层进程执行器提供本实例保存的命令参数。
     *
     * @return 命令和参数数组
     */
    @Override
    protected String[] getExecString() {
        return command;
    }

    /**
     * 将标准输出按字符读入当前实例的结果缓冲区。
     *
     * @param lines 标准输出读取器，由执行基类负责关闭
     * @throws IOException 无法读取标准输出时抛出
     */
    @Override
    protected void parseExecResult(BufferedReader lines) throws IOException {
        output = new StringBuffer();
        char[] buf = new char[1024];
        int nRead;
        String line = "";
        while ((nRead = lines.read(buf, 0, buf.length)) > 0) {
            line = new String(buf, 0, nRead);
            output.append(line);
        }
    }

    /**
     * 获取最近一次标准输出的读取结果。
     *
     * @return 标准输出文本，尚未读取输出时返回空字符串
     */
    public String getOutput() {
        return (output == null) ? "" : output.toString();
    }

    /**
     * 生成供日志展示的命令文本，含空格的参数外加双引号。
     *
     * @return 当前命令和参数的展示文本
     */
    @Override
    public String toString() {
        StringBuilder builder = new StringBuilder();
        String[] args = getExecString();
        for (String s : args) {
            if (s.indexOf(' ') >= 0) {
                builder.append('"').append(s).append('"');
            } else {
                builder.append(s);
            }
            builder.append(' ');
        }
        return builder.toString();
    }
}
