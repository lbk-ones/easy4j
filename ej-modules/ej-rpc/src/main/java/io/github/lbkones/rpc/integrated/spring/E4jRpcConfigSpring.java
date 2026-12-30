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
package io.github.lbkones.rpc.integrated.spring;

import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.registry.nacos.NacosRegistryConfig;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.integrated.DefaultConnectionManager;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.context.ApplicationContext;

import javax.sql.DataSource;
import java.util.function.Supplier;

/**
 * 将 Spring 应用的统一属性转换为可注入的 RPC 运行配置。
 * 启动时使用完整配置，运行中按需读取当前应用的相关属性，不保留配置源或容器引用。
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class E4jRpcConfigSpring extends E4jRpcConfig {

    /**
     * 使用统一默认值构建运行时配置。
     */
    public E4jRpcConfigSpring() {
    }

    /**
     * 从应用环境创建运行时配置。禁用自动建表时沿用无注册中心模式，
     * 一并跳过 JDBC 建表、订阅轮询和服务端定时心跳，保留直连和 Nacos。
     *
     * @param properties 当前应用绑定的全局配置和 RPC 属性
     * @param context 当前应用的 Spring 容器，脱离容器只验证属性时可为空
     * @throws IllegalArgumentException 注册类型或地址简写无效
     */
    E4jRpcConfigSpring(EjSysProperties properties, ApplicationContext context) {
        this(properties.getRpc(), properties.getDisabled().getDb().isAutoddl(), context,
                properties::getDataSourceUrl,
                () -> NacosPropetiesParse.forRegistry(properties, properties.getRpc().getRegistryNacos()));
    }

    /**
     * 根据注册方式按需读取主库或公共 Nacos 配置。读取函数仅在本次构造期间使用。
     *
     * @param rpc 当前应用的 RPC 属性
     * @param autoDdlDisabled 是否禁用自动建表及相关的 JDBC 注册任务
     * @param context 用于探测应用数据源的容器，为空时跳过探测
     * @param dataSourceUrl 读取应用主库简写，未指定时可返回 null
     * @param registryNacos 合并 RPC 与公共 Nacos 配置的读取函数
     * @throws IllegalArgumentException 注册类型或地址简写无效时抛出
     */
    E4jRpcConfigSpring(RpcProperties rpc, boolean autoDdlDisabled, ApplicationContext context,
                       Supplier<String> dataSourceUrl, Supplier<RpcProperties.Nacos> registryNacos) {
        super(rpc, autoDdlDisabled);
        if (getRegisterType() == RegisterType.NACOS) {
            setRegistryNacos(new NacosRegistryConfig(registryNacos.get()));
            return;
        }
        /*
         * 仅缺省注册类型且没有任何注册库来源时使用直连。显式选择 JDBC 的应用仍保留
         * 启动校验，连接异常不能被误判为未配置。只检查 Bean 定义，避免提前初始化数据源。
         */
        if (context != null && getRegisterType() == RegisterType.JDBC
                && !rpc.hasExplicitRegisterType() && !hasExplicitRegistryJdbcUrl()
                && StrUtil.isBlank(dataSourceUrl.get())
                && StrUtil.isBlank(context.getEnvironment().getProperty(SysConstant.DB_URL_STR))
                && context.getBeanNamesForType(DataSource.class, true, false).length == 0
                && IntegratedFactory.getConnectionManager() == DefaultConnectionManager.INSTANCE
                && StrUtil.isBlank(getRegistryJdbcUrl())) {
            setRegisterType(RegisterType.NONE);
        }
    }
}
