package easy4j.infra.rpc.integrated.spring;

import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import easy4j.infra.rpc.client.GeneralizedInvoke;
import easy4j.infra.rpc.client.RpcClientFactory;
import easy4j.infra.rpc.client.RpcProxyFactory;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.domain.FilterAttributes;
import easy4j.infra.rpc.enums.RegisterType;
import easy4j.infra.rpc.exception.RpcException;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import easy4j.infra.rpc.integrated.ServerInstanceInit;
import easy4j.infra.rpc.integrated.spring.annotations.RpcProxy;
import easy4j.infra.rpc.integrated.spring.annotations.RpcService;
import easy4j.infra.rpc.protocol.RpcProtocols;
import easy4j.infra.rpc.registry.RegistryFactory;
import easy4j.infra.rpc.server.DefaultServerNode;
import easy4j.infra.rpc.server.RpcServer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.util.ClassUtils;

import javax.sql.DataSource;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 将 RPC 配置、数据源、服务导出和代理注入接入 Spring 容器生命周期。
 * 根容器刷新时初始化注册中心和已启用的监听器，容器销毁时释放 RPC 资源。
 */
@Configuration
@EnableConfigurationProperties(E4jRpcConfigSpring.class)
@Slf4j
public class SpringIntegrated implements ApplicationListener<ContextRefreshedEvent>, ApplicationContextAware,
        BeanPostProcessor, DisposableBean {
    private final Set<String> references = ConcurrentHashMap.newKeySet();
    private final List<Object> integrations = new ArrayList<>();
    private ApplicationContext springContext;
    private RpcServer server;
    private boolean initialized;

    @Bean
    public ServerInstanceInit springServerInstanceInit() {
        return new SpringServerInstanceInit();
    }

    @Bean
    @ConditionalOnBean(DataSource.class)
    public SpringConnectionManager springConnectionManager() {
        return new SpringConnectionManager();
    }

    @Bean
    public SpringE4jRpcConfig springRpcConfig() {
        return new SpringE4jRpcConfig();
    }

    @Bean
    public GeneralizedInvoke generalizedInvoke() {
        return RpcProxyFactory.getGeneralizedProxy();
    }

    @Override
    public synchronized void onApplicationEvent(ContextRefreshedEvent event) {
        if (initialized || event.getApplicationContext() != springContext || springContext.getParent() != null) {
            return;
        }
        initialized = true;
        try {
            for (String name : List.of("springConnectionManager", "springRpcConfig", "springServerInstanceInit")) {
                if (springContext.containsBean(name)) {
                    Object integration = springContext.getBean(name);
                    IntegratedFactory.register(integration);
                    integrations.add(integration);
                }
            }
            E4jRpcConfig config = IntegratedFactory.getConfig();
            RpcProtocols.get(config.getClient().getProtocol());
            if (config.getRegisterType() != RegisterType.NONE) {
                RegistryFactory.get(config).start();
            }
            Set<String> localServices = new HashSet<>();
            if (!config.getServer().isDisabled()) {
                server = new RpcServer(config);
                exportServices(config, localServices);
                server.bind();
            }
            checkReferences(config, localServices);
        } catch (RuntimeException e) {
            clear();
            throw e;
        }
    }

    private void exportServices(E4jRpcConfig config, Set<String> localServices) {
        String application = config.getServer().getServerName();
        if (StrUtil.isNotBlank(application)) {
            localServices.add(application);
        }
        for (String beanName : springContext.getBeanNamesForAnnotation(RpcService.class)) {
            Object target = springContext.getBean(beanName);
            Class<?> targetClass = AopUtils.getTargetClass(target);
            RpcService implementation = targetClass.getAnnotation(RpcService.class);
            if (implementation != null && implementation.disabled()) {
                continue;
            }
            Set<Class<?>> interfaces = ClassUtils.getAllInterfacesForClassAsSet(targetClass);
            if (interfaces.isEmpty() && implementation != null) {
                export(targetClass, target, implementation, application, localServices);
            }
            for (Class<?> api : interfaces) {
                if (!api.isInstance(target) || api.getName().startsWith("org.springframework.")) {
                    continue;
                }
                RpcService contract = api.getAnnotation(RpcService.class);
                if (contract != null && contract.disabled()) {
                    continue;
                }
                if (implementation != null || contract != null) {
                    RpcService annotation = implementation != null && StrUtil.isNotBlank(implementation.serviceName())
                            ? implementation : contract != null ? contract : implementation;
                    export(api, target, annotation, application, localServices);
                }
            }
        }
    }

    private <T> void export(Class<T> api, Object target, RpcService annotation, String application, Set<String> services) {
        String service = StrUtil.blankToDefault(annotation.serviceName(), application);
        if (StrUtil.isBlank(service)) {
            throw new RpcException("Configure a service name for " + api.getName());
        }
        server.export(service, api, api.cast(target));
        services.add(service);
        if (StrUtil.isNotBlank(application) && !application.equals(service)
                && springContext.getBeanNamesForType(api, true, false).length == 1) {
            server.export(application, api, api.cast(target));
        }
    }

    private void checkReferences(E4jRpcConfig config, Set<String> localServices) {
        if (!config.getClient().isCheck() || config.getRegisterType() == RegisterType.NONE) {
            return;
        }
        String protocol = RpcProtocols.normalize(config.getClient().getProtocol());
        List<String> missing = new ArrayList<>();
        for (String service : references) {
            if (!localServices.contains(service)
                    && DefaultServerNode.INSTANCE.availableNodes(service, config, protocol).isEmpty()) {
                missing.add(service);
            }
        }
        if (!missing.isEmpty()) {
            throw new RpcException("No available " + protocol + " providers for " + String.join(", ", missing));
        }
    }

    @Override
    public void setApplicationContext(ApplicationContext context) throws BeansException {
        springContext = context;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        Class<?> type = ClassUtils.getUserClass(bean);
        if (BeanImport.getBasePackages().stream().noneMatch(pkg -> pkg.isEmpty() || type.getName().startsWith(pkg + "."))) {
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
            try {
                ReflectUtil.setFieldValue(bean, field, springContext.getBean(api));
                continue;
            } catch (BeansException ignored) {
                // No local implementation is available.
            }
            String service = springContext.getEnvironment().resolvePlaceholders(annotation.value());
            RpcService contract = api.getAnnotation(RpcService.class);
            if (StrUtil.isBlank(service) && contract != null) {
                service = contract.serviceName();
            }
            String url = springContext.getEnvironment().resolvePlaceholders(annotation.url());
            if (StrUtil.isBlank(url) && StrUtil.isNotBlank(service)) {
                E4jRpcConfig config = Binder.get(springContext.getEnvironment()).bind("easy4j.rpc", E4jRpcConfig.class)
                        .orElseGet(E4jRpcConfig::new);
                E4jRpcConfig.ReferenceUrl reference = config.getReference().get(service);
                if (reference != null) {
                    url = reference.getUrl();
                }
            }
            if (StrUtil.isBlank(url)) {
                if (StrUtil.isBlank(service)) {
                    throw new IllegalArgumentException("RpcProxy requires a service name or a direct URL");
                }
                references.add(service);
            }
            FilterAttributes attributes = new FilterAttributes()
                    .setServiceName(service)
                    .setUrl(url)
                    .setBroadcast(annotation.broadcast())
                    .setBroadcastAsync(annotation.broadcastAsync())
                    .setInvokeRetryMaxCount(annotation.invokeRetryMaxCount())
                    .setTimeOut(annotation.timeOut());
            ReflectUtil.setFieldValue(bean, field, RpcProxyFactory.getProxy(api, attributes));
        }
        return bean;
    }

    @Override
    public void destroy() {
        clear();
    }

    public synchronized void clear() {
        if (!initialized) {
            return;
        }
        initialized = false;
        if (server != null) {
            server.close();
            server = null;
        }
        RpcClientFactory.close();
        DefaultServerNode.INSTANCE.unRegistry();
        try {
            RegistryFactory.close();
        } catch (IOException e) {
            log.warn("Cannot close RPC registry", e);
        } finally {
            integrations.forEach(IntegratedFactory::unregister);
            integrations.clear();
        }
    }
}
