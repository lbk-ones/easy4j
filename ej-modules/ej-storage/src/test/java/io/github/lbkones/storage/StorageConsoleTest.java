package io.github.lbkones.storage;

import io.github.lbkones.base.properties.StorageProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.servletmvc.Easy4jServlet;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过控制台使用的 Servlet 分发和认证机制验证两套目录及独立 H2，测试结束关闭所有本地资源。
 */
class StorageConsoleTest {
    private static final String PATH = "/api/storage";
    private static final byte[] CONTENT = "<script>文本</script>".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path root;

    /**
     * 验证文件列表、公开和私有上传、受保护的附件下载、跨实例误操作拦截和删除后的访问结果。
     *
     * @throws Exception 初始化 H2、Servlet 分发或 JSON 读取失败
     */
    @Test
    void managesOnlyFilesOfTheSelectedStore() throws Exception {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        var config = new StorageProperties();
        config.setUrl("local:" + root.resolve("disk"));
        config.getLocations().put("backup", "local:" + root.resolve("backup"));
        try (var manager = new StorageManager(config);
             var ddl = new DynamicDDL(db, null, StorageFileRecord.class);
             var context = new GenericApplicationContext()) {
            ddl.autoDDLByJavaClass(true);
            var files = new ManagedFileStorage(manager, db, 300);
            context.registerBean(StorageManager.class, () -> manager);
            context.registerBean(ManagedFileStorage.class, () -> files);
            context.getEnvironment().getPropertySources().addFirst(
                    new MapPropertySource("limit", Map.of("easy4j.console.max-page-size", "1")));
            context.refresh();
            var servlet = new Easy4jServlet("easy4j-console-ui");
            servlet.setObtainClasses(new Class<?>[]{StorageConsoleController.class});
            var auth = new MockServletConfig();
            auth.addInitParameter("enableBasicAuth", "true");
            auth.addInitParameter("username", "reader");
            auth.addInitParameter("password", "test-password");
            servlet.init(auth);
            try (var scope = Easy4j.useApplicationContext(context)) {
                var mapper = JsonMapper.shared();
                var unauthorized = request("GET", "", null);
                unauthorized.removeHeader("Authorization");
                assertEquals(401, send(servlet, unauthorized).getStatus());
                var initial = mapper.readTree(send(servlet, request("GET", "", null)).getContentAsByteArray());
                assertEquals("default", initial.path("store").asString());
                assertEquals("/app", initial.path("contextPath").asString());
                assertEquals(2, initial.path("stores").size());
                assertEquals(400, send(servlet, request("GET", "", "unknown")).getStatus());

                /*
                 * 缺少来源标记、重复实例和未指定公开范围均不可落盘。
                 */
                var denied = upload("PUBLIC", "one");
                denied.removeHeader("X-Storage-Admin");
                assertEquals(403, send(servlet, denied).getStatus());
                var foreign = upload("PUBLIC", "two");
                foreign.addHeader("Sec-Fetch-Site", "cross-site");
                assertEquals(403, send(servlet, foreign).getStatus());
                var duplicate = upload("PUBLIC", "three");
                duplicate.addParameter("store", "default");
                assertEquals(400, send(servlet, duplicate).getStatus());
                assertEquals(400, send(servlet, upload("invalid", "four")).getStatus());
                assertEquals(400, send(servlet, upload("PUBLIC", "../file")).getStatus());
                assertTrue(manager.store("backup").list(null, null, 10).isEmpty());

                var saved = send(servlet, upload("PUBLIC", "测试.html"));
                assertEquals(200, saved.getStatus(), saved.getContentAsString(StandardCharsets.UTF_8));
                var publicItem = mapper.readTree(saved.getContentAsByteArray());
                var id = publicItem.path("id").asString();
                assertEquals("/e4j/files/" + id, publicItem.path("url").asString());
                var hidden = mapper.readTree(send(servlet, upload("PRIVATE", "其他内容")).getContentAsByteArray());
                assertTrue(hidden.path("url").isNull());
                var list = request("GET", "", "backup");
                var total = mapper.readTree(send(servlet, list).getContentAsByteArray()).path("page");
                assertEquals(2, total.path("total").asInt());
                assertEquals(1, total.path("records").size());
                list.addParameter("name", "测试");
                var filtered = mapper.readTree(send(servlet, list).getContentAsByteArray()).path("page");
                assertEquals(1, filtered.path("total").asInt());
                assertEquals(id, filtered.path("records").path(0).path("file").path("id").asString());
                assertFalse(filtered.toString().contains("managed/"));

                /*
                 * 知道文件编号也不可从其他存储下载或删除。客户端声明的 HTML 一律按附件下载。
                 */
                var download = request("GET", "/file", "default");
                download.addParameter("id", id);
                assertEquals(404, send(servlet, download).getStatus());
                var delete = request("POST", "/delete", null);
                delete.addParameter("id", id);
                assertEquals(400, send(servlet, delete).getStatus());
                delete.setParameter("store", "default");
                assertEquals(404, send(servlet, delete).getStatus());
                download.setParameter("store", "backup");
                var attachment = send(servlet, download);
                assertArrayEquals(CONTENT, attachment.getContentAsByteArray());
                assertEquals("application/octet-stream", attachment.getContentType());
                assertTrue(attachment.getHeader("Content-Disposition").startsWith("attachment;"));
                assertEquals("no-store", attachment.getHeader("Cache-Control"));
                delete.setParameter("store", "backup");
                assertEquals(200, send(servlet, delete).getStatus());
                assertEquals(404, send(servlet, download).getStatus());
                assertEquals(404, send(servlet, delete).getStatus());
                assertTrue(files.find(id).isEmpty());
            } finally {
                servlet.destroy();
            }
        } finally {
            db.shutdown();
        }
    }

    /**
     * 构造独立的带认证请求，模拟非根应用内的相对控制台路径。
     *
     * @param method HTTP 方法
     * @param action 存储接口后缀
     * @param store 可省略的实例名
     * @return 可追加测试条件的模拟请求
     */
    private MockHttpServletRequest request(String method, String action, String store) {
        var request = new MockHttpServletRequest(method, "/app/e4j/console" + PATH + action);
        request.setContextPath("/app");
        request.setServletPath("/e4j/console");
        request.setPathInfo(PATH + action);
        request.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                "reader:test-password".getBytes(StandardCharsets.UTF_8)));
        request.addHeader("X-Storage-Admin", "1");
        if (store != null) request.addParameter("store", store);
        return request;
    }

    /**
     * 用同一份 HTML 内容验证文件名约束和下载时的主动内容隔离。
     *
     * @param visibility 上传可见性或测试用无效值
     * @param name 展示名
     * @return 准备提交的原始二进制请求
     */
    private MockHttpServletRequest upload(String visibility, String name) {
        var request = request("POST", "/upload", "backup");
        request.addParameter("visibility", visibility);
        request.addParameter("name", name);
        request.addParameter("type", "text/html");
        request.setContentType("application/octet-stream");
        request.setContent(CONTENT);
        return request;
    }

    /**
     * 使用真实分发链处理请求，便于同时验证鉴权与数据序列化。
     *
     * @param servlet 已启用认证的入口
     * @param request 这一次的请求
     * @return 新建且已写入的模拟响应
     * @throws Exception 分发过程发生异常
     */
    private MockHttpServletResponse send(Easy4jServlet servlet, MockHttpServletRequest request) throws Exception {
        var response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }
}
