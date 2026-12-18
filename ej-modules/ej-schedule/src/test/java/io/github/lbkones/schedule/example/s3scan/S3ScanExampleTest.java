package io.github.lbkones.schedule.example.s3scan;

import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.schedule.ShardInfo;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.minio.credentials.StaticProvider;
import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 在真实 MinIO 客户端签名后用 OkHttp 拦截器返回模拟 S3 XML，不发起网络连接。
 * 每个用例独占 H2 内存库，测试结束时关闭 SDK 及测试执行器。
 */
class S3ScanExampleTest {
    private static final String TOKEN = "opaque+/=1";
    private static final String FIRST = """
            <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
              <Name>inventory</Name><EncodingType>url</EncodingType>
              <KeyCount>2</KeyCount><IsTruncated>true</IsTruncated>
              <NextContinuationToken>opaque+/=1</NextContinuationToken>
              <Contents><Key>data%2F000a%2Fa%2Bb</Key><LastModified>2026-01-01T00:00:00.000Z</LastModified><Size>10</Size></Contents>
              <Contents><Key>data%2F000a%2Fnested%2Fb</Key><LastModified>2026-01-01T00:00:00.000Z</LastModified><Size>0</Size></Contents>
            </ListBucketResult>
            """;
    private static final String LAST = """
            <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
              <Name>inventory</Name><KeyCount>1</KeyCount><IsTruncated>false</IsTruncated>
              <Contents><Key>data/000a/z</Key><LastModified>2026-01-01T00:00:00.000Z</LastModified><Size>20</Size></Contents>
            </ListBucketResult>
            """;
    private static final String DENIED = """
            <Error><Code>AccessDenied</Code><Message>private-response</Message></Error>
            """;
    private static final String EMPTY = """
            <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
              <Name>inventory</Name><KeyCount>0</KeyCount><IsTruncated>false</IsTruncated>
            </ListBucketResult>
            """;
    private final JdbcDataSource source = new JdbcDataSource();

    /**
     * 使用实际部署入口建表，跨多个处理器实例共享同一进度。
     */
    @BeforeEach
    void prepare() {
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        S3ScanHandler.initializeSchema(source);
    }

    /**
     * 创建与 Worker 相同的客户端，使用测试凭据和固定回环地址。
     * 拦截器在建立连接之前直接返回响应，不能调用 proceed。
     *
     * @param service 当前场景的请求响应脚本
     * @return 由测试用例负责关闭的客户端
     */
    static S3Pages pages(Interceptor service) {
        return pages(new OkHttpClient.Builder().addInterceptor(service));
    }

    /**
     * 使用测试专用凭据创建客户端。保留构建器便于核实 SDK 实际使用的调度器已关闭。
     *
     * @param http 已安装本地响应拦截器的构建器
     * @return 由测试用例负责关闭的客户端
     */
    private static S3Pages pages(OkHttpClient.Builder http) {
        return new S3Pages("https://127.0.0.1", "us-east-1", "inventory", "data/", 100,
                new StaticProvider("sample-access", "sample-secret", null), http);
    }

    /**
     * 空目录也要写入完成标记。验证最后一个前缀的宽度，以及 Worker 关闭时释放专用调度线程。
     *
     * @throws Exception 模拟请求、执行或关闭客户端失败
     */
    @Test
    void recordsEmptyShardsAndClosesClient() throws Exception {
        List<String> prefixes = new CopyOnWriteArrayList<>();
        var http = new OkHttpClient.Builder().addInterceptor(chain -> {
            prefixes.add(chain.request().url().queryParameter("prefix"));
            return response(chain.request(), 200, EMPTY);
        });
        try (var pages = pages(http)) {
            var handler = new S3ScanHandler(source, pages);
            handler.execute(task(65_536));
            handler.execute(task(65_536));
            var empty = progress();
            assertTrue(empty.isCompleted());
            assertEquals(1, empty.getPageCount());
            assertEquals(0, empty.getObjectCount());
            assertEquals(0, empty.getByteCount().signum());
            pages.read(new ShardInfo("last", 65_535, 65_536), null);
            assertEquals(List.of("data/000a/", "data/ffff/"), prefixes);
        }
        var executor = http.build().dispatcher().executorService();
        assertTrue(executor.isShutdown());
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
    }

    /**
     * 构造单条响应，SDK 负责读取 XML 和关闭响应体。
     *
     * @param request 经过 MinIO 签名的列表请求
     * @param status 模拟 HTTP 状态码
     * @param xml 模拟服务返回的完整 XML
     * @return 尚未读取的 S3 响应
     */
    static Response response(Request request, int status, String xml) {
        return new Response.Builder()
                .protocol(Protocol.HTTP_1_1)
                .request(request)
                .code(status)
                .message("S3")
                .header("Content-Type", "application/xml")
                .body(ResponseBody.create(xml, MediaType.get("application/xml")))
                .build();
    }

    /**
     * 补跑时生成新的调度批次，但业务盘点编号保持不变。
     *
     * @param count 本次提交的逻辑分片总数
     * @return 编号 10 对应的分片上下文
     */
    private TaskContext task(int count) {
        return new TaskContext(JobExecutionDetail.builder()
                .handler(S3ScanHandler.NAME)
                .executionId(UUID.randomUUID().toString())
                .batchId(UUID.randomUUID().toString())
                .shardIndex(10)
                .shardCount(count)
                .parameters("{\"scanId\":\"day-1\"}")
                .build());
    }

