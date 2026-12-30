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
package io.github.lbkones.console;

import tools.jackson.databind.JsonNode;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.registry.jdbc.JdbcOperate;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.integrated.spring.SpringIntegrated;
import jakarta.servlet.ServletContext;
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
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 从控制台 Servlet 入口验证数据库查询、鉴权和 JSON 输出，每个用例使用独立的 H2 数据库。
 */
class ConsoleDatabaseTest {
    private final Environment originalEnvironment = Easy4j.environment;
    private final ApplicationContext originalContext = Easy4j.applicationContext;
    private final ConsoleServlet servlet = new ConsoleServlet();
    private JdbcDataSource dataSource;

    @BeforeEach
    void setUp() throws Exception {
        servlet.init(new MockServletConfig());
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
        servlet.destroy();
        Easy4j.environment = originalEnvironment;
        Easy4j.applicationContext = originalContext;
    }

    private MockHttpServletRequest request(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/e4j/console" + path);
        request.setServletPath("/e4j/console");
        return request;
    }

    private MockHttpServletResponse perform(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }

    private JsonNode json(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = perform(request);
        assertEquals(200, response.getStatus(), response.getContentAsString());
        return JacksonUtil.getMapper().readTree(response.getContentAsString());
    }

    /**
     * 按时间段检索真实请求日志，再用返回的标识核对详情。
     *
     * @throws Exception 准备数据、分发请求或解析响应失败
     */
    @Test
    void requestLogTimeRangeAndDetailUseActualDatabase() throws Exception {
        IDBAccess access = OrmFactory.getInternal(dataSource, config -> {
            config.setInTransaction(false);
            config.setPrintSqlIs(false);
        });
        try (MockedStatic<OrmInternal> orm = mockStatic(OrmInternal.class)) {
            orm.when(OrmInternal::getNoTransactionOrm).thenReturn(access);
            MockHttpServletRequest request = request("GET", "/api/logs/requests");
            request.setParameter("from", Instant.now().minusSeconds(3600).toString());
            request.setParameter("to", Instant.now().plusSeconds(60).toString());
            request.setParameter("traceId", "trace-test");
            request.setParameter("tag", "order");
            var result = json(request);
            assertEquals(1, result.get("total").asInt());
            assertEquals("recent", result.get("records").get(0).get("id").asString());
            request = request("GET", "/api/logs/request-detail");
            request.setParameter("id", "recent");
            assertEquals("trace-test", json(request).get("traceId").asString());
            request.setParameter("id", "old");
            assertEquals("old", json(request).get("id").asString());
        }
    }

