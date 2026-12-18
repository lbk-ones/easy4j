package io.github.lbkones.bootstarter;

import com.github.xiaoymin.knife4j.extend.filter.basic.JakartaServletSecurityBasicAuthFilter;
import com.github.xiaoymin.knife4j.spring.configuration.Knife4jAutoConfiguration;
import com.github.xiaoymin.knife4j.spring.configuration.Knife4jProperties;
import io.github.lbkones.knife4j.OpenAPIConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.aot.BeanInstanceSupplier;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 使用标准 Starter 的 Knife4j 自动配置验证文档认证与业务请求的会话隔离。
 * 每次运行单独创建并关闭 Servlet 容器上下文，模拟请求只在同一用例内共享认证会话。
 */
class Knife4jBasicAuthTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(Knife4jAutoConfiguration.class, OpenAPIConfig.class))
            .withPropertyValues("knife4j.enable=true", "knife4j.basic.enable=true",
                    "knife4j.basic.username=reader", "knife4j.basic.password=test-password");

    /**
     * 复现无 Cookie 的笔记查询，文档认证开启时仍须直接放行业务请求且不生成会话。
     */
    @Test
    void leavesOrdinaryRequestsStateless() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(JakartaServletSecurityBasicAuthFilter.class);
            var filter = context.getBean("securityBasicAuthFilter", JakartaServletSecurityBasicAuthFilter.class);
            var request = new MockHttpServletRequest("GET", "/api/notes/1");
            var response = new MockHttpServletResponse();
            var chain = new MockFilterChain();
            /*
             * 模拟容器不会自动写出会话 Cookie，直接检查请求持有的会话才能发现多余的创建。
             */
            filter.doFilter(request, response, chain);
            assertThat(chain.getRequest()).isSameAs(request);
            assertThat(request.getSession(false)).isNull();
        });
    }

    /**
     * 复现 AOT 使用实例供应器替代工厂名称的注册方式，验证路径判断仍先于会话创建。
     */
    @Test
    void recognizesGeneratedKnife4jSupplier() {
        runner.withInitializer(context -> context.addBeanFactoryPostProcessor(factory -> {
            /*
             * 与生成的配置一样保留工厂名，仅在实例供应器上保留原方法。
             * 测试上下文不执行 AOT 增强，使用同样的配置参数直接调用原厂方法，避免代理递归取值。
             */
            var definition = new RootBeanDefinition(JakartaServletSecurityBasicAuthFilter.class);
            String name = factory.getBeanNamesForType(Knife4jAutoConfiguration.class)[0];
            definition.setFactoryBeanName(name);
            definition.setInstanceSupplier(BeanInstanceSupplier
                    .<JakartaServletSecurityBasicAuthFilter>forFactoryMethod(
                            Knife4jAutoConfiguration.class, "securityBasicAuthFilter", Knife4jProperties.class)
                    .withGenerator((bean, args) -> new Knife4jAutoConfiguration(args.get(0), context.getEnvironment())
                            .securityBasicAuthFilter(args.get(0))));
            var registry = (BeanDefinitionRegistry) factory;
            registry.removeBeanDefinition("securityBasicAuthFilter");
            registry.registerBeanDefinition("securityBasicAuthFilter", definition);
        })).run(context -> {
            var filter = context.getBean(JakartaServletSecurityBasicAuthFilter.class);
            var request = new MockHttpServletRequest("GET", "/api/notes/1");
            var chain = new MockFilterChain();
            filter.doFilter(request, new MockHttpServletResponse(), chain);
            assertThat(chain.getRequest()).isSameAs(request);
            assertThat(request.getSession(false)).isNull();
            assertDenied(filter, "/v3/api-docs");
        });
    }

    /**
     * 匿名文档请求收到认证挑战，正确凭据建立的会话可以继续读取文档而无需再次提交凭据。
     */
    @Test
    void authenticatesDocumentationAndReusesSession() {
        runner.run(context -> {
            var filter = context.getBean(JakartaServletSecurityBasicAuthFilter.class);
            assertDenied(filter, "/v3/api-docs");
            var login = new MockHttpServletRequest("GET", "/doc.html");
            login.addHeader(HttpHeaders.AUTHORIZATION,
                    "Basic " + HttpHeaders.encodeBasicAuth("reader", "test-password", StandardCharsets.UTF_8));
            var first = new MockFilterChain();
            filter.doFilter(login, new MockHttpServletResponse(), first);
            assertThat(first.getRequest()).isNotNull();
            var session = login.getSession(false);
            assertThat(session).isNotNull();

            /*
             * 使用新的请求和过滤链，只传递已经认证的会话，避免复用请求头掩盖会话失效。
             */
            var document = new MockHttpServletRequest("GET", "/v3/api-docs");
            document.setSession(session);
            var next = new MockFilterChain();
            filter.doFilter(document, new MockHttpServletResponse(), next);
            assertThat(next.getRequest()).isNotNull();
            assertThat(document.getSession(false)).isSameAs(session);
        });
    }

    /**
     * 应用追加的文档正则与内置规则同时生效，未匹配的同前缀业务路径仍不建立会话。
     */
    @Test
    void honorsAdditionalPatternsAlongsideDefaultRules() {
        runner.withPropertyValues("knife4j.basic.include[0]=^/internal/spec/[0-9]+$")
                .run(context -> {
                    var filter = context.getBean(JakartaServletSecurityBasicAuthFilter.class);
                    assertDenied(filter, "/internal/spec/42");
                    assertDenied(filter, "/v3/api-docs");
                    var request = new MockHttpServletRequest("GET", "/internal/spec/list");
                    var chain = new MockFilterChain();
                    filter.doFilter(request, new MockHttpServletResponse(), chain);
                    assertThat(chain.getRequest()).isNotNull();
                    assertThat(request.getSession(false)).isNull();
                });
    }

    /**
     * 关闭 Knife4j 或 Basic 认证时不注册过滤器，应用显式提供同类型过滤器时沿用该实例。
     */
    @Test
    void backsOffWhenDisabledOrProvidedByApplication() {
        runner.withPropertyValues("knife4j.enable=false")
                .run(context -> assertThat(context).doesNotHaveBean(JakartaServletSecurityBasicAuthFilter.class));
        runner.withPropertyValues("knife4j.basic.enable=false")
                .run(context -> assertThat(context).doesNotHaveBean(JakartaServletSecurityBasicAuthFilter.class));

        /*
         * 应用使用自己的 Bean 名，确认自动配置按类型退让，不会并行注册第二条过滤链。
         */
        var custom = new JakartaServletSecurityBasicAuthFilter();
        runner.withBean("customDocsFilter", JakartaServletSecurityBasicAuthFilter.class, () -> custom)
                .run(context -> {
                    assertThat(context).hasSingleBean(JakartaServletSecurityBasicAuthFilter.class);
                    assertThat(context.getBean(JakartaServletSecurityBasicAuthFilter.class)).isSameAs(custom);
                });
    }

    /**
     * 对受保护路径发起匿名请求，检查 HTTP 认证挑战及下游过滤链是否被阻断。
     *
     * @param filter 从本次容器取得的文档认证过滤器
     * @param path 受保护的请求路径
     * @throws IOException 写入模拟响应失败
     * @throws ServletException 过滤器处理失败
     */
    private static void assertDenied(JakartaServletSecurityBasicAuthFilter filter, String path)
            throws IOException, ServletException {
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", path), response, chain);
        assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
        assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Basic ");
        assertThat(chain.getRequest()).isNull();
    }
}
