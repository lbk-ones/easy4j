package io.github.lbkones.storage;

import io.github.lbkones.base.properties.StorageProperties;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.context.Config;
import io.github.lbkones.context.api.storage.FileStorage;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.crypto.DigestUtil;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用独占临时目录、H2 和真实存储管理器验证文件访问边界及元数据补偿，不访问云端。
 */
class StorageTest {
    @TempDir
    Path root;

    /**
     * 无主库也能只配置目录或云端。验证自动装配、实例隔离、区域和两种 S3 寻址方式。
     *
     * @throws Exception 创建目录或签名失败
     */
    @Test
    void bindsAllStoresAndSignsWithoutNetwork() throws Exception {
        var context = new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(
                io.github.lbkones.base.properties.Config.class, StorageAutoConfiguration.class,
                StorageMetadataConfiguration.class));
        context.run(app -> assertThat(app).doesNotHaveBean(StorageManager.class));
        context.withPropertyValues("easy4j.storage.url=local:" + root,
                        "easy4j.storage.stores.backup.type=MINIO",
                        "easy4j.storage.stores.backup.endpoint=https://objects.example",
                        "easy4j.storage.stores.backup.bucket=archive",
                        "easy4j.storage.stores.backup.access-key=key",
                        "easy4j.storage.stores.backup.secret-key=example-secret",
                        "easy4j.storage.stores.backup.region=cn-one")
                .run(app -> {
                    assertThat(app).hasSingleBean(StorageManager.class).doesNotHaveBean(FileStorage.class);
                    var manager = app.getBean(StorageManager.class);
                    assertEquals("default", manager.defaultStore());
                    assertEquals(StorageProperties.Type.MINIO, manager.store("backup").type());
                    assertThrows(EasyException.class, () -> manager.store("unknown"));
                });
        var options = new StorageProperties();
        options.setDefaultStore("s3");
        for (String type : new String[]{"s3", "minio", "oss", "cos", "qiniu", "unicom", "ks3", "k3s"}) {
            options.getLocations().put(type, type + ":https://files.example/bucket?region=cn-one@key:fake:@secret");
        }
        try (var manager = new StorageManager(options)) {
            for (String name : manager.names()) {
                var link = manager.store(name).downloadUrl("文档/a b+.txt", 120).orElseThrow();
                assertEquals(switch (name) {
                    case "oss", "cos", "ks3", "k3s" -> "bucket.files.example";
                    default -> "files.example";
                }, link.getHost(), name);
                assertTrue(link.getQuery().contains("X-Amz-Signature="));
                assertTrue(link.getQuery().contains("/cn-one/s3/aws4_request"));
                assertTrue(link.getQuery().contains("X-Amz-Expires=120"));
                assertFalse(link.toString().contains("secret"));
                assertThrows(EasyException.class, () -> manager.store(name).downloadUrl("key", 604801));
            }
        }
        /*
         * 两个别名仅相差显式默认端口，移动同名对象必须在发出网络请求前拒绝。
         */
        options.getLocations().put("port", "s3:https://files.example:443/bucket?region=cn-one@key:secret");
        try (var manager = new StorageManager(options)) {
            assertThrows(EasyException.class, () -> manager.transfer("s3", "k", "port", "k", true));
        }
    }

    /**
     * 以独立临时目录代替挂载点，验证跨实例传输、分页、部分读取与写入中断恢复。
     *
     * @throws Exception 目录或文件访问失败
     */
    @Test
    void isolatesMountedDirectoriesAndPreservesOldContentOnFailure() throws Exception {
        var config = new StorageProperties();
        config.setUrl("local:" + root.resolve("work"));
        config.getLocations().put("alias", "local:" + root.resolve("work"));
        config.getLocations().put("nas", "nfs:" + root.resolve("nas"));
        assertThrows(IOException.class, () -> new StorageManager(config));
        Files.createDirectory(root.resolve("nas"));
        try (var manager = new StorageManager(config)) {
            var disk = manager.store(null);
            var nas = manager.store("nas");
            byte[] bytes = {1, 2, 3};
            disk.put("a/1", new ByteArrayInputStream(bytes), 3, null);
            assertThrows(IOException.class, () -> disk.put("a/1", new ByteArrayInputStream(bytes), 4, null));
            try (var data = disk.open("a/1", 1, 1)) {
                assertArrayEquals(new byte[]{2}, data.readAllBytes());
            }
            disk.copy("a/1", "a/2");
            assertEquals("a/1", disk.list("a/", "", 1).get(0).key());
            assertEquals("a/2", disk.list("a/", "a/1", 1).get(0).key());
            disk.move("a/2", "a/3");
            assertFalse(disk.exists("a/2"));
            manager.transfer("default", "a/3", "nas", "a/1", true);
            assertTrue(nas.exists("a/1"));
            assertFalse(disk.exists("a/3"));
            nas.delete("a/1");
            nas.delete("a/1");
            assertFalse(nas.exists("a/1"));
            assertTrue(disk.exists("a/1"));
            /*
             * 同一物理目录即使被赋予不同名称，也不能在移动完成后误删原对象。
             */
            assertThrows(EasyException.class, () -> manager.transfer("default", "a/1", "alias", "a/1", true));
            assertTrue(disk.exists("a/1"));
            assertTrue(disk.uploadUrl("test", 60).isEmpty());
            disk.put("stream", new ByteArrayInputStream(bytes), -1, null);
            assertEquals(bytes.length, disk.stat("stream").orElseThrow().size());
            assertThrows(EasyException.class, () -> disk.deleteAll(List.of("stream", "../outside")));
            assertTrue(disk.exists("stream"));
            disk.deleteAll(List.of("stream", "stream", "missing"));
            assertFalse(disk.exists("stream"));
            for (String invalid : new String[]{"../a", "a/..", "/ab", "c:/temp", "a\\b", "a//b", "a/CON.txt"}) {
                assertThrows(EasyException.class, () -> disk.open(invalid), invalid);
            }
            assertThrows(EasyException.class, () -> disk.move("a/1", "a/1"));
            assertThrows(EasyException.class, () -> disk.open("a/1", 0, 0));
            assertThrows(EasyException.class, () -> disk.list(null, null, 0));
        }
    }

    /**
     * 同目录并发覆盖只允许完整版本可见，上传临时文件不能参与列表。
     *
     * @throws Exception 任一并发写入失败
     */
    @Test
    void publishesWholeFilesUnderContention() throws Exception {
        var config = new StorageProperties();
        config.setUrl("local:" + root);
        var pool = Easy4jThreads.newFixedThreadPool(4, "storage-test-");
        try (var manager = new StorageManager(config)) {
            var disk = manager.store(null);
            var writes = new ArrayList<Future<?>>();
            for (int i = 0; i < 24; i++) {
                byte marker = (byte) i;
                writes.add(pool.submit(() -> {
                    byte[] bytes = new byte[90000];
                    Arrays.fill(bytes, marker);
                    disk.put("same/key", new ByteArrayInputStream(bytes), bytes.length, null);
                    return null;
                }));
            }
            for (var result : writes) result.get();
            assertEquals(1, disk.list(null, null, 10).size());
            try (var data = disk.open("same/key")) {
                byte[] bytes = data.readAllBytes();
                assertThat(bytes).hasSize(90000).containsOnly(bytes[0]);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * 通过上下文获取托管服务，校验私有隔离、公开访问、删除失效及上传失败后的双向清理。
     *
     * @throws Exception 自动建表、ORM 读写或模拟 Servlet 调用失败
     */
    @Test
    void registersMetadataAndServesOnlyPublishedFiles() throws Exception {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        var config = new StorageProperties();
        config.setUrl("local:" + root);
        try (var manager = new StorageManager(config);
             var ddl = new DynamicDDL(db, null, StorageFileRecord.class)) {
            ddl.autoDDLByJavaClass(true);
            var files = new ManagedFileStorage(manager, db, 300);
            var context = new Config().easy4jContext();
            files.registerToContext(context);
            assertSame(files, context.get(FileStorage.class));
            var servlet = new FileRedirectServlet(files);
            byte[] bytes = "说明".getBytes(StandardCharsets.UTF_8);
            var hidden = files.upload(null, "notes.txt", null, new ByteArrayInputStream(bytes),
                    bytes.length, FileStorage.Visibility.PRIVATE);
            assertNull(hidden.url());
            assertEquals(404, get(servlet, "/" + hidden.id()).getStatus());
            assertEquals(404, get(servlet, "/" + hidden.id() + "/content").getStatus());
            assertTrue(files.delete(hidden.id()));
            var image = files.upload(null, "image.png", "image/png", new ByteArrayInputStream(bytes),
                    bytes.length, FileStorage.Visibility.PUBLIC);
            assertEquals(DigestUtil.sha256Hex(bytes), image.sha256());
            assertEquals(image, files.find(image.id()).orElseThrow());
            var redirect = get(servlet, "/" + image.id());
            assertEquals(302, redirect.getStatus());
            assertEquals("/demo" + image.url() + "/content", redirect.getHeader("Location"));
            assertArrayEquals(bytes, get(servlet, "/" + image.id() + "/content").getContentAsByteArray());
            assertTrue(files.delete(image.id()));
            assertFalse(files.delete(image.id()));
            assertEquals(404, get(servlet, "/" + image.id()).getStatus());
            assertEquals(404, get(servlet, "/../../secrets").getStatus());
            for (long size : new long[]{1, 100}) {
                assertThrows(IOException.class, () -> files.upload(null, "bad", null,
                        new ByteArrayInputStream(bytes), size, FileStorage.Visibility.PUBLIC));
            }
            var orm = OrmFactory.getInternal(db, options -> options.setPrintSqlIs(false));
            assertTrue(orm.query(WhereBuild.get(), StorageFileRecord.class).isEmpty());
            assertTrue(manager.store(null).list(null, null, 10).isEmpty());
        } finally {
            db.shutdown();
        }
    }

    /**
     * 模拟挂载卷暂时无法删除对象。首次失败后固定链接必须失效，控制台可查看待清理记录，
     * 恢复卷后用原存储和文件编号完成清理。
     *
     * @throws Exception 搭建独立 H2、模拟卷故障或调用文件服务失败
     */
    @Test
    void retriesDeletionWithoutRepublishingTheFile() throws Exception {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        var config = new StorageProperties();
        config.setUrl("nfs:" + root);
        try (var manager = new StorageManager(config);
             var ddl = new DynamicDDL(db, null, StorageFileRecord.class)) {
            ddl.autoDDLByJavaClass(true);
            var files = new ManagedFileStorage(manager, db, 300);
            var servlet = new FileRedirectServlet(files);
            var file = files.upload(null, "empty.txt", "text/plain", new ByteArrayInputStream(new byte[0]),
                    0, FileStorage.Visibility.PUBLIC);
            var orm = OrmFactory.getInternal(db, options -> options.setPrintSqlIs(false));
            var row = orm.queryByPrimaryKey(file.id(), StorageFileRecord.class);
            Path object = root.resolve(row.getObjectKey());
            /*
             * 用同名目录代替对象，稳定复现平台无关的删除错误，避免通过修改文件权限影响宿主环境。
             */
            Path backup = Files.move(object, root.resolve("backup"));
            Files.createDirectory(object);
            assertThrows(IOException.class, () -> files.delete(file.id()));
            assertTrue(files.find(file.id()).isEmpty());
            assertEquals(404, get(servlet, "/" + file.id()).getStatus());
            assertEquals("DELETING", orm.queryByPrimaryKey(file.id(), StorageFileRecord.class).getFileState());
            /*
             * 待清理记录必须允许管理员发现并重试，但不能再次发布访问地址。
             */
            var retry = JsonMapper.shared().valueToTree(files.list("default", null, new Page<>(1, 10)))
                    .path("records").path(0);
            assertTrue(retry.path("deleting").asBoolean());
            assertEquals(file.id(), retry.path("file").path("id").asString());
            assertTrue(retry.path("file").path("url").isNull());
            Files.delete(object);
            Files.move(backup, object);
            assertFalse(files.delete("backup", file.id()));
            assertTrue(files.delete("default", file.id()));
            assertFalse(Files.exists(object));
            assertNull(orm.queryByPrimaryKey(file.id(), StorageFileRecord.class));
            assertFalse(files.delete(file.id()));
        } finally {
            db.shutdown();
        }
    }

    /**
     * 以非根上下文访问固定地址，避免重定向丢失宿主前缀。
     *
     * @param servlet 当前实例的只读入口
     * @param path 固定前缀后的路径
     * @return 本次模拟响应
     * @throws Exception Servlet 执行失败
     */
    private MockHttpServletResponse get(FileRedirectServlet servlet, String path) throws Exception {
        var request = new MockHttpServletRequest("GET", "/demo/e4j/files" + path);
        request.setContextPath("/demo");
        request.setPathInfo(path);
        var response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }
}
