package easy4j.infra.console;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class ConsoleServletTest {
    @Test
    void pageRequiresCredentialsAndLoadsFromClasspath() throws Exception {
        ConsoleServlet servlet = new ConsoleServlet();
        MockServletConfig config = new MockServletConfig();
        config.addInitParameter("enableBasicAuth", "true");
        config.addInitParameter("username", "reader");
        config.addInitParameter("password", "test-password");
        servlet.init(config);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/e4j/console/index.html");
        request.setServletPath("/e4j/console");
        MockHttpServletResponse response = new MockHttpServletResponse();
        servlet.service(request, response);
        assertEquals(401, response.getStatus());
        request.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                "reader:test-password".getBytes(StandardCharsets.UTF_8)));
        response = new MockHttpServletResponse();
        servlet.service(request, response);
        assertEquals(200, response.getStatus());
        assertTrue(response.getContentAsString().contains("Easy4j 运维工作台"));
        assertEquals("no-cache", response.getHeader("Cache-Control"));
    }

    @Test
    void apiRejectsUnauthenticatedRequests() throws Exception {
        ConsoleServlet servlet = new ConsoleServlet();
        MockServletConfig config = new MockServletConfig();
        config.addInitParameter("enableBasicAuth", "true");
        config.addInitParameter("username", "reader");
        config.addInitParameter("password", "test-password");
        servlet.init(config);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/e4j/console/api/logs/requests");
        request.setServletPath("/e4j/console");
        MockHttpServletResponse response = new MockHttpServletResponse();
        servlet.service(request, response);
        assertEquals(401, response.getStatus());
        servlet.destroy();
    }
}