    /**
     * 从持久化结果核对实际累计值，不使用处理器线程中的临时变量。
     *
     * @return 当前场景在数据库中的唯一进度行
     */
    private ScanProgress progress() {
        var db = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
        var rows = db.query(WhereBuild.get(), ScanProgress.class);
        assertEquals(1, rows.size());
        return rows.get(0);
    }

    /**
     * 遇到 503 时重试原页，403 立即失败且不得泄露 SDK 错误或签名。
     * 更换 Worker 后精确续扫第二页，最后一次重复触发不访问 S3。
     *
     * @throws Exception 模拟请求、执行或关闭客户端失败
     */
    @Test
    void resumesAfterFailureAndSkipsCompletedShards() throws Exception {
        var definition = S3ScanHandler.job("day-1", "0 0 2 * * ?");
        assertTrue(definition.isWorkerOnly());
        assertTrue(definition.isDispatch());
        assertEquals(65_536, definition.getShardCount());
        List<HttpUrl> urls = new CopyOnWriteArrayList<>();
        try (var pages = pages(chain -> {
            Request request = chain.request();
            urls.add(request.url());
            return switch (urls.size()) {
                case 1 -> response(request, 503, "<Error><Code>SlowDown</Code><Message>retry</Message></Error>");
                case 2 -> response(request, 200, FIRST);
                default -> response(request, 403, DENIED);
            };
        })) {
            var handler = new S3ScanHandler(source, pages);
            var error = assertThrows(IllegalStateException.class, () -> handler.execute(task(65_536)));
            assertTrue(error.getMessage().contains("HTTP 403"), error.getMessage());
            assertFalse(error.toString().contains("private-response"));
            assertNull(error.getCause());
            assertEquals(3, urls.size());
            assertNull(urls.get(0).queryParameter("continuation-token"));
            assertNull(urls.get(1).queryParameter("continuation-token"));
            assertEquals(TOKEN, urls.get(2).queryParameter("continuation-token"));
            var first = progress();
            assertFalse(first.isCompleted());
            assertEquals(TOKEN, first.getNextToken());
            assertEquals(2, first.getObjectCount());
            assertEquals(10, first.getByteCount().longValueExact());
        }
        try (var replacement = pages(chain -> {
            urls.add(chain.request().url());
            return response(chain.request(), 200, LAST);
        })) {
            var handler = new S3ScanHandler(source, replacement);
            handler.execute(task(65_536));
            handler.execute(task(65_536));
        }
        assertEquals(4, urls.size());
        assertEquals(TOKEN, urls.get(3).queryParameter("continuation-token"));
        for (var url : urls) {
            assertEquals("2", url.queryParameter("list-type"));
            assertEquals("1000", url.queryParameter("max-keys"));
            assertEquals("data/000a/", url.queryParameter("prefix"));
        }
        var last = progress();
        assertEquals(2, last.getPageCount());
        assertEquals(3, last.getObjectCount());
        assertEquals(30, last.getByteCount().longValueExact());
        assertTrue(last.isCompleted());
        assertNull(last.getNextToken());
    }

    /**
     * 检查错误布局在请求前即被拒绝，服务端重复返回同一个令牌也不能导致死循环或重复统计。
     *
     * @throws Exception 客户端释放失败
     */
    @Test
    void rejectsLayoutChangesAndStalledTokens() throws Exception {
        var calls = new AtomicInteger();
        try (var pages = pages(chain -> {
            calls.incrementAndGet();
            return response(chain.request(), 200, FIRST);
        })) {
            var handler = new S3ScanHandler(source, pages);
            assertThrows(IllegalArgumentException.class, () -> handler.execute(task(256)));
            assertEquals(0, calls.get());
            assertThrows(IllegalStateException.class, () -> handler.execute(task(65_536)));
            assertEquals(2, calls.get());
            assertEquals(1, progress().getPageCount());
            assertEquals(2, progress().getObjectCount());
        }
    }

    /**
     * 两个处理器读取同一页后再同时提交。第二个更新必须因版本过期被拒绝，
     * 已提交的结果和结束状态不能被过期快照覆盖。
     *
     * @throws Exception 并发调用或等待工作线程结束失败
     */
    @Test
    void onlyOneWorkerCanCommitTheSameContinuation() throws Exception {
        CountDownLatch fetched = new CountDownLatch(2);
        var calls = new AtomicInteger();
        try (var pages = pages(chain -> {
            int nth = calls.incrementAndGet();
            if (nth <= 2) {
                return response(chain.request(), 200, FIRST);
            }
            fetched.countDown();
            try {
                if (!fetched.await(5, TimeUnit.SECONDS)) {
                    throw new IOException("另一执行没有发起请求");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException(interrupted);
            }
            return response(chain.request(), 200, LAST);
        })) {
            var handler = new S3ScanHandler(source, pages);
            assertThrows(IllegalStateException.class, () -> handler.execute(task(65_536)));
            var pool = Easy4jThreads.newFixedThreadPool(2, "inventory-test-");
            try {
                var success = new AtomicInteger();
                var conflicts = new AtomicInteger();
                for (int i = 0; i < 2; i++) {
                    pool.execute(() -> {
                        try {
                            handler.execute(task(65_536));
                            success.incrementAndGet();
                        } catch (IllegalStateException conflict) {
                            if (conflict.getMessage().contains("分片断点已变化")) {
                                conflicts.incrementAndGet();
                            }
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    });
                }
                pool.shutdown();
                assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
                assertEquals(1, success.get());
                assertEquals(1, conflicts.get());
                assertEquals(3, progress().getObjectCount());
                assertTrue(progress().isCompleted());
            } finally {
                pool.shutdownNow();
            }
        }
    }
}
