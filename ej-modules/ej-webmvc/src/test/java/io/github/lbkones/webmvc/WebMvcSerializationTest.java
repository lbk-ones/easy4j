package io.github.lbkones.webmvc;

import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.common.utils.json.JacksonUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.http.converter.xml.JacksonXmlHttpMessageConverter;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import tools.jackson.core.type.TypeReference;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 验证 MVC 消息转换器与 Easy4j 公共 JSON 工具之间的报文兼容性。
 * 测试使用 Spring 管理的 Servlet 上下文，所有请求均在内存中执行。
 */
@SpringJUnitWebConfig(WebMvcSerializationTest.MvcConfig.class)
class WebMvcSerializationTest {

    private static final String REQUEST = """
            {
              "id": "9007199254740993",
              "revision": 9223372036854775807,
              "reference": "123456789012345678901234567890",
              "amount": 12345678901234567890.123400,
              "rate": 1E-10,
              "date": "2024-02-29",
              "time": "23:59:59",
              "created": "2024-02-29 23:59:59",
              "attachment": "中文内容",
              "futureField": true
            }
            """;

    private MockMvc mvc;

    /**
     * 通过 MVC 实际注册的转换器处理请求，避免测试自行指定 Jackson 导致误判。
     *
     * @param context Spring 测试框架维护的 Web 上下文
     */
    @BeforeEach
    void prepare(WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    /**
     * 即便 XML 模块在类路径上，MVC 也只注册一个 Jackson 3 JSON 转换器，避免响应格式随依赖顺序变化。
     *
     * @param context 使用实际 MVC 装配规则的应用上下文
     */
    @Test
    void installsOnlyOneJacksonJsonConverter(WebApplicationContext context) {
        var converters = context.getBean(RequestMappingHandlerAdapter.class).getMessageConverters();
        assertThat(converters).filteredOn(JacksonJsonHttpMessageConverter.class::isInstance).hasSize(1);
        assertThat(converters).noneMatch(JacksonXmlHttpMessageConverter.class::isInstance);
    }

    /**
     * 验证普通 JSON 和带厂商后缀的 JSON 均能保留大整数、金额精度、时间和空值。
     *
     * @throws Exception 请求分发或 JSON 解析失败
     */
    @Test
    void preservesEasyResultWireFormat() throws Exception {
        for (String mediaType : List.of("application/json", "application/vnd.easy4j+json")) {
            String body = mvc.perform(post("/echo").contentType(mediaType).accept(mediaType).content(REQUEST))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(mediaType))
                    .andExpect(jsonPath("$.code").value("0"))
                    .andExpect(jsonPath("$.data.id").value("9007199254740993"))
                    .andExpect(jsonPath("$.data.revision").value("9223372036854775807"))
                    .andExpect(jsonPath("$.data.reference").value("123456789012345678901234567890"))
                    .andExpect(jsonPath("$.data.date").value("2024-02-29"))
                    .andExpect(jsonPath("$.data.time").value("23:59:59"))
                    .andExpect(jsonPath("$.data.created").value("2024-02-29 23:59:59"))
                    .andExpect(jsonPath("$.data.attachment").value("中文内容"))
                    .andExpect(jsonPath("$.data.futureField").doesNotExist())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            /*
             * 直接检查十进制字面量，避免断言工具先转为 double 后丢失小数或末尾的零。
             */
            assertThat(body).contains("\"amount\":12345678901234567890.123400",
                    "\"rate\":0.0000000001", "\"note\":null");
        }
    }

    /**
     * 验证泛型读取、两种空值策略和文本字节数组的往返规则与 MVC 一致。
     */
    @Test
    void retainsJacksonUtilityContracts() {
        var values = JacksonUtil.toObject("[" + REQUEST + "]", new TypeReference<List<Payment>>() {});
        Payment payment = values.get(0);
        assertThat(payment.attachment).isEqualTo("中文内容".getBytes(StandardCharsets.UTF_8));
        assertThat(payment.amount).isEqualTo(new BigDecimal("12345678901234567890.123400"));
        assertThat(JacksonUtil.toJson(payment)).doesNotContain("\"note\"");
        assertThat(JacksonUtil.toJsonContainNull(payment)).contains("\"note\":null");
        assertThat(JacksonUtil.toObject(JacksonUtil.toJson(payment), Payment.class))
                .usingRecursiveComparison().isEqualTo(payment);
    }

    /**
     * 非 UTF-8 字节必须交给原生转换器，上传和下载过程中不应变成 JSON 字符串。
     *
     * @throws Exception 请求分发失败
     */
    @Test
    void preservesRawBinaryRequestsAndResponses() throws Exception {
        byte[] content = {0, 1, (byte) 0x80, (byte) 0xff};
        mvc.perform(post("/binary").contentType(MediaType.APPLICATION_OCTET_STREAM).content(content))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_OCTET_STREAM))
                .andExpect(content().bytes(content));
    }

    /**
     * 同一个字符串在纯文本和 JSON 两种响应中应分别按原文和 JSON 字符串写出。
     *
     * @throws Exception 请求分发失败
     */
    @Test
    void distinguishesPlainTextAndJsonStrings() throws Exception {
        mvc.perform(get("/text").accept(MediaType.TEXT_PLAIN))
                .andExpect(status().isOk()).andExpect(content().string("ok"));
        mvc.perform(get("/text").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andExpect(content().string("\"ok\""));
    }

    /**
     * 仅载入实际的转换器配置与示例接口，不引入数据库或外部服务。
     */
    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({WebMvcConvertConfig.class, EchoController.class})
    static class MvcConfig {
    }

    /**
     * 模拟同一业务接口中的标识、精确数值、日期及可空字段。
     */
    static class Payment {
        public Long id;
        public long revision;
        public BigInteger reference;
        public BigDecimal amount;
        public BigDecimal rate;
        public LocalDate date;
        public LocalTime time;
        public LocalDateTime created;
        public byte[] attachment;
        public String note;
    }

    /**
     * 只返回收到的内容，所有格式处理均交给 MVC。
     */
    @RestController
    static class EchoController {
        /**
         * 用统一返回对象包装已绑定的业务字段。
         *
         * @param payment MVC 完成反序列化的请求体
         * @return 含原始字段的成功响应
         */
        @PostMapping("/echo")
        EasyResult<Payment> echo(@RequestBody Payment payment) {
            return new EasyResult<>("0", "成功", payment);
        }

        /**
         * 原样返回二进制正文。
         *
         * @param bytes 原始请求字节
         * @return 未经过字符集转换的响应字节
         */
        @PostMapping(value = "/binary", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
        byte[] binary(@RequestBody byte[] bytes) {
            return bytes;
        }

        /**
         * 让请求的 Accept 头决定字符串的写出格式。
         *
         * @return 测试文本
         */
        @GetMapping("/text")
        String text() {
            return "ok";
        }
    }
}
