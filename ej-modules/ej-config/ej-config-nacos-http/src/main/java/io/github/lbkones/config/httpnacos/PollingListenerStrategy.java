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
package io.github.lbkones.config.httpnacos;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.crypto.DigestUtil;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/**
 * 定时轮询监听策略（v3.x）
 * <br/>
 * 原理：定期轮询获取配置，与本地缓存对比，如有变更则触发回调
 * <br/>
 * 支持用户名密码认证和AccessKey/SecretKey签名认证
 */
public class PollingListenerStrategy implements ConfigListenerStrategy {

    private static final int POLLING_INTERVAL = 10000;
    private static final String CHARSET = "UTF-8";

    private String serverAddr;
    private String namespace;
    private Map<String, ConfigCache> configCacheMap;
    private Map<String, PollingTask> pollingTasks;
    private ExecutorService executorService;
    private NacosAuthHelper authHelper;

    private static class PollingTask {
        volatile boolean running = true;
        Future<?> future;
    }

    public PollingListenerStrategy(String serverAddr, String namespace,
                                   Map<String, ConfigCache> configCacheMap,
                                   ExecutorService executorService) {
        this(serverAddr, namespace, configCacheMap, executorService, null);
    }

    public PollingListenerStrategy(String serverAddr, String namespace,
                                   Map<String, ConfigCache> configCacheMap,
                                   ExecutorService executorService,
                                   NacosAuthHelper authHelper) {
        this.serverAddr = serverAddr;
        this.namespace = namespace;
        this.configCacheMap = configCacheMap;
        this.executorService = executorService;
        this.authHelper = authHelper;
        this.pollingTasks = new ConcurrentHashMap<>();
    }

    @Override
    public void startListening(String dataId, String group, ConfigChangeCallback callback) throws Exception {
        String taskKey = dataId + "#" + group;

        if (pollingTasks.containsKey(taskKey)) {
            System.out.println(LogUtil.compact("[Polling] Listening already started for " + taskKey));
            return;
        }

        PollingTask task = new PollingTask();
        task.future = executorService.submit(() -> {
            doPollingListen(dataId, group, callback, task);
        });

        pollingTasks.put(taskKey, task);
        System.out.println(LogUtil.compact("[Polling] Started listening: " + taskKey));
    }

    private void doPollingListen(String dataId, String group,
                                 ConfigChangeCallback callback, PollingTask task) {
        while (task.running) {
            try {
                ensureAuthenticated();

                String newContent = getRemoteConfig(dataId, group);

                String cacheKey = dataId + "#" + group;
                ConfigCache cache = configCacheMap.get(cacheKey);
                String newMd5 = DigestUtil.md5Hex(newContent);
                if (cache == null || !cache.md5.equals(newMd5)) {
                    updateCache(dataId, group, newContent);
                    callback.onConfigChanged(dataId, group, newContent);
                }
                if (!task.running) break;

                Thread.sleep(POLLING_INTERVAL);

            } catch (InterruptedException e) {
                if (task.running) {
                    System.err.println(LogUtil.compact("[Polling] Interrupted: " + e.getMessage()));
                }
            } catch (Exception e) {
                System.err.println(LogUtil.compact("[Polling] Error: " + e.getMessage()));
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException ie) {
                    // ignore
                }
            }
        }
    }

    private String getRemoteConfig(String dataId, String group) throws Exception {
        ensureAuthenticated();

        String url = String.format("http://%s/nacos/v1/cs/configs", serverAddr);
        url += "?dataId=" + URLEncoder.encode(dataId, CHARSET);
        url += "&group=" + URLEncoder.encode(group, CHARSET);
        if (!namespace.isEmpty()) {
            url += "&tenant=" + URLEncoder.encode(namespace, CHARSET);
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

        return readResponse(conn);
    }

    private void updateCache(String dataId, String group, String content) {
        String cacheKey = dataId + "#" + group;
        configCacheMap.put(cacheKey, new ConfigCache(content));
    }

    private String readResponse(HttpURLConnection conn) throws Exception {
        try (InputStream is = conn.getInputStream();
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {

            byte[] buffer = new byte[1024];
            int length;
            while ((length = is.read(buffer)) != -1) {
                baos.write(buffer, 0, length);
            }

            return baos.toString(CHARSET);
        } catch (IOException e) {
            if (conn.getResponseCode() >= 400) {
                try (InputStream is = conn.getErrorStream();
                     ByteArrayOutputStream baos = new ByteArrayOutputStream()) {

                    byte[] buffer = new byte[1024];
                    int length;
                    while ((length = is.read(buffer)) != -1) {
                        baos.write(buffer, 0, length);
                    }

                    return baos.toString(CHARSET);
                }
            }
            throw e;
        }
    }

    private void ensureAuthenticated() {
        if (authHelper != null && authHelper.needRefreshToken()) {
            authHelper.login();
        }
    }

    @Override
    public void stopListening(String dataId, String group) {
        String taskKey = dataId + "#" + group;
        PollingTask task = pollingTasks.get(taskKey);
        if (task != null) {
            task.running = false;
            task.future.cancel(true);
            pollingTasks.remove(taskKey);
            System.out.println("[Polling] Stopped listening: " + taskKey);
        }
    }

    @Override
    public String getStrategyName() {
        return "Polling (v3.x)";
    }
}
