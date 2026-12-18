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
package io.github.lbkones.confignacoshttp;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.core.LogUtil;

/**
 * ==================== 核心客户端：统一入口 ====================
 */

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import lombok.Getter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * 版本兼容的Nacos HTTP客户端
 * <br/>
 * 支持Nacos 2.x/3.x版本自动检测和认证功能
 * <br/>
 * 认证方式：
 * 1. 用户名密码认证：通过login接口获取token
 * 2. AccessKey/SecretKey签名认证
 */
public class CompatibleNacosHttpClient {

    private final String serverAddr;
    private final String namespace;
    /**
     * -- GETTER --
     *  获取使用的策略
     */
    @Getter
    private ConfigListenerStrategy strategy;
    /**
     * -- GETTER --
     *  获取检测到的版本
     */
    @Getter
    private NacosVersionDetector.NacosVersion detectedVersion;

    private NacosAuthHelper authHelper;

    private final ExecutorService executorService;
    private final Map<String, ConfigCache> configCacheMap;
    private final Map<String, ConfigListener> listenerMap;
    private final ReentrantReadWriteLock lock;
    private volatile boolean shutdown = false;

    public interface ConfigListener {
        void onConfigChange(String dataId, String group, String newContent);
    }

    /**
     * 从服务地址简写创建客户端，未提供凭据时匿名访问。使用完毕后调用 shutdown。
     *
     * @param serverAddr Nacos HTTP 地址或连接简写
     * @param namespace 命名空间，允许为空
     * @throws Exception 版本探测或监听策略初始化失败
     */
    public CompatibleNacosHttpClient(String serverAddr, String namespace) throws Exception {
        this(serverAddr, namespace, null, null);
    }

    /**
     * 使用用户名密码认证，缺失的简写字段回退到分项。调用方负责调用 shutdown 释放监听资源。
     *
     * @param serverAddr Nacos HTTP 地址或连接简写
     * @param namespace 命名空间，允许为空
     * @param username 备用用户名，允许为空
     * @param password 备用密码，允许为空
     * @throws Exception 版本探测或监听策略初始化失败
     */
    public CompatibleNacosHttpClient(String serverAddr, String namespace, String username, String password) throws Exception {
        ConnectionString connection = ConnectionString.parse(serverAddr).withDefaults(username, password);
        this.serverAddr = connection.url();
        this.namespace = namespace == null ? "" : namespace;
        this.executorService = Easy4jThreads.newCachedThreadPool("nacos-http-listener-");
        this.configCacheMap = new ConcurrentHashMap<>();
        this.listenerMap = new ConcurrentHashMap<>();
        this.lock = new ReentrantReadWriteLock();

        if (connection.username() != null && connection.password() != null) {
            this.authHelper = new NacosAuthHelper(
                    this.serverAddr, namespace, connection.username(), connection.password());
        }

        detectAndInitStrategy();
    }

    /**
     * 使用访问键和密钥签名，调用方负责调用 shutdown 释放监听资源。
     *
     * @param serverAddr Nacos HTTP 地址或带访问键和密钥的简写
     * @param namespace 命名空间，允许为空
     * @param accessKey 备用访问键，允许为空
     * @param secretKey 备用密钥，允许为空
     * @param signType 签名方式
     * @throws Exception 版本探测或监听策略初始化失败
     */
    public CompatibleNacosHttpClient(String serverAddr, String namespace, String accessKey, String secretKey, String signType) throws Exception {
        ConnectionString connection = ConnectionString.parse(serverAddr).withDefaults(accessKey, secretKey);
        this.serverAddr = connection.url();
        this.namespace = namespace == null ? "" : namespace;
        this.executorService = Easy4jThreads.newCachedThreadPool("nacos-http-listener-");
        this.configCacheMap = new ConcurrentHashMap<>();
        this.listenerMap = new ConcurrentHashMap<>();
        this.lock = new ReentrantReadWriteLock();

        if (connection.username() != null && connection.password() != null) {
            this.authHelper = new NacosAuthHelper(
                    this.serverAddr, namespace, connection.username(), connection.password(), signType);
        }

        detectAndInitStrategy();
    }

    private void detectAndInitStrategy() throws Exception {
        System.out.println(LogUtil.compact("========== Detecting Nacos Version =========="));



        NacosVersionDetector detector = new NacosVersionDetector(serverAddr);
        this.detectedVersion = detector.detect();

        String property = Easy4j.getEjSysProperties().getNacosHttpVersion();
        if(StrUtil.isNotBlank(property)){
            this.detectedVersion = NacosVersionDetector.NacosVersion.from(property);
            System.out.println(LogUtil.compact("Version specification: " + this.detectedVersion));
        }

        System.out.println(LogUtil.compact("Detected Version: " + detectedVersion.getVersionName()));

        switch (detectedVersion) {
            case V1_X:
            case V2_X:
                this.strategy = new LongPollingListenerStrategy(
                    serverAddr, namespace, adaptCacheMap(), executorService, authHelper);
                System.out.println(LogUtil.compact("Using Strategy: " + strategy.getStrategyName()));
                break;

            case V3_X:
                this.strategy = new PollingListenerStrategy(
                    serverAddr, namespace, adaptCacheMap(), executorService, authHelper);
                System.out.println(LogUtil.compact("Using Strategy: " + strategy.getStrategyName()));
                break;

            case UNKNOWN:
            default:
                System.out.println(LogUtil.compact("Warning: Unknown version, fallback to Polling strategy"));
                this.strategy = new PollingListenerStrategy(
                    serverAddr, namespace, adaptCacheMap(), executorService, authHelper);
                break;
        }

        System.out.println(LogUtil.compact("==========================================\n"));
    }

