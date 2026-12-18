package io.github.lbkones.webmvc;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.common.i18n.I18nBean;
import io.github.lbkones.common.i18n.I18nUtils;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.dblog.Easy4jDbLog;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.system.SysConstant;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.Locale;
import java.util.concurrent.CompletionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.TEXT_PLAIN;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 在同一个 Servlet 上下文中复现请求语言选择、参数绑定和异常写回。
 * 各请求走真实的消息源和语言拦截器，只有请求日志使用替身，测试结束时恢复静态消息入口。
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GlobalExceptionHandlerTest {

    private final AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
    private I18nBean originalMessages;
    private MockMvc mvc;
    private Easy4jDbLog dbLog;

    /**
     * 使用模块的语言解析器、消息转换器和公共国际化配置，避免独立 MockMvc 漏掉语言拦截器。
     */
    @BeforeAll
    void startMvc() {
        originalMessages = (I18nBean) ReflectUtil.getFieldValue(I18nUtils.class, "i18nBean");
        context.setServletContext(new MockServletContext());
        context.register(MvcConfig.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    /**
     * 每个用例单独记录日志调用，便于识别异常分支重复登记的问题。
     */
    @BeforeEach
    void prepareLog() {
        dbLog = mock(Easy4jDbLog.class);
        when(context.getBean(Easy4jContext.class).get(Easy4jDbLog.class)).thenReturn(dbLog);
    }

    /**
     * 释放测试容器，并解除对本次测试消息源的静态引用。
     */
    @AfterAll
    void closeMvc() {
        context.close();
        new I18nUtils().setI18nBean(originalMessages);
    }

    /**
     * 缺失参数曾被当成视图模型，验证返回 JSON，并按请求参数、请求头、环境配置依次解析语言。
     *
     * @throws Exception 请求分发失败时抛出
     */
    @Test
    void missingParameterUsesRequestLocale() throws Exception {
        String english = "Parameter id cannot be empty";
        String chinese = "参数id不能为空";
        failure(get("/order"), chinese);
        failure(get("/order").param("lang", "zh_CN").header("lang", "en_US"), chinese);
        failure(get("/order").param("lang", "en").header("lang", "zh_CN"), english);
        failure(get("/order").header("lang", "en-US"), english);
        failure(get("/order").param("lang", "??").header("lang", "en_US"), english);
        failure(get("/order").param("lang", " ").header("lang", "en_US"), english);
        MockEnvironment environment = new MockEnvironment()
                .withProperty(SysConstant.EASY4J_DEFAULT_I18N, "en_US");
        try (var ignored = Easy4j.useEnvironment(environment)) {
            failure(get("/order").param("lang", "invalid"), english);
            failure(get("/order"), english);
        }
        failure(get("/order"), chinese);
    }

    /**
     * 业务码与占位参数应穿过异步包装，日志插件自身失败也不能改变客户端结果。
     *
     * @throws Exception 请求分发失败时抛出
     */
    @Test
    void businessFailureKeepsCodeAndArguments() throws Exception {
        doThrow(new IllegalStateException("log unavailable")).when(dbLog).setException(any());
        mvc.perform(get("/order").param("id", "7").header("lang", "en_US").accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Order 7 was not found."))
                .andExpect(jsonPath("$.errorInfo").doesNotExist());
        verify(dbLog).setException(any(EasyException.class));
        verifyNoMoreInteractions(dbLog);
        mvc.perform(get("/order").param("id", "8").accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("订单 8 不存在"));
    }

    /**
     * 显式指定语言时，即使异常没有参数或只有尾逗号也不应读取线程语言。
     * 未注册的旧式文本继续使用通用失败码，同时保留原文。
     */
    @Test
    void explicitLocaleAndLegacyMessagesRemainCompatible() {
        LocaleContext previous = LocaleContextHolder.getLocaleContext();
        try {
            LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
            assertThat(EasyResult.toI18n(new EasyException(BusCode.A00003), Locale.US).getMessage())
                    .isEqualTo("System error");
            assertThat(EasyResult.toI18n(new EasyException("A00003,"), Locale.US).getMessage())
                    .isEqualTo("System error");
            assertThat(EasyResult.toI18n(EasyException.wrap("ORDER_NOT_FOUND", "12"), Locale.US).getMessage())
                    .isEqualTo("Order 12 was not found.");
            assertThat(EasyResult.toI18n(new EasyException(BusCode.A00003)).getMessage()).isEqualTo("系统错误");
            EasyResult<Object> legacy = EasyResult.toI18n(new EasyException("旧提示,附加内容"));
            assertThat(legacy.getCode()).isEqualTo(BusCode.A00003);
            assertThat(legacy.getMessage()).isEqualTo("旧提示,附加内容");
        } finally {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }

    /**
     * 校验各类请求失败的可读提示，不应返回 Jackson、类型转换器或未知异常的原始文本和堆栈。
     *
     * @throws Exception 请求分发失败时抛出
     */
    @Test
    void malformedRequestsAndServerErrorsHideInternalDetails() throws Exception {
        failure(get("/order").param("id", "secret"), "参数id格式不正确");
        failure(get("/header").param("lang", "en_US"), "Missing request header X-Order");
        failure(post("/order").contentType(APPLICATION_JSON).content("{\"customer\":"),
                "请求体缺失或格式不正确");
        failure(post("/order").contentType(TEXT_PLAIN).content("secret"), "不支持当前请求的媒体类型");
        failure(post("/order").contentType(TEXT_PLAIN).header("lang", "en"), "Unsupported request media type.");
        failure(post("/header"), "该接口不支持当前 HTTP 方法");
        failure(post("/header").param("lang", "en-US"),
                "This endpoint does not support the requested HTTP method.");
        failure(get("/broken").header("lang", "en_US"), "System error");
        failure(get("/invalid-result").header("lang", "en_US"), "System error");
        verify(dbLog).setException(any(IllegalStateException.class));
    }

    /**
     * 上传、缺少 Cookie 和找不到路由均通过 MVC 异常解析器分发，开发工具探测仍返回成功。
     *
     * @throws Exception 请求分发失败时抛出
     */
    @Test
    void multipartAndRouteFailuresUseSystemMessages() throws Exception {
        failure(multipart("/upload"), "参数file不能为空");
        failure(multipart("/upload").file("file", new byte[]{1}).header("lang", "en"),
                "The upload exceeds the size limit.");
        failure(get("/cookie"), "参数session不能为空");
        failure(get("/not-found").param("lang", "en_US"), "The requested resource was not found.");
        mvc.perform(get("/.well-known/appspecific/com.chrome.devtools.json").accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data").value("ok"));
    }

    /**
     * 绑定失败应丢弃带原值的底层提示，保留对象级错误，缺失的校验消息键回退到通用提示。
     *
     * @throws Exception 请求分发失败时抛出
     */
    @Test
    void bindingFailureDoesNotEchoRejectedValue() throws Exception {
        failure(get("/binding").header("lang", "en_US"),
                "Invalid format for parameter id. Please enter a customer. Parameter validation failed.");
        verify(dbLog).setException(any(BindException.class));
    }

    /**
     * 同一请求模型的多条错误应保留字段路径。英文请求省略固定中文说明，并使用业务消息键。
     *
     * @throws Exception 请求分发失败时抛出
     */
    @Test
    void beanValidationLocalizesNamesAndMessages() throws Exception {
        mvc.perform(post("/order").contentType(APPLICATION_JSON).content("{}").accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value(allOf(
                        containsString("【customer-客户】请填写客户"),
                        containsString("【title-标题】"))));
        mvc.perform(post("/order").param("lang", "en-US")
                        .contentType(APPLICATION_JSON).content("{}").accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value(allOf(
                        containsString("【customer-Customer】Please enter a customer."),
                        containsString("【title】must not be blank"))))
                .andExpect(jsonPath("$.errorInfo").doesNotExist());
        failure(get("/constraint").header("lang", "en_US"), "【customer-Customer】Please enter a customer.");
    }

    /**
     * 级联校验使用实际子对象的字段注解。仅设置文档标题时，仍可通过 Desc 提供翻译键。
     *
     * @throws Exception 请求分发失败时抛出
     */
    @Test
    void nestedFieldUsesLeafBeanAndFullPath() throws Exception {
        failure(post("/order").contentType(APPLICATION_JSON)
                        .content("{\"customer\":\"C\",\"title\":\"T\",\"detail\":{}}")
                        .header("lang", "en_US"),
                "【detail.name-Customer】Please enter a customer.");
    }

    /**
     * Spring MVC 原生方法校验需保留外部参数名，并且按请求语言解析尚未插值的消息键。
     *
     * @throws Exception 请求分发失败时抛出
     */
    @Test
    void methodValidationUsesExternalParameterName() throws Exception {
        failure(get("/page").param("page", "0").param("lang", "en_US"), "【page】Page must be positive.");
    }

    /**
     * 通过 HTTP 入口检查框架错误响应，确保原有业务码和 HTTP 状态保持兼容。
     *
     * @param request Spring 7 普通请求或文件上传请求的构造器，不为空
     * @param expectedMessage 当前语言下的完整提示
     * @throws Exception 请求分发失败时抛出
     */
    private void failure(AbstractMockHttpServletRequestBuilder<?> request, String expectedMessage) throws Exception {
        mvc.perform(request.accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(BusCode.A00003))
                .andExpect(jsonPath("$.message").value(expectedMessage))
                .andExpect(jsonPath("$.errorInfo").doesNotExist());
    }

    /**
     * 仅导入请求分发与国际化所需的组件，避免测试依赖外部数据库或业务 SPI。
     */
    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({io.github.lbkones.common.i18n.Config.class, GlobalExceptionHandler.class,
            WebMvcConvertConfig.class, OrderController.class})
    static class MvcConfig {

        /**
         * 使用模块注册的同名语言解析器。
         *
         * @return 由测试容器管理的请求语言解析器
         */
        @Bean
        LocaleResolver localeResolver() {
            return new Config().localeResolver();
        }

        /**
         * 模拟应用上下文中的日志插件查询。
         *
         * @return 由测试用例指定日志实现的上下文
         */
        @Bean
        Easy4jContext easy4jContext() {
            return mock(Easy4jContext.class);
        }
    }

    /**
     * 通过接口模拟应用常见的绑定、校验和业务异常，所有请求均在当前测试线程内执行。
     */
    @RestController
    static class OrderController {

        private final Validator validator;

        /**
         * 复用 MVC 的校验器，模拟服务层直接触发的 Jakarta 校验异常。
         *
         * @param validator 容器提供的非空校验器
         */
        OrderController(Validator validator) {
            this.validator = validator;
        }

        /**
         * 编号 7 直接触发业务校验，其他编号模拟异步调用抛出的包装异常。
         *
         * @param id 必填订单编号
         * @throws EasyException 订单不存在时直接抛出
         * @throws CompletionException 异步查询失败时抛出
         */
        @GetMapping("/order")
        void order(@RequestParam("id") long id) {
            CheckUtils.checkTrue(id == 7, "ORDER_NOT_FOUND", String.valueOf(id));
            throw new CompletionException(EasyException.wrap("ORDER_NOT_FOUND", String.valueOf(id)));
        }

        /**
         * 验证请求体解析早于字段校验。
         *
         * @param order 待校验的非空请求体
         */
        @PostMapping(value = "/order", consumes = "application/json")
        void create(@Valid @RequestBody OrderInput order) {
        }

        /**
         * 复现请求头缺失及使用错误 HTTP 方法的请求。
         *
         * @param value 必填订单请求头
         */
        @GetMapping("/header")
        void header(@RequestHeader("X-Order") String value) {
        }

        /**
         * 用不同于 Java 形参的外部名称触发方法校验。
         *
         * @param number 从 1 开始的页码
         */
        @GetMapping("/page")
        void page(@RequestParam("page") @Positive(message = "{order.page}") int number) {
        }

        /**
         * 模拟已接收文件后检测到超限，让两个分支共用上传入口。
         *
         * @param file 必填的文件分段
         * @throws MaxUploadSizeExceededException 模拟上传大小超限
         */
        @PostMapping("/upload")
        void upload(@RequestPart("file") MultipartFile file) {
            throw new MaxUploadSizeExceededException(0);
        }

        /**
         * 复现 Cookie 缺失。
         *
         * @param session 必填的会话 Cookie
         */
        @GetMapping("/cookie")
        void cookie(@CookieValue("session") String session) {
        }

        /**
         * 模拟自定义表单校验器同时上报字段格式错误和对象级错误。
         *
         * @throws BindException 包含拒绝值和未翻译消息键的绑定异常
         */
        @GetMapping("/binding")
        void binding() throws BindException {
            BindException failure = new BindException(new OrderInput(), "order");
            failure.addError(new FieldError("order", "id", "secret", true, null, null, "invalid secret"));
            failure.reject("order.required");
            failure.reject("unknown", "{order.unknown}");
            throw failure;
        }

        /**
         * 返回值校验信息仅供服务端诊断，不应由客户端看到。
         *
         * @return 故意违反正数约束的值
         */
        @GetMapping("/invalid-result")
        @Positive(message = "secret")
        int invalidResult() {
            return -1;
        }

        /**
         * 只校验客户字段，模拟非 MVC 绑定阶段抛出的约束异常。
         *
         * @throws ConstraintViolationException 客户为空时抛出
         */
        @GetMapping("/constraint")
        void constraint() {
            throw new ConstraintViolationException(validator.validateProperty(new OrderInput(), "customer"));
        }

        /**
         * 复现带内部信息的未知异常。
         *
         * @throws IllegalStateException 模拟服务端故障
         */
        @GetMapping("/broken")
        void broken() {
            throw new IllegalStateException("secret");
        }
    }

    /**
     * 同时提供可翻译的字段名和历史中文说明，验证两种注解的兼容性。
     */
    static class OrderInput {

        @Schema(description = "{order.customer}")
        @NotBlank(message = "{order.required}")
        public String customer;

        @Desc("标题")
        @NotBlank
        public String title;

        @Valid
        public CustomerDetail detail;
    }

    /**
     * 通过子对象独有的字段验证级联校验保留路径，文档标题与可翻译的提示分别维护。
     */
    static class CustomerDetail {

        @Schema(title = "客户")
        @Desc("{order.customer}")
        @NotBlank(message = "{order.required}")
        public String name;
    }
}
