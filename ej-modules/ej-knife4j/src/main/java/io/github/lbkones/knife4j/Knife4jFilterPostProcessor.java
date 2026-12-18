package io.github.lbkones.knife4j;

import com.github.xiaoymin.knife4j.extend.filter.basic.JakartaServletSecurityBasicAuthFilter;
import com.github.xiaoymin.knife4j.spring.configuration.Knife4jAutoConfiguration;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.aot.BeanInstanceSupplier;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.util.ClassUtils;

import java.io.IOException;

/**
 * 只调整 Knife4j 自动配置的 Basic 过滤器，避免普通业务请求持有无用的 Servlet 会话。
 * 每个容器只处理自己的过滤器实例，初始化、并发调用与销毁仍由 Servlet 容器管理。
 */
@ConditionalOnClass({Knife4jAutoConfiguration.class, JakartaServletSecurityBasicAuthFilter.class})
final class Knife4jFilterPostProcessor implements BeanPostProcessor {

    private final ConfigurableListableBeanFactory beanFactory;

    /**
     * 保留当前应用的 Bean 定义查询入口，避免主动初始化过滤器或其依赖。
     *
     * @param beanFactory 当前应用的 Bean 工厂
     */
    Knife4jFilterPostProcessor(ConfigurableListableBeanFactory beanFactory) {
        this.beanFactory = beanFactory;
    }

    /**
     * 在上游工厂完成配置绑定后，给原生文档过滤器增加会话创建前的路径检查。
     *
     * @param bean 当前容器已初始化的对象
     * @param beanName 当前对象的注册名称
     * @return 仅替换上游自动配置直接创建的原生过滤器，其他对象保持原样
     */
    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean.getClass() != JakartaServletSecurityBasicAuthFilter.class
                || !beanFactory.containsBeanDefinition(beanName)) {
            return bean;
        }
        /*
         * 同名或同类型的用户过滤器可能有额外副作用。必须同时确认工厂来源和方法，
         * 无法确定来源时保留原有过滤器，禁用文档认证时也不会自行创建过滤器。
         */
        var definition = beanFactory.getBeanDefinition(beanName);
        String factory = definition.getFactoryBeanName();
        String methodName = "securityBasicAuthFilter";
        if (factory == null || !beanFactory.isTypeMatch(factory, Knife4jAutoConfiguration.class)) {
            return bean;
        }
        if (definition.getFactoryMethodName() != null) {
            if (!methodName.equals(definition.getFactoryMethodName())) {
                return bean;
            }
        } else if (definition instanceof RootBeanDefinition root
                && root.getInstanceSupplier() instanceof BeanInstanceSupplier<?> supplier) {
            /*
             * AOT 保留工厂 Bean 名，但将方法信息移入实例供应器。
             * 还原 Spring 增强前的声明类，只有确认为同一自动配置方法时才应用路径检查。
             */
            var method = supplier.getFactoryMethod();
            if (method == null || !methodName.equals(method.getName())
                    || ClassUtils.getUserClass(method.getDeclaringClass()) != Knife4jAutoConfiguration.class) {
                return bean;
            }
        } else {
            return bean;
        }
        return new DocumentFilter((JakartaServletSecurityBasicAuthFilter) bean);
    }

    /**
     * 复用上游的路径匹配、凭据校验及会话标记。注册完成后仅使用请求局部变量。
     */
    private static final class DocumentFilter extends JakartaServletSecurityBasicAuthFilter {

        /**
         * 沿用同一个工厂已编译的内置与自定义规则，避免重复解析配置。
         *
         * @param source 尚未交给 Servlet 容器的原生过滤器
         */
        private DocumentFilter(JakartaServletSecurityBasicAuthFilter source) {
            setEnableBasicAuth(source.isEnableBasicAuth());
            setUserName(source.getUserName());
            setPassword(source.getPassword());
            setInclude(source.getInclude());
            urlFilters = source.getUrlFilters();
        }

        /**
         * 只有匹配原认证规则的请求才需要读取或创建文档认证会话。
         *
         * @param request 当前请求
         * @param response 当前响应
         * @param chain 剩余的过滤器链
         * @throws IOException 读取请求或写入响应失败时抛出
         * @throws ServletException 文档过滤器或下游处理失败时抛出
         */
        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            /*
             * Knife4j 4.4 在匹配前调用 getSession()。用相同的完整 URI 和继承的匹配器
             * 先判断范围，命中时仍交由原实现处理所有鉴权、拒绝与会话复用逻辑。
             */
            if (request instanceof HttpServletRequest http && !match(http.getRequestURI())) {
                chain.doFilter(request, response);
                return;
            }
            super.doFilter(request, response, chain);
        }
    }
}
