package easy4j.infra.console;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.json.JacksonUtil;
import easy4j.infra.common.utils.servletmvc.ServletHandler;
import easy4j.infra.dbaccess.OrmInternal;
import easy4j.infra.dbaccess.orm.IDBAccess;
import easy4j.infra.dbaccess.orm.OrmFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;
import org.springframework.context.support.StaticApplicationContext;

import javax.sql.DataSource;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConsoleDatabaseTest {
    private final Environment originalEnvironment = Easy4j.environment;
    private final ApplicationContext originalContext = Easy4j.applicationContext;
    private JdbcDataSource dataSource;

    @BeforeEach
    void setUp() throws Exception {
        Easy4j.environment = new MockEnvironment();
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:console_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean(DataSource.class)).thenReturn(dataSource);
        Easy4j.applicationContext = context;
        try (Connection connection = dataSource.getConnection();
             InputStreamReader schema = new InputStreamReader(
                     getClass().getResourceAsStream("/db/log/h2.sql"), StandardCharsets.UTF_8)) {
            RunScript.execute(connection, schema);
            try (Statement statement = connection.createStatement()) {
                statement.execute("insert into sys_log_record (id, tag, status, trace_id, create_date) values ('recent','order','1','trace-test',CURRENT_TIMESTAMP())");
                statement.execute("insert into sys_log_record (id, tag, status, trace_id, create_date) values ('old','order','0','trace-test',TIMESTAMP '2020-01-01 00:00:00')");
                statement.execute("create table sys_lock (id varchar(36), create_date timestamp, expire_date timestamp, remark varchar(200))");
                statement.execute("insert into sys_lock values ('lock-1', CURRENT_TIMESTAMP(), NULL, 'test')");
                statement.execute("create table sys_operation_logs (id bigint primary key, response_code int, response_data clob, error_msg varchar(1024), operator_id bigint, module varchar(64), business_no varchar(128), description varchar(512), request_params clob, created_at timestamp, request_method varchar(8), request_url varchar(1024), operator_name varchar(512), operator_ip varchar(64), request_body clob, updated_at timestamp, success int, cost_time int, operator_ua varchar(512), business_type varchar(64), action varchar(64), business_id varchar(128))");
                statement.execute("insert into sys_operation_logs (id, module, action, success, created_at, operator_name) values (1, 'order', 'create', 1, CURRENT_TIMESTAMP(), 'alice')");
                statement.execute("insert into sys_operation_logs (id, module, action, success, created_at, operator_name) values (2, 'other', 'update', 0, CURRENT_TIMESTAMP(), 'bob')");
            }
        }
    }

    @AfterEach
    void tearDown() {
        Easy4j.environment = originalEnvironment;
        Easy4j.applicationContext = originalContext;
    }

    private ServletHandler handler(MockHttpServletRequest request, MockHttpServletResponse response) {
        ServletHandler handler = new ServletHandler();
        handler.setRequest(request);
        handler.setResponse(response);
        return handler;
    }

    @Test
    void requestLogTimeRangeAndDetailUseActualDatabase() throws Exception {
        IDBAccess access = OrmFactory.getInternal(dataSource, config -> {
            config.setInTransaction(false);
            config.setPrintSqlIs(false);
        });
        try (MockedStatic<OrmInternal> orm = mockStatic(OrmInternal.class)) {
            orm.when(OrmInternal::getNoTransactionOrm).thenReturn(access);
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setParameter("from", Instant.now().minusSeconds(3600).toString());
            request.setParameter("to", Instant.now().plusSeconds(60).toString());
            request.setParameter("traceId", "trace-test");
            request.setParameter("tag", "order");
            MockHttpServletResponse response = new MockHttpServletResponse();
            new LogController().requests(handler(request, response));
            var result = JacksonUtil.getMapper().readTree(response.getContentAsString());
            assertEquals(1, result.get("total").asInt());
            assertEquals("recent", result.get("records").get(0).get("id").asText());
            request = new MockHttpServletRequest();
            request.setParameter("id", "recent");
            response = new MockHttpServletResponse();
            new LogController().requestDetail(handler(request, response));
            assertEquals("trace-test", JacksonUtil.getMapper().readTree(response.getContentAsString()).get("traceId").asText());
            request.setParameter("id", "old");
            response = new MockHttpServletResponse();
            new LogController().requestDetail(handler(request, response));
            assertEquals("old", JacksonUtil.getMapper().readTree(response.getContentAsString()).get("id").asText());
        }
    }

    @Test
    void securityQueriesOnlyPublicUserAndSessionFields() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("create table sys_security_user (user_id bigint, username varchar(128), username_cn varchar(128), nick_name varchar(128), is_enabled int, is_deleted int, password varchar(128))");
            statement.execute("insert into sys_security_user values (1, 'alice', 'Alice', 'A', 1, 0, 'secret-password')");
            statement.execute("create table sys_security_session (session_id bigint, username varchar(128), user_id bigint, ip varchar(64), is_invalid int, create_time timestamp, last_update_time timestamp, sha_token varchar(128))");
            statement.execute("insert into sys_security_session values (2, 'alice', 1, '127.0.0.1', 1, CURRENT_TIMESTAMP(), CURRENT_TIMESTAMP(), 'secret-token')");
        }
        try (MockedStatic<ManagementController> modules = mockStatic(ManagementController.class, CALLS_REAL_METHODS)) {
            modules.when(() -> ManagementController.hasBean("easy4j.module.sauth.core.SecurityService")).thenReturn(true);
            modules.when(() -> ManagementController.hasBean("easy4j.module.sauth.session.RedisSessionStrategy")).thenReturn(false);
            MockHttpServletRequest request = new MockHttpServletRequest();
            MockHttpServletResponse response = new MockHttpServletResponse();
            new ManagementController().security(handler(request, response));
            assertTrue(response.getContentAsString().contains("alice"));
            assertFalse(response.getContentAsString().contains("secret-password"));
            request.setParameter("kind", "sessions");
            response = new MockHttpServletResponse();
            new ManagementController().security(handler(request, response));
            assertTrue(response.getContentAsString().contains("alice"));
            assertFalse(response.getContentAsString().contains("secret-token"));
        }
    }

    @Test
    void lockSnapshotUsesConfiguredDataSource() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        new SnapshotController().locks(handler(new MockHttpServletRequest(), response));
        var result = JacksonUtil.getMapper().readTree(response.getContentAsString());
        assertEquals("lock-1", result.get("records").get(0).get("key").asText());
        assertEquals("无到期时间", result.get("records").get(0).get("status").asText());
    }

    @Test
    void operationLogListAndDetailUseActualDatabase() throws Exception {
        IDBAccess access = OrmFactory.getInternal(dataSource, config -> {
            config.setInTransaction(false);
            config.setPrintSqlIs(false);
        });
        try (MockedStatic<OrmInternal> orm = mockStatic(OrmInternal.class)) {
            orm.when(OrmInternal::getNoTransactionOrm).thenReturn(access);
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setParameter("status", "1");
            request.setParameter("module", "order");
            request.setParameter("action", "create");
            request.setParameter("operator", "alice");
            MockHttpServletResponse response = new MockHttpServletResponse();
            new LogController().operations(handler(request, response));
            var result = JacksonUtil.getMapper().readTree(response.getContentAsString());
            assertEquals(1, result.get("total").asInt());
            assertEquals("order", result.get("records").get(0).get("module").asText());
            request = new MockHttpServletRequest();
            request.setParameter("id", "1");
            response = new MockHttpServletResponse();
            new LogController().operationDetail(handler(request, response));
            assertEquals("alice", JacksonUtil.getMapper().readTree(response.getContentAsString()).get("operatorName").asText());
            request.setParameter("id", "2");
            response = new MockHttpServletResponse();
            new LogController().operationDetail(handler(request, response));
            assertEquals("bob", JacksonUtil.getMapper().readTree(response.getContentAsString()).get("operatorName").asText());
        }
    }

    @Test
    void authenticatedServletServesRealRequestLogQuery() throws Exception {
        IDBAccess access = OrmFactory.getInternal(dataSource, config -> {
            config.setInTransaction(false);
            config.setPrintSqlIs(false);
        });
        ConsoleServlet servlet = new ConsoleServlet();
        MockServletConfig config = new MockServletConfig();
        config.addInitParameter("enableBasicAuth", "true");
        config.addInitParameter("username", "reader");
        config.addInitParameter("password", "test-password");
        servlet.init(config);
        try (MockedStatic<OrmInternal> orm = mockStatic(OrmInternal.class)) {
            orm.when(OrmInternal::getNoTransactionOrm).thenReturn(access);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/e4j/console/api/logs/requests");
            request.setServletPath("/e4j/console");
            request.setParameter("traceId", "trace-test");
            request.addHeader("Authorization", "Basic " + java.util.Base64.getEncoder().encodeToString(
                    "reader:test-password".getBytes(StandardCharsets.UTF_8)));
            MockHttpServletResponse response = new MockHttpServletResponse();
            servlet.service(request, response);
            assertEquals(200, response.getStatus());
            var result = JacksonUtil.getMapper().readTree(response.getContentAsString());
            assertEquals(1, result.get("total").asInt());
            assertEquals("recent", result.get("records").get(0).get("id").asText());
        } finally {
            servlet.destroy();
        }
    }

    @Test
    void optionalModulesReportUnavailableWithoutBeans() throws Exception {
        try (StaticApplicationContext context = new StaticApplicationContext()) {
            context.refresh();
            Easy4j.applicationContext = context;
            MockHttpServletResponse response = new MockHttpServletResponse();
            new RuntimeController().quartz(handler(new MockHttpServletRequest(), response));
            assertFalse(JacksonUtil.getMapper().readTree(response.getContentAsString()).get("available").asBoolean());
            response = new MockHttpServletResponse();
            new RuntimeController().redis(handler(new MockHttpServletRequest(), response));
            assertFalse(JacksonUtil.getMapper().readTree(response.getContentAsString()).get("available").asBoolean());
            response = new MockHttpServletResponse();
            new SnapshotController().idempotency(handler(new MockHttpServletRequest(), response));
            assertFalse(JacksonUtil.getMapper().readTree(response.getContentAsString()).get("available").asBoolean());
        }
    }
}
