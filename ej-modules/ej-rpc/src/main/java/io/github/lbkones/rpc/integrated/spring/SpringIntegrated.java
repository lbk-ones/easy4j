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

import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.rpc.client.GeneralizedInvoke;
import io.github.lbkones.rpc.client.RpcClientFactory;
import io.github.lbkones.rpc.client.RpcProxyFactory;
import io.github.lbkones.rpc.client.RpcUrl;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.domain.FilterAttributes;
import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.rpc.exception.RpcException;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.integrated.ServerInstanceInit;
import io.github.lbkones.rpc.integrated.spring.annotations.RpcProxy;
import io.github.lbkones.rpc.integrated.spring.annotations.RpcService;
import io.github.lbkones.rpc.protocol.RpcProtocols;
import io.github.lbkones.rpc.server.DefaultServerNode;
import io.github.lbkones.rpc.server.RpcServer;
import io.github.lbkones.rpc.utils.RpcShutdown;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.core.env.Environment;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.util.ClassUtils;

import javax.sql.DataSource;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 将 RPC 配置、数据源、服务导出和代理注入接入 Spring 容器生命周期。
 * 根容器刷新时初始化注册中心和已启用的监听器，容器销毁时释放 RPC 资源。
 */
@Configuration
@Slf4j
public class SpringIntegrated implements ApplicationListener<ContextRefreshedEvent>, ApplicationContextAware,
        BeanPostProcessor, DisposableBean {
    /**
     * 连接管理器在当前容器中的约定名称。
     */
    private static final String CONNECTION_MANAGER_BEAN = "springConnectionManager";
    /**
     * RPC 配置适配器的约定名称。
     */
    private static final String CONFIG_BEAN = "springRpcConfig";
    /**
     * 服务实例工厂的约定名称。
     */
    private static final String SERVER_INSTANCE_BEAN = "springServerInstanceInit";
    /**
     * RPC 运行时配置的历史 Bean 名称，保留应用通过名称注入的行为。
     */
    private static final String RUNTIME_CONFIG_BEAN =
            RpcProperties.PREFIX + "-io.github.lbkones.rpc.integrated.spring.E4jRpcConfigSpring";
    /**
     * 排除代理附带的 Spring 接口，防止暴露框架内部方法。
     */
    private static final String SPRING_PACKAGE = "org.springframework.";

    /**
     * 已注入的代理引用，导出完成后按引用校验并选择本地路由。
     */
    private final List<Reference> references = new CopyOnWriteArrayList<>();
    /**
     * 当前容器注入到 RPC 工厂的集成组件，关闭时逐个撤销。
     */
    private final List<Object> integrations = new ArrayList<>();
    /**
     * 负责扫描契约及提供 RPC 配置的根 Spring 容器。
     */
    private ApplicationContext springContext;

    /**
     * 由 JVM 停机钩子关闭根容器的回调，容器正常销毁时撤销登记。
     */
    private AutoCloseable shutdownContext;
    /**
     * 当前容器导出的本地服务和对应网络监听。
     */
    private RpcServer server;
    /**
     * 防止重复处理容器刷新事件。
     */
    private boolean initialized;

    /**
     * 导出就绪后，允许晚创建的 Spring Bean 立即绑定代理路由。
     */
    private volatile boolean routesReady;

    /**
     * 创建 Spring 管理的服务实例访问入口。
     */
    @Bean(name = SERVER_INSTANCE_BEAN)
    public ServerInstanceInit springServerInstanceInit() {
        return new SpringServerInstanceInit();
    }

    /**
     * 使用应用的数据源作为 JDBC 注册中心的默认连接。
     */
    @Bean(name = CONNECTION_MANAGER_BEAN)
    @ConditionalOnBean(DataSource.class)
    public SpringConnectionManager springConnectionManager() {
        return new SpringConnectionManager();
    }

    /**
     * 提供从 Spring 环境解析的 RPC 配置。
     */
    @Bean(name = CONFIG_BEAN)
    public SpringE4jRpcConfig springRpcConfig() {
        return new SpringE4jRpcConfig();
    }

    /**
     * 保留原有 Spring RPC 配置 Bean，从统一配置生成其运行时快照。
     *
     * @param environment 当前应用环境
     * @return 可供既有 Spring 调用方注入的配置
     */
    @Bean(name = RUNTIME_CONFIG_BEAN)
    public E4jRpcConfigSpring rpcRuntimeConfiguration(Environment environment) {
        return new E4jRpcConfigSpring(Easy4j.getEjSysPropertiesFromEnv(environment), springContext);
    }

    /**
     * 注册上下文回调，客户端模式关闭本地监听时仍可使用。
     *
     * @return 共享 RPC 运行时的上下文适配器
     */
    @Bean
    public ContextRpcClient contextRpcClient() {
        return new ContextRpcClient();
    }

    /**
     * 为应用提供可注入的泛化调用代理。
     */
    @Bean
    public GeneralizedInvoke generalizedInvoke() {
        return RpcProxyFactory.getGeneralizedProxy();
    }

    /**
     * 根容器完成刷新后初始化注册中心，导出服务并完成远端引用启动检查。
     * 仅处理所属根容器的首次事件，启动失败时释放已经登记的资源。
     *
     * @param event 应用上下文已刷新事件
     * @throws RuntimeException 注册、监听或远程引用校验失败
     */
    @Override
    public synchronized void onApplicationEvent(ContextRefreshedEvent event) {
        if (initialized || event.getApplicationContext() != springContext || springContext.getParent() != null) {
            return;
        }
        initialized = true;
        try {
            if (springContext instanceof ConfigurableApplicationContext context) {
                shutdownContext = context::close;
                RpcShutdown.track(shutdownContext, RpcShutdown.Phase.CONTEXT);
            }
            for (String name : List.of(CONNECTION_MANAGER_BEAN, CONFIG_BEAN, SERVER_INSTANCE_BEAN)) {
                if (springContext.containsBean(name)) {
                    Object integration = springContext.getBean(name);
                    IntegratedFactory.register(integration);
                    integrations.add(integration);
                }
            }
            E4jRpcConfig config = IntegratedFactory.getConfig();
            RpcProtocols.get(config.getClient().getProtocol());
            if (config.getRegisterType() != RegisterType.NONE) {
                IntegratedFactory.getRegistry(config).start();
            } else {
                log.info("Easy4j RPC 未启用注册中心。未指定注册类型且无可用数据源时默认直连，"
                        + "远程单播可设置 easy4j.rpc.client.host 或 easy4j.rpc.reference.<服务名>.url");
            }
            if (!config.getServer().isDisabled()) {
                server = new RpcServer(config);
                exportServices(config);
            }
            resolveReferences();
            if (server != null) {
                server.bind();
                RpcClientFactory.setLocalServer(server);
            }
            routesReady = true;
            checkReferences(config);
        } catch (RuntimeException e) {
            clear();
            throw e;
        }
    }

    /**
     * 导出所有启用的服务契约及其版本。
     */
    private void exportServices(E4jRpcConfig config) {
        String application = config.getServer().getServerName();
        for (String beanName : springContext.getBeanNamesForAnnotation(RpcService.class)) {
            Object target = springContext.getBean(beanName);
            Class<?> targetClass = AopUtils.getTargetClass(target);
            RpcService implementation = targetClass.getAnnotation(RpcService.class);
            if (implementation != null && implementation.disabled()) {
                continue;
            }
            Set<Class<?>> interfaces = ClassUtils.getAllInterfacesForClassAsSet(targetClass);
            if (interfaces.isEmpty() && implementation != null) {
                export(targetClass, target, implementation, implementation.version(), application);
            }
            for (Class<?> api : interfaces) {
                if (!api.isInstance(target) || api.getName().startsWith(SPRING_PACKAGE)) {
                    continue;
                }
                RpcService contract = api.getAnnotation(RpcService.class);
                if (contract != null && contract.disabled()) {
                    continue;
                }
                if (implementation != null || contract != null) {
                    RpcService annotation = implementation != null && StrUtil.isNotBlank(implementation.serviceName())
                            ? implementation : contract != null ? contract : implementation;
                    export(api, target, annotation, implementation == null ? annotation.version() : implementation.version(), application);
                }
            }
        }
    }

    /**
     * 按业务服务名及可用应用别名导出契约。
     */
    private <T> void export(Class<T> api, Object target, RpcService annotation, String version, String application) {
        String service = StrUtil.blankToDefault(annotation.serviceName(), application);
        if (StrUtil.isBlank(service)) {
            throw new RpcException("Configure a service name for " + api.getName());
        }
        server.export(service, version, api, api.cast(target));
        if (StrUtil.isNotBlank(application) && !application.equals(service)
                && springContext.getBeanNamesForType(api, true, false).length == 1) {
            server.export(application, version, api, api.cast(target));
        }
    }

    /**
     * 导出完成后才判断本地匹配，显式远程配置保留其网络路由。
     */
    private void resolveReferences() {
        for (Reference reference : references) {
            resolveReference(reference, server);
        }
    }

    /**
     * 解析单个引用的最终路由，启动后创建的引用沿用同一规则。
     */
    private void resolveReference(Reference reference, RpcServer currentServer) {
        FilterAttributes attributes = reference.attributes();
        RpcUrl url = attributes.getRpcUrl();
        if (reference.inferService()) {
            String service = currentServer == null ? null : currentServer.localService(reference.api(), url.version());
            if (service == null) {
                throw new RpcException("Specify a service for @RpcProxy " + reference.location()
                        + "; no unique local export exists for " + reference.api().getName()
                        + " version " + url.version());
            }
            url = url.withService(service);
        }
        boolean matched = currentServer != null && url.service() != null
                && currentServer.exports(url.service(), url.version(), reference.api());
        if (RpcUrl.INJVM.equals(url.protocol()) && !matched) {
            throw new RpcException("Missing local RPC export for " + reference.location() + ": " + url);
        }
        if (reference.inferService() && url.broadcast()) {
            throw new RpcException("RPC broadcast requires an explicit service name: " + reference.location());
        }
        if (matched && (RpcUrl.INJVM.equals(url.protocol()) || reference.allowLocal() && !url.broadcast())) {
            url = url.local();
            attributes.setServiceName(url.service()).setRpcUrl(url).setUrl(url.toString()).setLocalServer(currentServer);
        }
    }

    /**
     * 检查每个远程引用实际使用的版本、协议和序列化方式。
     */
    private void checkReferences(E4jRpcConfig config) {
        if (!config.getClient().isCheck() || config.getRegisterType() == RegisterType.NONE) {
            return;
        }
        List<String> missing = new ArrayList<>();
        for (Reference reference : references) {
            RpcUrl url = reference.attributes().getRpcUrl();
            if (url.host() == null && !RpcUrl.INJVM.equals(url.protocol())
                    && DefaultServerNode.INSTANCE.availableNodes(url.service(), config, url.protocol(),
                    url.version(), RpcCallMetadata.effectiveSerialization(
                            url.protocol(), url.serialization(), config.getSerializableType())).isEmpty()) {
                missing.add(reference.location() + SP.EQUALS + url);
            }
        }
        if (!missing.isEmpty()) {
            throw new RpcException("No matching RPC providers for " + String.join(", ", missing));
        }
    }

    /**
     * 保存 Spring 容器，用于后续扫描、注入和配置读取。
     */
    @Override
    public void setApplicationContext(ApplicationContext context) throws BeansException {
        springContext = context;
    }

    /**
     * 在扫描范围内解析代理字段的协议、版本和直连选项，记录导出后需要确认的引用。
     * 若目标服务已经就绪，在注入前直接确认路由。
     *
     * @param bean 初始化完成的容器对象
     * @param beanName 容器对象名称，用于标记代理声明的位置
     * @return 原对象，符合条件的字段已注入代理
     * @throws IllegalArgumentException 引用目标不是接口或调用配置无效
     */
    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        Class<?> type = ClassUtils.getUserClass(bean);
        if (BeanImport.getBasePackages().stream().noneMatch(pkg -> pkg.isEmpty() || type.getName().startsWith(pkg + SP.DOT))) {
            return bean;
        }
        for (Field field : ReflectUtil.getFields(type)) {
            if (!field.isAnnotationPresent(RpcProxy.class) || Modifier.isStatic(field.getModifiers())
                    || Modifier.isFinal(field.getModifiers())) {
                continue;
            }
            RpcProxy annotation = field.getAnnotation(RpcProxy.class);
            Class<?> api = field.getType();
            if (!api.isInterface()) {
                throw new IllegalArgumentException("The field type of RpcProxy must be an interface");
            }
            String service = springContext.getEnvironment().resolvePlaceholders(annotation.value());
            RpcService contract = api.getAnnotation(RpcService.class);
            if (StrUtil.isBlank(service) && contract != null) {
                service = contract.serviceName();
            }
            String rawUrl = springContext.getEnvironment().resolvePlaceholders(annotation.url());
            String protocol = springContext.getEnvironment().resolvePlaceholders(annotation.protocol());
            String version = springContext.getEnvironment().resolvePlaceholders(annotation.version());
            String serialization = springContext.getEnvironment().resolvePlaceholders(annotation.serialization());
            E4jRpcConfig config = new E4jRpcConfigSpring(
                    Easy4j.getEjSysPropertiesFromEnv(springContext.getEnvironment()), springContext);
            if (StrUtil.isBlank(rawUrl) && StrUtil.isNotBlank(service)) {
                boolean allowDirect = !annotation.broadcast() && !RpcUrl.INJVM.equalsIgnoreCase(protocol);
                rawUrl = config.referenceUrl(service, allowDirect);
            }
            String location = beanName + SP.DOT + field.getName();
            boolean inferService = StrUtil.isBlank(service) && StrUtil.isBlank(rawUrl)
                    && (StrUtil.isBlank(protocol) || RpcUrl.INJVM.equalsIgnoreCase(protocol));
            RpcUrl parsed;
            try {
                /*
                 * 暂用契约名称构造引用，待导出目录就绪后补全实际本地服务名。
                 */
                parsed = RpcUrl.resolve(rawUrl, protocol, config.getClient().getProtocol(),
                        inferService ? api.getName() : service,
                        version, serialization, annotation.timeOut(), annotation.invokeRetryMaxCount(),
                        annotation.broadcast(), annotation.broadcastAsync());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid @RpcProxy " + location + ": " + e.getMessage(), e);
            }
            String normalized = parsed.toString();
            RpcUrl url = RpcUrl.parse(normalized, config.getClient().getProtocol());
            FilterAttributes attributes = new FilterAttributes().setServiceName(url.service()).setUrl(normalized)
                    .setRpcUrl(url).setBroadcast(url.broadcast()).setBroadcastAsync(url.broadcastAsync())
                    .setInvokeRetryMaxCount(url.retryMaxCount()).setTimeOut(url.timeoutMillis());
            Reference reference = new Reference(api, attributes, location,
                    StrUtil.isBlank(rawUrl) && StrUtil.isBlank(protocol), inferService);
            references.add(reference);
            if (routesReady) {
                resolveReference(reference, server);
            }
            ReflectUtil.setFieldValue(bean, field, RpcProxyFactory.getProxy(api, attributes));
        }
        return bean;
    }

    /**
     * 代理引用及其诊断信息。
     *
     * @param api          引用接口
     * @param attributes   代理默认调用属性
     * @param location     Spring Bean 字段位置
     * @param allowLocal   是否允许自动选择本地路由
     * @param inferService 是否从唯一匹配的本地导出推断服务名
     */
    private record Reference(Class<?> api, FilterAttributes attributes, String location, boolean allowLocal,
                             boolean inferService) {
    }

    /**
     * 在 Spring 容器销毁时释放 RPC 资源。
     */
    @Override
    public void destroy() {
        clear();
    }

    /**
     * 停止监听、关闭注册中心并撤销当前容器的集成组件。
     */
    public synchronized void clear() {
        if (!initialized) {
            return;
        }
        initialized = false;
        routesReady = false;
        references.clear();
        if (server != null) {
            server.close();
            server = null;
        }
        RpcClientFactory.setLocalServer(null);
        RpcClientFactory.close();
        DefaultServerNode.INSTANCE.unRegistry();
        try {
            IntegratedFactory.closeRegistry();
        } catch (IOException e) {
            log.warn("Cannot close RPC registry", e);
        } finally {
            integrations.forEach(IntegratedFactory::unregister);
            integrations.clear();
            RpcShutdown.untrack(shutdownContext);
            shutdownContext = null;
        }
    }
}
