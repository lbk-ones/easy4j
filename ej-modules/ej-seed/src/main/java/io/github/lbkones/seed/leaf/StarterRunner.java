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
package io.github.lbkones.seed.leaf;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.context.AutoRegisterContext;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.seed.CommonKey;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.ApplicationContext;

import jakarta.annotation.Resource;

/**
 * 在所属应用刷新时注册雪花生成器，启动完成后初始化号段服务。
 *
 * @author bokun.li
 * @date 2025-05
 */
public class StarterRunner implements CommandLineRunner, AutoRegisterContext {

    @Resource
    private ApplicationContext applicationContext;

    @Resource
    private LeafGenIdService idGenService;

    /**
     * 由号段服务根据当前应用的建表配置决定是否需要预加载和刷新。
     *
     * @param args 启动参数，本回调不解析
     * @throws Exception 号段服务初始化失败
     */
    @Override
    public void run(String... args) throws Exception {
        idGenService.init();
    }

    /**
     * 首次引用生成器会确定工作节点号，先绑定当前应用，避免启动回调读取其他应用的开关。
     *
     * @param easy4jContext 接收雪花主键服务的框架上下文
     */
    @Override
    public void registerToContext(Easy4jContext easy4jContext) {
        try (var ignored = Easy4j.useApplicationContext(applicationContext)) {
            easy4jContext.register(CommonKey.getCommonKey());
        }
    }
}
