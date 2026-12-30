package io.github.lbkones.encryption.example;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.i18n.Config;
import io.github.lbkones.encryption.config.EncryptionProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.encryption.annotation.EnableEasy4jEncryption;
import io.github.lbkones.encryption.annotation.NoEncrypt;
import io.github.lbkones.encryption.model.EncryptedRequest;
import io.github.lbkones.encryption.model.EncryptedResponse;
import io.github.lbkones.encryption.provider.EncryptionProvider;
import io.github.lbkones.encryption.provider.EncryptionProviderFactory;
import io.github.lbkones.encryption.provider.RsaPubEncryptionProvider;
import io.github.lbkones.encryption.util.RsaKeyGenerator;
import io.github.lbkones.encryption.util.SUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockPropertySource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用实际 MVC 过滤器、响应处理器和 SPI 提供者验证 Skill 中的协议。
 * 仅在测试容器内允许模拟业务控制器参与处理，密钥只在本次测试内生成和使用。
 */
class EncryptionMvcTest {

    private final Map<String, EncryptionProvider> existing = EncryptionProviderFactory.getAll();

    /**
     * 移除当前用例装配的内置提供者，避免静态工厂影响后续测试。
     */
    @AfterEach
    void restoreProviders() {
        EncryptionProviderFactory.remove("rsa-private");
        EncryptionProviderFactory.remove("rsa-public");
        existing.forEach(EncryptionProviderFactory::register);
    }

    /**
     * 启动后添加、修改和撤销加密配置时，运行时入口应读取最新值，且不受无关配置绑定失败影响。
     */
    @Test
    void readsOnlyEncryptionSettingsAfterRefresh() {
        new WebApplicationContextRunner().withUserConfiguration(TestApplication.class)
                .withPropertyValues("easy4j.encryption.enabled=true")
                .run(context -> {
                    var sources = context.getEnvironment().getPropertySources();
                    var refresh = new MockPropertySource("runtime-encryption")
                            .withProperty("easy4j.server-port", "invalid")
                            .withProperty("easy4j.encryption.skip-list", "app.orders");
                    sources.addFirst(refresh);
                    assertTrue(SUtils.getEncryptProperties().getSkipList().contains("app.orders"));
                    refresh.setProperty("easy4j.encryption.skip-list", "app.customers");
                    assertTrue(SUtils.getEncryptProperties().getSkipList().contains("app.customers"));
                    sources.remove(refresh.getName());
                    assertFalse(SUtils.getEncryptProperties().getSkipList().contains("app.customers"));
                    assertTrue(SUtils.getEncryptProperties().isEnabled());
                });
    }

    /**
     * 只开启模块时沿用默认的仅脱敏模式，无需密钥也能接收明文请求，
     * 并在保留 EasyResult 响应结构的情况下遮盖手机号码。
     */
    @Test
    void maskOnlyWithoutKeys() {
        new WebApplicationContextRunner().withUserConfiguration(TestApplication.class)
                .withPropertyValues("easy4j.encryption.enabled=true")
                .run(context -> {
                    var filter = context.getBean("decryptionFilterRegistrationBean", FilterRegistrationBean.class);
                    var mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(filter.getFilter()).build();
                    String body = mvc.perform(post("/contact")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .accept(MediaType.APPLICATION_JSON)
                                    .content("{\"phone\":\"13812348000\"}"))
                            .andExpect(status().isOk())
                            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
                    var result = JsonMapper.shared().readTree(body);
                    assertEquals("138****8000", result.path("data").path("phone").asString());
                });
    }

