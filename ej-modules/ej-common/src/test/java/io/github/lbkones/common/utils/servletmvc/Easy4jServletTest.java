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
package io.github.lbkones.common.utils.servletmvc;
import io.github.lbkones.pure.io.MimeType;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class Easy4jServletTest {

    @Test
    void bindsTypedParametersAndReadsSessionWithoutCreatingOne() throws Exception {
        Easy4jServlet servlet = servlet(new MockServletConfig());
        MockHttpServletRequest request = request("PATCH", "/api/update");
        request.setParameter("id", "12");
        request.setParameter("items", "2", "3");
        request.setAttribute("source", "test");
        MockHttpServletResponse result = perform(servlet, request);

        assertEquals(200, result.getStatus());
        assertEquals("12:[2, 3]:test:null", result.getContentAsString());
        assertNull(request.getSession(false));

        request.setParameter("id", "invalid");
        result = perform(servlet, request);
        assertEquals(400, result.getStatus());
        assertTrue(result.getContentAsString().contains("id"));
    }

    @Test
    void readsNestedJsonAndHandlesInvalidBodiesFromEitherEntryPoint() throws Exception {
        Easy4jServlet servlet = servlet(new MockServletConfig());
        MockHttpServletRequest request = request("POST", "/api/json");
        request.setContentType("application/json");
        request.setContent("{\n\"items\":[{\"name\":\"中文\"}]\n}".getBytes(StandardCharsets.UTF_8));
        assertEquals("中文", perform(servlet, request).getContentAsString());

        for (String path : List.of("/api/json", "/api/read")) {
            MockHttpServletRequest malformed = request("POST", path);
            malformed.setContentType("application/json");
            malformed.setContent("{} {}".getBytes(StandardCharsets.UTF_8));
            MockHttpServletResponse result = perform(servlet, malformed);
            assertEquals(400, result.getStatus());
            assertTrue(result.getContentAsString().contains("JSON"));
        }
    }

    @Test
    void dispatchesRoutesAndStaticFilesAndKeepsMissesOutOfTheLegacyCache() throws Exception {
        Easy4jServlet servlet = servlet(new MockServletConfig());
        servlet.setRedirectHome("fixture.html");
        assertEquals("fixture.html", perform(servlet, request("GET", "/")).getRedirectedUrl());

        MockHttpServletResponse methodNotAllowed = perform(servlet, request("GET", "/api/update"));
        assertEquals(405, methodNotAllowed.getStatus());
        assertEquals("OPTIONS, PATCH", methodNotAllowed.getHeader("Allow"));
        assertEquals(204, perform(servlet, request("OPTIONS", "/api/update")).getStatus());
        assertEquals(404, perform(servlet, request("GET", "/unknown")).getStatus());
        assertTrue(servlet.CLASS_MAP_BOOL.isEmpty());

        MockHttpServletResponse resource = perform(servlet, request("GET", "/fixture.html"));
        assertTrue(resource.getContentType().startsWith("text/html"));
        assertTrue(resource.getContentAsString().contains("默认"));
        assertTrue(resource.getHeader("Content-Disposition").contains("fixture.html"));
        assertEquals(404, perform(servlet, request("GET", "/fixture.html/")).getStatus());

        MockHttpServletResponse bytes = perform(servlet, request("GET", "/api/bytes"));
        assertEquals("application/octet-stream", bytes.getContentType());
        assertArrayEquals(new byte[]{0, (byte) 0xff, (byte) 0x80}, bytes.getContentAsByteArray());
    }

    @Test
    void preservesExistingFormAndJsonUsageAndHandlesControllerFailures() throws Exception {
        Easy4jServlet servlet = servlet(new MockServletConfig());
        MockHttpServletRequest request = request("POST", "/api/form");
        request.setParameter("name", "中文");
        assertTrue(perform(servlet, request).getContentAsString().contains("\"data\":\"中文\""));

        MockHttpServletResponse failure = perform(servlet, request("GET", "/api/failure"));
        assertEquals(500, failure.getStatus());
        assertTrue(failure.getContentAsString().contains("系统错误"));
        assertFalse(failure.getContentAsString().contains("controller details"));
        assertEquals(200, perform(servlet, request("HEAD", "/api/bytes")).getStatus());
    }

    @Test
    void handlesBasicAuthAndCorsPreflight() throws Exception {
        MockServletConfig config = new MockServletConfig();
        config.addInitParameter("enableCrossOrigin", "true");
        config.addInitParameter("enableBasicAuth", "true");
        config.addInitParameter("password", "p:密码");
        Easy4jServlet servlet = servlet(config);

        MockHttpServletRequest preflight = request("OPTIONS", "/api/update");
        preflight.addHeader("Origin", "https://example.com");
        preflight.addHeader("Access-Control-Request-Method", "PATCH");
        preflight.addHeader("Access-Control-Request-Headers", "Authorization");
        MockHttpServletResponse allowed = perform(servlet, preflight);
        assertEquals(204, allowed.getStatus());
        assertEquals("Authorization", allowed.getHeader("Access-Control-Allow-Headers"));

        MockHttpServletRequest invalid = request("GET", "/fixture.html");
        invalid.addHeader("Authorization", "Basic ***");
        MockHttpServletResponse unauthorized = perform(servlet, invalid);
        assertEquals(401, unauthorized.getStatus());
        assertTrue(unauthorized.getHeader("WWW-Authenticate").startsWith("Basic"));

        MockHttpServletRequest valid = request("GET", "/fixture.html");
        valid.addHeader("Authorization", "basic " + Base64.getEncoder()
                .encodeToString("easy4j:p:密码".getBytes(StandardCharsets.UTF_8)));
        MockHttpServletResponse resource = perform(servlet, valid);
        assertEquals(200, resource.getStatus());
        assertTrue(resource.getHeader("Cache-Control").startsWith("private"));
    }

    @Test
    void rendersBothEnginesAndUsesTheServletDefaultWithoutMutatingTheView() throws Exception {
        Easy4jServlet thymeleaf = servlet(new MockServletConfig());
        assertTrue(perform(thymeleaf, request("GET", "/api/view")).getContentAsString().contains("Thymeleaf 中文"));
        assertNull(Controller.VIEW.getViewEngine());

        MockServletConfig config = new MockServletConfig();
        config.addInitParameter("viewEngine", " freemarker ");
        Easy4jServlet freemarker = servlet(config);
        assertTrue(perform(freemarker, request("GET", "/api/view")).getContentAsString().contains("FreeMarker 中文"));

        MockHttpServletResponse rootView = new MockHttpServletResponse();
        ModalViewExe.exe(ModalView.of("servletmvc/fixture", "message", "根目录"), rootView, null);
        assertTrue(rootView.getContentAsString().contains("根目录"));
    }

    @Test
    void invokesSpringProxiesUsingTheImplementationMappingAndInterfaceParameters() throws Exception {
        Easy4jServlet servlet = servlet(new MockServletConfig());
        servlet.setObtainClasses(new Class<?>[]{Contract.class});
        ProxyFactory factory = new ProxyFactory(new ProxiedController());
        servlet.CACHE_OBJECT.put(Contract.class, factory.getProxy());
        MockHttpServletRequest request = request("GET", "/from-implementation");
        request.setParameter("value", "7");
        assertEquals("7", perform(servlet, request).getContentAsString());
    }

    @Test
    void prefersExactAndMoreSpecificRoutesAndKeepsHttpMethodHandling() throws Exception {
        Easy4jServlet servlet = servlet(new MockServletConfig());
        servlet.setObtainClasses(new Class<?>[]{GeneralPathController.class, BindingController.class});

        assertEquals("current", perform(servlet, request("GET", "/people/current")).getContentAsString());
        assertEquals("person:42", perform(servlet, request("GET", "/people/42")).getContentAsString());
        assertEquals("other:42", perform(servlet, request("GET", "/other/42")).getContentAsString());
        assertEquals(200, perform(servlet, request("HEAD", "/people/42")).getStatus());
        assertEquals(404, perform(servlet, request("GET", "/people/42/extra")).getStatus());

        MockHttpServletResponse denied = perform(servlet, request("DELETE", "/people/42"));
        assertEquals(405, denied.getStatus());
        assertEquals("GET, HEAD, OPTIONS, POST", denied.getHeader("Allow"));
        assertEquals(204, perform(servlet, request("OPTIONS", "/people/42")).getStatus());

        MockHttpServletResponse badId = perform(servlet, request("GET", "/people/private-value"));
        assertEquals(400, badId.getStatus());
        assertTrue(badId.getContentAsString().contains("路径参数 id"));
        assertFalse(badId.getContentAsString().contains("private-value"));
    }

    @Test
    void decodesPathSegmentsOnlyOnceAndExposesCapturedValues() throws Exception {
        Easy4jServlet servlet = servlet(new MockServletConfig());
        servlet.setObtainClasses(new Class<?>[]{BindingController.class});
        MockHttpServletRequest encoded = request("GET", "/names/%E4%B8%AD+a%20%252F");
        encoded.setPathInfo("/names/中+a %2F");
        assertEquals("中+a %2F:中+a %2F", perform(servlet, encoded).getContentAsString());

        MockHttpServletResponse response = perform(servlet, request("GET", "/names/%wrong"));
        assertEquals(400, response.getStatus());
        assertTrue(response.getContentAsString().contains("路径编码"));
    }

    @Test
    void bindsCookieValuesAndOptionalCollections() throws Exception {
        Easy4jServlet servlet = servlet(new MockServletConfig());
        servlet.setObtainClasses(new Class<?>[]{BindingController.class});
        MockHttpServletRequest request = request("GET", "/preferences");
        request.setCookies(new Cookie("level", "4"), new Cookie("locale", "zh+CN"));
        request.setParameter("tags", "1", "2");
        assertEquals("4:zh+CN:Optional.empty:Optional[3]",
                perform(servlet, request).getContentAsString());

        request.setCookies(new Cookie("level", "private-value"));
        MockHttpServletResponse invalid = perform(servlet, request);
        assertEquals(400, invalid.getStatus());
        assertTrue(invalid.getContentAsString().contains("Cookie level"));
        assertFalse(invalid.getContentAsString().contains("private-value"));

        MockHttpServletResponse missing = perform(servlet, request("GET", "/preferences"));
        assertEquals(400, missing.getStatus());
        assertTrue(missing.getContentAsString().contains("缺少Cookie level"));
    }

    @Test
    void handlesRequiredBodiesAndRejectsInvalidBeanValues() throws Exception {
        Easy4jServlet servlet = servlet(new MockServletConfig());
        servlet.setObtainClasses(new Class<?>[]{BindingController.class});
        MockHttpServletRequest json = request("POST", "/required-body");
        assertEquals(400, perform(servlet, json).getStatus());
        json.setContent("null".getBytes(StandardCharsets.UTF_8));
        assertEquals(400, perform(servlet, json).getStatus());
        json.setContent("[{\"name\":\"item\"}]".getBytes(StandardCharsets.UTF_8));
        assertEquals("item", perform(servlet, json).getContentAsString());

        MockHttpServletRequest form = request("POST", "/form-bean");
        form.setParameter("count", "7");
        assertEquals("7", perform(servlet, form).getContentAsString());
        form.setParameter("count", "invalid");
        assertEquals(400, perform(servlet, form).getStatus());
    }

    @Test
    void reportsInvalidBindingDeclarationsAsServerErrors() throws Exception {
        Easy4jServlet servlet = servlet(new MockServletConfig());
        servlet.setObtainClasses(new Class<?>[]{InvalidPathController.class});
        MockHttpServletResponse invalid = perform(servlet, request("GET", "/incorrect/1"));
        assertEquals(500, invalid.getStatus());
        assertFalse(invalid.getContentAsString().contains("unknownVariable"));
    }

    @Test
    void acceptsAllDeclaredMethodsWhenMappingOmitsTheMethod() throws Exception {
        Easy4jServlet servlet = servlet(new MockServletConfig());
        servlet.setObtainClasses(new Class<?>[]{AnyMethodController.class, ExplicitMethodController.class});
        for (MethodType method : MethodType.values()) {
            if (method != MethodType.ANY) {
                assertEquals(method == MethodType.POST ? "post" : "any",
                        perform(servlet, request(method.name(), "/any")).getContentAsString());
                assertEquals(method == MethodType.POST ? "post:5" : "any:5",
                        perform(servlet, request(method.name(), "/any/5")).getContentAsString());
            }
        }
        assertEquals(200, perform(servlet, request("HEAD", "/any")).getStatus());
        for (String path : List.of("/any", "/any/5")) {
            for (String method : List.of("TRACE", "ANY")) {
                MockHttpServletResponse unsupported = perform(servlet, request(method, path));
                assertEquals(405, unsupported.getStatus());
                assertEquals("DELETE, GET, HEAD, OPTIONS, PATCH, POST, PUT", unsupported.getHeader("Allow"));
            }
        }
    }

    @Test
    void resolvesMimeTypesWithParametersAndCaseInsensitiveExtensions() {
        assertEquals(MimeType.IMAGE_GIF, MimeType.fromFileExtension(".GIF"));
        assertEquals(MimeType.TEXT_XML, MimeType.fromFileName("assets/data.xml"));
        assertEquals(MimeType.APPLICATION_JSON, MimeType.fromMimeType("APPLICATION/JSON ; charset=UTF-8"));
        assertNull(MimeType.fromMimeType(";"));
    }

    private static Easy4jServlet servlet(MockServletConfig config) throws ServletException {
        Easy4jServlet servlet = new Easy4jServlet("/servletmvc/");
        servlet.setObtainClasses(new Class<?>[]{Controller.class});
        servlet.init(config);
        return servlet;
    }

    private static MockHttpServletRequest request(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/app/support" + path);
        request.setContextPath("/app");
        request.setServletPath("/support");
        request.setPathInfo(path);
        return request;
    }

    private static MockHttpServletResponse perform(Easy4jServlet servlet, MockHttpServletRequest request)
            throws ServletException, IOException {
        MockHttpServletResponse response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }

    @UMapping(url = "/api")
    public static class Controller {
        static final ModalView VIEW = ModalView.of("fixture.html", "message", "中文");

        @UMapping(url = "/update", method = MethodType.PATCH, returnContentType = MimeType.TEXT_PLAIN)
        public String update(@UParam int id, @UParam("items") List<Integer> selectedItems,
                             @UAttr("source") String source, @USession("sessionValue") String sessionValue) {
            return id + ":" + selectedItems + ":" + source + ":" + sessionValue;
        }

        @UMapping(url = "/json", returnContentType = MimeType.TEXT_PLAIN)
        public String json(@UBody Map<String, List<Item>> body) {
            return body.get("items").get(0).name;
        }

        @UMapping(url = "/read")
        public Object read(ServletHandler handler) {
            return handler.getBody(Map.class);
        }

        @UMapping(url = "/bytes", method = MethodType.GET, returnContentType = MimeType.APPLICATION_OCTET_STREAM)
        public byte[] bytes() {
            return new byte[]{0, (byte) 0xff, (byte) 0x80};
        }

        @UMapping(url = "/form")
        public void form(ServletHandler handler) {
            handler.responseJson(SRes.success(handler.getFormOrQuery(Item.class).orElseThrow().name));
        }

        @UMapping(url = "/failure", method = MethodType.GET)
        public Object failure() {
            throw new IllegalStateException("controller details");
        }

        @UMapping(url = "/view", method = MethodType.GET)
        public ModalView view() {
            return VIEW;
        }
    }

    public static class Item {
        public String name;
    }

    public interface Contract {
        String value(@UParam int value);
    }

    public static class ProxiedController implements Contract {
        @Override
        @UMapping(url = "/from-implementation", method = MethodType.GET, returnContentType = MimeType.TEXT_PLAIN)
        public String value(int number) {
            return String.valueOf(number);
        }
    }

    public static class GeneralPathController {
        @UMapping(url = "/{area}/{id}", method = MethodType.GET, returnContentType = MimeType.TEXT_PLAIN)
        public String item(@UPath String area, @UPath long id) {
            return area + ":" + id;
        }

        @UMapping(url = "/{area}/{id}", method = MethodType.POST, returnContentType = MimeType.TEXT_PLAIN)
        public String inspect(@UPath String area) {
            return area;
        }
    }

    public static class BindingController {
        @UMapping(url = "/people/{id}", method = MethodType.GET, returnContentType = MimeType.TEXT_PLAIN)
        public String person(@UPath("id") long personId) {
            return "person:" + personId;
        }

        @UMapping(url = "/people/current", method = MethodType.GET, returnContentType = MimeType.TEXT_PLAIN)
        public String current() {
            return "current";
        }

        @UMapping(url = "/names/{name}", method = MethodType.GET, returnContentType = MimeType.TEXT_PLAIN)
        public String name(@UPath String name, ServletHandler handler) {
            return name + ":" + handler.getPathVariables().get("name");
        }

        @UMapping(url = "/preferences", method = MethodType.GET, returnContentType = MimeType.TEXT_PLAIN)
        public String preferences(@UCookie(required = true) Integer level, @UCookie(required = true) Cookie locale,
                                  @UCookie Optional<Boolean> compact, @UParam Optional<List<Long>> tags) {
            return level + ":" + locale.getValue() + ":" + compact + ":"
                    + tags.map(values -> values.stream().mapToLong(Long::longValue).sum());
        }

        @UMapping(url = "/required-body", returnContentType = MimeType.TEXT_PLAIN)
        public String body(@UBody(required = true) Optional<List<Item>> items) {
            return items.orElseThrow().get(0).name;
        }

        @UMapping(url = "/form-bean", returnContentType = MimeType.TEXT_PLAIN)
        public String formBean(FormBean form) {
            return String.valueOf(form.count);
        }
    }

    public static class InvalidPathController {
        @UMapping(url = "/incorrect/{id}", method = MethodType.GET)
        public String invalid(@UPath("unknownVariable") String value) {
            return value;
        }
    }

    public static class AnyMethodController {
        @UMapping(url = "/any", returnContentType = MimeType.TEXT_PLAIN)
        public String any() {
            return "any";
        }

        @UMapping(url = "/any/{id}", returnContentType = MimeType.TEXT_PLAIN)
        public String anyTemplate(@UPath int id) {
            return "any:" + id;
        }
    }

    public static class ExplicitMethodController {
        @UMapping(url = "/any", method = MethodType.POST, returnContentType = MimeType.TEXT_PLAIN)
        public String post() {
            return "post";
        }

        @UMapping(url = "/any/{id}", method = MethodType.POST, returnContentType = MimeType.TEXT_PLAIN)
        public String postTemplate(@UPath int id) {
            return "post:" + id;
        }
    }

    public static class FormBean {
        public int count;
    }
}
