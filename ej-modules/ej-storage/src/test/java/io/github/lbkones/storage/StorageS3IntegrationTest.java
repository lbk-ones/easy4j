package io.github.lbkones.storage;

import io.github.lbkones.base.properties.StorageProperties;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.context.api.storage.FileStorage;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.RemoveBucketArgs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 仅使用回环地址上的专用 S3 测试服务。每次随机建桶并删除该桶，不操作预存的业务对象。
 */
@EnabledIfEnvironmentVariable(named = "EASY4J_TEST_S3", matches = "http://127[.]0[.]0[.]1:[0-9]+")
class StorageS3IntegrationTest {

    /**
     * 对每个兼容配置执行真实读写、限时直传、范围读取、列表、服务端复制和删除。
     * 测试桶采用路径寻址，云厂商域名风格签名由 StorageTest 独立验证。
     *
     * @throws Exception 服务连接、签名、读写或清理失败
     */
    @Test
    void exercisesEveryProfileOnAnIsolatedBucket() throws Exception {
        String address = System.getenv("EASY4J_TEST_S3");
        String key = System.getenv("EASY4J_TEST_S3_KEY");
        String secret = System.getenv("EASY4J_TEST_S3_SECRET");
        String bucket = "ej-" + UUID.randomUUID();
        String original = "图标/a b+%25.png";
        String target = "图标/copy.png";
        byte[] data = "文件内容-ABC".getBytes(StandardCharsets.UTF_8);
        var http = HttpClient.newHttpClient();
        try (var admin = MinioClient.builder().endpoint(address).credentials(key, secret).region("us-east-1").build()) {
            admin.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
            try {
                for (String kind : new String[]{"s3", "minio", "oss", "cos", "qiniu", "unicom", "ks3"}) {
                    var config = new StorageProperties();
                    config.setUrl(kind + ":" + address + "/" + bucket
                            + "?style=path&region=us-east-1&list=" + ("ks3".equals(kind) ? "v1" : "v2")
                            + "@" + key + ":" + secret);
                    config.getLocations().put("alias", config.getUrl());
                    try (var manager = new StorageManager(config)) {
                        var store = manager.store(null);
                        try {
                            assertFalse(store.exists(original), kind);
                            store.put(original, new ByteArrayInputStream(data), data.length, "image/png");
                            assertEquals(data.length, store.stat(original).orElseThrow().size(), kind);
                            try (var range = store.open(original, data.length - 3, 2)) {
                                assertArrayEquals(new byte[]{65, 66}, range.readAllBytes(), kind);
                            }
                            assertThrows(EasyException.class,
                                    () -> manager.transfer(null, original, "alias", original, true));
                            store.copy(original, target);
                            var first = store.list("图标/", null, 1);
                            assertEquals(original, first.get(0).key());
                            assertEquals(target, store.list("图标/", original, 1).get(0).key());
                            URI url = store.downloadUrl(target, 90).orElseThrow();
                            var response = http.send(HttpRequest.newBuilder(url).GET().build(),
                                    HttpResponse.BodyHandlers.ofByteArray());
                            assertEquals(200, response.statusCode(), kind);
                            assertArrayEquals(data, response.body(), kind);
                            URI upload = store.uploadUrl("direct", 60).orElseThrow();
                            var put = http.send(HttpRequest.newBuilder(upload)
                                    .PUT(HttpRequest.BodyPublishers.ofByteArray(data)).build(),
                                    HttpResponse.BodyHandlers.discarding());
                            assertEquals(200, put.statusCode());
                            assertEquals(data.length, store.stat("direct").orElseThrow().size());
                            if ("s3".equals(kind)) {
                                /*
                                 * 零字节对象应可读取。声明长度大于数据量时应当失败且不覆盖旧内容。
                                 */
                                store.put(target, new ByteArrayInputStream(data), 0, null);
                                assertEquals(0, store.stat(target).orElseThrow().size());
                                assertThrows(IOException.class, () -> store.put(target,
                                        new ByteArrayInputStream(data), data.length + 1, null));
                                assertEquals(0, store.stat(target).orElseThrow().size());
                                managedUpload(manager, http);
                                byte[] stream = new byte[9 * 1024 * 1024];
                                stream[stream.length - 1] = 42;
                                store.put(target, new ByteArrayInputStream(stream), -1, null);
                                try (var last = store.open(target, stream.length - 1, -1)) {
                                    assertEquals(42, last.read());
                                }
                            }
                        } finally {
                            store.deleteAll(List.of(original, target, "direct"));
                        }
                    }
                }
            } finally {
                admin.removeBucket(RemoveBucketArgs.builder().bucket(bucket).build());
            }
        }
    }

    /**
     * 在真实 S3 服务和独立 H2 主库间验证固定地址、内容摘要及超长流的补偿。
     *
     * @param manager 已配置的回环测试桶
     * @param http 当前测试复用的 HTTP 客户端
     * @throws Exception 建表、上传、签名或 HTTP 调用失败
     */
    private void managedUpload(StorageManager manager, HttpClient http) throws Exception {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        byte[] data = "托管云文件".getBytes(StandardCharsets.UTF_8);
        try (var ddl = new DynamicDDL(db, null, StorageFileRecord.class)) {
            ddl.autoDDLByJavaClass(true);
            var files = new ManagedFileStorage(manager, db, 100);
            var file = files.upload(null, "demo.txt", "text/plain", new ByteArrayInputStream(data),
                    data.length, FileStorage.Visibility.PUBLIC);
            try {
                assertEquals(DigestUtil.sha256Hex(data), file.sha256());
                var request = new MockHttpServletRequest("GET", file.url());
                request.setPathInfo("/" + file.id());
                var response = new MockHttpServletResponse();
                new FileRedirectServlet(files).service(request, response);
                assertEquals(302, response.getStatus());
                var location = URI.create(response.getHeader("Location"));
                var download = http.send(HttpRequest.newBuilder(location).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, download.statusCode());
                assertArrayEquals(data, download.body());
                assertThrows(IOException.class, () -> files.upload(null, "too-long.txt", "text/plain",
                        new ByteArrayInputStream(data), data.length - 1, FileStorage.Visibility.PRIVATE));
            } finally {
                files.delete(file.id());
            }
            assertTrue(manager.store(null).list("managed/", null, 2).isEmpty());
        } finally {
            db.shutdown();
        }
    }
}
