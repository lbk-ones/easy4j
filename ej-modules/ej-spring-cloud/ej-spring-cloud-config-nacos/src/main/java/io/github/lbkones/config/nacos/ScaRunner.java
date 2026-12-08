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
package io.github.lbkones.config.nacos;

import cn.hutool.core.util.StrUtil;
import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.google.common.collect.Maps;
import easy4j.infra.base.properties.EjSysProperties;
import easy4j.infra.base.properties.NacosPropetiesParse;
import easy4j.infra.base.resolve.StandAbstractEasy4jResolve;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.SysConstant;
import easy4j.infra.common.utils.SysLog;
import io.github.lbkones.config.api.ConfigCenterFactory;
import jodd.util.StringPool;
import lombok.extern.slf4j.Slf4j;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import io.github.lbkones.pure.Easy4jThreads;
import org.springframework.core.env.Environment;
import java.util.concurrent.Executors;

/**
 * ScaRunner
 *
 * @author bokun.li
 * @date 2025-05
 */
@Slf4j
public class ScaRunner extends StandAbstractEasy4jResolve implements InitializingBean, CommandLineRunner, DisposableBean {

    @Autowired(required = false)
    NacosConfigManager nacosConfigManager;
    @Autowired
    Environment environment;
    private final List<Runnable> removals = new ArrayList<>();
    private final ExecutorService executor = Easy4jThreads.newSingleThreadExecutor(
            "nacos-listen-", task -> {
                Thread thread = new Thread(task, "nacos-listen");
                thread.setDaemon(true);
                return thread;
            });

    /**
     * 移除本轮应用注册的 Nacos 监听器，并停止其回调执行器。
     */
    @Override
    public void destroy() {
        try {
            removals.forEach(Runnable::run);
        } finally {
            executor.shutdownNow();
        }
    }

    @Override
    public void afterPropertiesSet() throws Exception {

    }

    /**
     * 在所属应用启动后，根据当前环境的 Nacos 配置建立订阅。
     *
     * @param args 启动时传入的命令行参数
     */
    @Override
    public void run(String... args) throws Exception {
        if (nacosConfigManager == null) return;
        NacosPropetiesParse build = NacosPropetiesParse.build(environment, true);
        List<NacosPropetiesParse.NacosDataId> dataIds = build.getDataIds();
        ConfigService configService = nacosConfigManager.getConfigService();
        // 在注册监听时确定订阅中心。Nacos 回调线程无需推断所属应用。
        var configCenter = ConfigCenterFactory.get(environment);
        for (NacosPropetiesParse.NacosDataId dataId_ : dataIds) {
            String group = dataId_.getGroup();
            String dataId = dataId_.getDataId();
            String s = group + "@" + dataId;
            log.info(SysLog.compact("please check! config listen in " + s));
            Listener listener = new Listener() {
                /**
                 * 返回当前应用复用的 Nacos 监听线程执行器。
                 *
                 * @return 当前应用的回调执行器
                 */
                @Override
                public Executor getExecutor() {
                    return executor;
                }

                /**
                 * 解析 Nacos 变更通知，更新当前应用的配置订阅中心。
                 *
                 * @param configInfo Nacos 返回的配置文本，空内容表示数据项无有效配置
                 */
                @Override
                public void receiveConfigInfo(String configInfo) {

                    log.info(SysLog.compact("Nacos configuration updated: " + s));

                    String trim = StrUtil.trim(configInfo);
                    if (StrUtil.isBlank(trim)) {
                        return;
                    }
                    StringReader stringReader = new StringReader(trim);
                    Properties properties = new Properties();
                    try {
                        properties.load(stringReader);
                        Map<@Nullable String, @Nullable String> res = Maps.newHashMap();
                        for (Object o : properties.keySet()) {
                            Object o1 = properties.get(o);
                            res.put(String.valueOf(o), String.valueOf(o1));
                        }
                        configCenter.change(res);
                    } catch (IOException ignored) {

                    }

                }
            };
            configService.addListener(dataId, group, listener);
            removals.add(() -> configService.removeListener(dataId, group, listener));
        }
        log.info(SysLog.compact("nacos config " + SysConstant.PARAM_PREFIX + " has been listen... "));
    }
}