    /**
     * 对超过一块的多字节 JSON 做双向编解码，验证首次字段为空后下一次仍会脱敏，
     * 以及标记明文的接口能同时跳过两个方向的加解密。
     *
     * @throws Exception 临时密钥生成或请求处理失败
     */
    @Test
    void roundTripAndOptOut() throws Exception {
        var keys = RsaKeyGenerator.generateKeyPair(2048);
        var client = new RsaPubEncryptionProvider();
        client.setPublicKey(RsaKeyGenerator.getPublicKeyBase64(keys));
        JsonMapper mapper = JsonMapper.shared();
        new WebApplicationContextRunner().withUserConfiguration(TestApplication.class)
                .withPropertyValues(
                        "easy4j.encryption.enabled=true",
                        "easy4j.encryption.disabled-api-enc=false",
                        "easy4j.encryption.encryption-type=rsa-private",
                        "easy4j.encryption.rsa-block-size=256",
                        "easy4j.encryption.private-key=" + RsaKeyGenerator.getPrivateKeyBase64(keys))
                .run(context -> {
                    var filter = context.getBean("decryptionFilterRegistrationBean", FilterRegistrationBean.class);
                    var mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(filter.getFilter()).build();
                    ContactView contact = new ContactView();
                    /*
                     * 同时包含中文和超出 GBK 字符集的字符，避免收发双方沿用相同的错误编码仍能通过。
                     */
                    contact.setNote("订单\uD83D\uDCE6".repeat(80));
                    for (String phone : new String[]{null, "13812348000"}) {
                        contact.setPhone(phone);
                        String encrypted = client.encrypt(mapper.writeValueAsString(contact));
                        String body = mvc.perform(post("/contact").contentType(MediaType.APPLICATION_JSON)
                                        .accept(MediaType.APPLICATION_JSON)
                                        .content(mapper.writeValueAsBytes(new EncryptedRequest(encrypted))))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
                        String data = mapper.readValue(body, EncryptedResponse.class).getData();
                        var result = mapper.readTree(client.decrypt(data)).path("data");
                        assertEquals(contact.getNote(), result.path("note").asString());
                        if (phone != null) {
                            assertEquals("138****8000", result.path("phone").asString());
                        }
                    }
                    String plain = mvc.perform(post("/plain").contentType(MediaType.APPLICATION_JSON)
                                    .accept(MediaType.APPLICATION_JSON)
                                    .content(mapper.writeValueAsBytes(contact)))
                            .andExpect(status().isOk())
                            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
                    assertEquals(contact.getPhone(), mapper.readTree(plain).path("data").path("phone").asString());
                });
    }

    /**
     * 仅装配本次验证所需的 Servlet MVC 和加解密入口。
     */
    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableEasy4jEncryption
    @Import({ContactController.class, Config.class})
    static class TestApplication {

        /**
         * 复用应用配置，只对位于框架包内的测试接口解除默认跳过规则。
         *
         * @param environment 测试应用传入的加密和脱敏设置
         * @return 当前容器优先使用的测试配置
         */
        @Bean
        @Primary
        static EncryptionProperties businessEncryption(Environment environment) {
            return new EncryptionProperties(Easy4j.getEjSysPropertiesFromEnv(environment).getEncryption()) {
                /**
                 * 仅在这个测试容器内将示例控制器当作业务接口，保留其他排除项。
                 *
                 * @return 不含框架根包的测试排除列表
                 */
                @Override
                public String getSkipList() {
                    return super.getSkipList().replace("io.github.lbkones.,", "");
                }
            };
        }
    }

    /**
     * 使用两个返回同种对象的接口对比默认处理与注解排除行为。
     */
    @RestController
    static class ContactController {

        /**
         * 由 MVC 自动解密和加密，业务实现只处理明文对象。
         *
         * @param contact 解密并完成绑定的请求
         * @return 送入响应处理器的结果
         */
        @PostMapping("/contact")
        public EasyResult<ContactView> contact(@RequestBody ContactView contact) {
            return EasyResult.ok(contact);
        }

        /**
         * 仅在测试中回显明文，确认注解也会跳过响应脱敏。
         *
         * @param contact 未包装的请求
         * @return 未脱敏的原始值
         */
        @NoEncrypt
        @PostMapping("/plain")
        public EasyResult<ContactView> plain(@RequestBody ContactView contact) {
            return EasyResult.ok(contact);
        }
    }
}