    /**
     * 权限查询仅输出允许公开的用户和会话字段，凭据不得进入响应。
     *
     * @throws Exception 准备数据、分发请求或解析响应失败
     */
    @Test
    void securityQueriesOnlyPublicUserAndSessionFields() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("create table sys_sec_user (user_id bigint, username varchar(128), username_cn varchar(128), nick_name varchar(128), is_enabled int, is_deleted int, password varchar(128))");
            statement.execute("insert into sys_sec_user values (1, 'alice', 'Alice', 'A', 1, 0, 'secret-password')");
            statement.execute("create table sys_sec_session (session_id bigint, username varchar(128), user_id bigint, ip varchar(64), is_invalid int, create_time timestamp, last_update_time timestamp, sha_token varchar(128))");
            statement.execute("insert into sys_sec_session values (2, 'alice', 1, '127.0.0.1', 1, CURRENT_TIMESTAMP(), CURRENT_TIMESTAMP(), 'secret-token')");
        }
        try (MockedStatic<ManagementController> modules = mockStatic(ManagementController.class, CALLS_REAL_METHODS)) {
            modules.when(() -> ManagementController.hasBean("io.github.lbkones.sauth.core.SecurityService")).thenReturn(true);
            modules.when(() -> ManagementController.hasBean("io.github.lbkones.sauth.session.RedisSessionStrategy")).thenReturn(false);
            MockHttpServletRequest request = request("GET", "/api/security");
            String users = json(request).toString();
            assertTrue(users.contains("alice"));
            assertFalse(users.contains("secret-password"));
            request.setParameter("kind", "sessions");
            JsonNode sessions = json(request);
            assertEquals("数据库会话", sessions.get("scope").asString());
            assertTrue(sessions.toString().contains("alice"));
            assertFalse(sessions.toString().contains("secret-token"));

            /*
             * 切换为固定账号和内存会话后，旧表仍存在也不能把其中的记录当成当前数据。
             */
            modules.when(() -> ManagementController.hasBean("io.github.lbkones.sauth.session.JvmMemorySessionStrategy"))
                    .thenReturn(true);
            modules.when(() -> ManagementController.hasBean("io.github.lbkones.sauth.core.loaduser.FixedAccounts"))
                    .thenReturn(true);
            assertTrue(json(request).get("message").asString().contains("JVM"));
            assertTrue(json(request("GET", "/api/security")).get("message").asString().contains("固定账号"));
        }
    }

    /**
     * 从控制台读取锁状态，验证快照使用当前应用注册的数据源。
     *
     * @throws Exception 准备数据、分发请求或解析响应失败
     */
    @Test
    void lockSnapshotUsesConfiguredDataSource() throws Exception {
        var result = json(request("GET", "/api/locks"));
        assertEquals("lock-1", result.get("records").get(0).get("key").asString());
        assertEquals("无到期时间", result.get("records").get(0).get("status").asString());
    }

    /**
     * 比较操作日志列表和详情，核对同一条记录的业务信息。
     *
     * @throws Exception 准备数据、分发请求或解析响应失败
     */
    @Test
    void operationLogListAndDetailUseActualDatabase() throws Exception {
        IDBAccess access = OrmFactory.getInternal(dataSource, config -> {
            config.setInTransaction(false);
            config.setPrintSqlIs(false);
        });
        try (MockedStatic<OrmInternal> orm = mockStatic(OrmInternal.class)) {
            orm.when(OrmInternal::getNoTransactionOrm).thenReturn(access);
            MockHttpServletRequest request = request("GET", "/api/logs/operations");
            request.setParameter("status", "1");
            request.setParameter("module", "order");
            request.setParameter("action", "create");
            request.setParameter("operator", "alice");
            var result = json(request);
            assertEquals(1, result.get("total").asInt());
            assertEquals("order", result.get("records").get(0).get("module").asString());
            request = request("GET", "/api/logs/operation-detail");
            request.setParameter("id", "1");
            assertEquals("alice", json(request).get("operatorName").asString());
            request.setParameter("id", "2");
            assertEquals("bob", json(request).get("operatorName").asString());
        }
    }

    /**
     * 携带正确凭据查询日志，验证认证后的请求进入实际数据库查询。
     *
     * @throws Exception 准备数据、分发请求或解析响应失败
     */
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
            request.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                    "reader:test-password".getBytes(StandardCharsets.UTF_8)));
            MockHttpServletResponse response = new MockHttpServletResponse();
            servlet.service(request, response);
            assertEquals(200, response.getStatus());
            var result = JacksonUtil.getMapper().readTree(response.getContentAsString());
            assertEquals(1, result.get("total").asInt());
            assertEquals("recent", result.get("records").get(0).get("id").asString());
        } finally {
            servlet.destroy();
        }
    }

    /**
     * 验证 RPC 依赖存在时首页可以识别模块，空容器内各模块的查询则返回未启用状态。
     *
     * @throws Exception 控制台请求或响应解析失败
     */
    @Test
    void optionalModulesReportUnavailableWithoutBeans() throws Exception {
        try (StaticApplicationContext context = new StaticApplicationContext()) {
            context.refresh();
            Easy4j.applicationContext = context;
            var modules = new OverviewController().modules(new MockHttpServletRequest(mock(ServletContext.class)));
            assertTrue(modules.getRecords().stream()
                    .anyMatch(module -> "rpc".equals(module.getId()) && module.isInstalled()));
            /*
             * 控制台不依赖存储模块。即使没有安装该模块，也应返回禁用入口及可操作的提示。
             */
            assertTrue(modules.getRecords().stream().anyMatch(module -> "storage".equals(module.getId())
                    && !module.isInstalled() && module.getReason().contains("ej-storage")));
            assertEquals("RPC 未启用", json(request("GET", "/api/rpc")).get("message").asString());
            assertFalse(json(request("GET", "/api/schedule")).get("available").asBoolean());
            assertFalse(json(request("GET", "/api/redis")).get("available").asBoolean());
            assertFalse(json(request("GET", "/api/idempotency")).get("available").asBoolean());
        }
    }

    /**
     * 通过控制台入口读取由 RPC 集成工厂指定的注册库，验证业务节点和停发记录没有混入 RPC 列表。
     * 令第二次查询遇到缺表错误，确认失败时同样通过原适配器归还连接。
     *
     * @throws Exception 测试建表、控制台请求或响应解析失败
     */
    @Test
    void rpcSnapshotUsesIntegratedRegistryAndReleasesConnections() throws Exception {
        when(Easy4j.applicationContext.getBeanNamesForType(SpringIntegrated.class))
                .thenReturn(new String[]{"springIntegrated"});
        E4jRpcConfig config = new E4jRpcConfig();
        config.setRegisterType(RegisterType.JDBC);
        JdbcOperate jdbc = mock(JdbcOperate.class);
        try (MockedStatic<IntegratedFactory> factory = mockStatic(IntegratedFactory.class);
             Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            factory.when(IntegratedFactory::getConfig).thenReturn(config);
            factory.when(IntegratedFactory::getRegistryJdbc).thenReturn(jdbc);
            when(jdbc.getConnection()).thenReturn(connection);
            statement.execute("create table sys_e4j_jdbc_reg_data "
                    + "(data_key varchar(512), data_type varchar(32), last_update_date timestamp)");
            statement.execute("insert into sys_e4j_jdbc_reg_data values "
                    + "('/rpc/custom/demo', 'service', CURRENT_TIMESTAMP), "
                    + "('/e4j/registry/jobs/live/worker', 'worker', CURRENT_TIMESTAMP), "
                    + "('/e4j/registry/jobs/disabled/worker', 'disabled', CURRENT_TIMESTAMP)");

            JsonNode result = json(request("GET", "/api/rpc"));
            assertTrue(result.get("available").asBoolean(), result.toString());
            assertEquals(1, result.get("records").size());
            assertEquals("/rpc/custom/demo", result.get("records").get(0).get("key").asString());
            verify(jdbc).releaseConnection(connection);

            statement.execute("drop table sys_e4j_jdbc_reg_data");
            assertFalse(json(request("GET", "/api/rpc")).get("available").asBoolean());
            verify(jdbc, times(2)).releaseConnection(connection);
        }
    }

    /**
     * 验证 JSON 筛选条件正常生效，非法正文不能被当作无条件查询。
     *
     * @throws Exception 准备数据、分发请求或解析响应失败
     */
    @Test
    void logQueriesBindJsonFiltersAndRejectMalformedBodies() throws Exception {
        IDBAccess access = OrmFactory.getInternal(dataSource, config -> {
            config.setInTransaction(false);
            config.setPrintSqlIs(false);
        });
        try (MockedStatic<OrmInternal> orm = mockStatic(OrmInternal.class)) {
            orm.when(OrmInternal::getNoTransactionOrm).thenReturn(access);

            MockHttpServletRequest requests = request("POST", "/api/logs/requests");
            requests.setContentType("application/json");
            requests.setContent("""
                    {"from":"2019-12-31T00:00:00Z","to":"2020-01-02T00:00:00Z","status":"0","page":1}
                    """.getBytes(StandardCharsets.UTF_8));
            JsonNode requestLogs = json(requests);
            assertEquals(1, requestLogs.get("total").asInt());
            assertEquals("old", requestLogs.get("records").get(0).get("id").asString());

            MockHttpServletRequest operations = request("POST", "/api/logs/operations");
            operations.setContentType("application/json");
            operations.setContent("{\"module\":\"other\"}".getBytes(StandardCharsets.UTF_8));
            JsonNode operationLogs = json(operations);
            assertEquals(1, operationLogs.get("total").asInt());
            assertEquals("bob", operationLogs.get("records").get(0).get("operatorName").asString());

            MockHttpServletRequest malformed = request("POST", "/api/logs/operations");
            malformed.setContentType("application/json");
            malformed.setContent("{".getBytes(StandardCharsets.UTF_8));
            assertEquals(400, perform(malformed).getStatus());
        }
    }
}