    private Map<String, ConfigCache> adaptCacheMap() {
        return configCacheMap;
    }

    /**
     * 获取配置
     */
    public String getConfig(String dataId, String group) throws Exception {
        ensureAuthenticated();

        String url = String.format("http://%s/nacos/v1/cs/configs", serverAddr);
        url += "?dataId=" + URLEncoder.encode(dataId, StandardCharsets.UTF_8);
        url += "&group=" + URLEncoder.encode(group, StandardCharsets.UTF_8);
        if (!namespace.isEmpty()) {
            url += "&tenant=" + URLEncoder.encode(namespace, StandardCharsets.UTF_8);
        }

        if (authHelper != null) {
            url = authHelper.addAuthParams(url);
        }

        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);

        if (authHelper != null) {
            authHelper.setAuthHeader(conn);
        }

        String response = readResponse(conn);

        String cacheKey = dataId + "#" + group;
        lock.writeLock().lock();
        try {
            configCacheMap.put(cacheKey, new ConfigCache(response));
        } finally {
            lock.writeLock().unlock();
        }

        return response;
    }

    /**
     * 发布配置
     */
    public boolean publishConfig(String dataId, String group, String content) throws Exception {
        ensureAuthenticated();

        String url = String.format("http://%s/nacos/v1/cs/configs", serverAddr);

        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);
        conn.setDoOutput(true);

        if (authHelper != null) {
            authHelper.setAuthHeader(conn);
        }

        String body = "dataId=" + URLEncoder.encode(dataId, StandardCharsets.UTF_8) +
                     "&group=" + URLEncoder.encode(group, StandardCharsets.UTF_8) +
                     "&content=" + URLEncoder.encode(content, StandardCharsets.UTF_8);

        if (!namespace.isEmpty()) {
            body += "&tenant=" + URLEncoder.encode(namespace, StandardCharsets.UTF_8);
        }

        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
            os.flush();
        }

        String response = readResponse(conn);
        return "true".equalsIgnoreCase(response.trim());
    }

    /**
     * 删除配置
     */
    public boolean removeConfig(String dataId, String group) throws Exception {
        ensureAuthenticated();

        String url = String.format("http://%s/nacos/v1/cs/configs", serverAddr);
        url += "?dataId=" + URLEncoder.encode(dataId, StandardCharsets.UTF_8);
        url += "&group=" + URLEncoder.encode(group, StandardCharsets.UTF_8);
        if (!namespace.isEmpty()) {
            url += "&tenant=" + URLEncoder.encode(namespace, StandardCharsets.UTF_8);
        }

        if (authHelper != null) {
            url = authHelper.addAuthParams(url);
        }

        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("DELETE");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);

        if (authHelper != null) {
            authHelper.setAuthHeader(conn);
        }

        String response = readResponse(conn);

        String cacheKey = dataId + "#" + group;
        lock.writeLock().lock();
        try {
            configCacheMap.remove(cacheKey);
        } finally {
            lock.writeLock().unlock();
        }

        return "true".equalsIgnoreCase(response.trim());
    }

    /**
     * 添加配置监听
     */
    public void addListener(String dataId, String group, ConfigListener listener) throws Exception {
        String cacheKey = dataId + "#" + group;
        listenerMap.put(cacheKey, listener);
        strategy.startListening(dataId, group, listener::onConfigChange);
        try {
            getConfig(dataId, group);
        } catch (Exception e) {
            System.err.println("Failed to get initial config: " + e.getMessage());
        }


    }

    /**
     * 移除配置监听
     */
    public void removeListener(String dataId, String group) {
        String cacheKey = dataId + "#" + group;
        listenerMap.remove(cacheKey);
        strategy.stopListening(dataId, group);
    }

    /**
     * 确保已认证
     */
    private void ensureAuthenticated() {
        if (authHelper != null && authHelper.needRefreshToken()) {
            authHelper.login();
        }
    }

    private String readResponse(HttpURLConnection conn) throws Exception {
        try (InputStream is = conn.getInputStream();
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {

            byte[] buffer = new byte[1024];
            int length;
            while ((length = is.read(buffer)) != -1) {
                baos.write(buffer, 0, length);
            }

            return baos.toString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            if (conn.getResponseCode() >= 400) {
                try (InputStream is = conn.getErrorStream();
                     ByteArrayOutputStream baos = new ByteArrayOutputStream()) {

                    byte[] buffer = new byte[1024];
                    int length;
                    while ((length = is.read(buffer)) != -1) {
                        baos.write(buffer, 0, length);
                    }

                    return baos.toString(StandardCharsets.UTF_8);
                }
            }
            throw e;
        }
    }

    public void shutdown() {
        shutdown = true;
        executorService.shutdown();
        try {
            executorService.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            executorService.shutdownNow();
        }
    }

    /**
     * 获取认证助手
     */
    public NacosAuthHelper getAuthHelper() {
        return authHelper;
    }

}
