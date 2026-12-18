package io.github.lbkones.schedule.example.s3scan;

import io.github.lbkones.schedule.ShardInfo;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import io.minio.ListObjectsV2Response;
import io.minio.MinioAsyncClient;
import io.minio.credentials.AwsEnvironmentProvider;
import io.minio.credentials.Provider;
import io.minio.errors.ErrorResponseException;
import io.minio.errors.ServerException;
import io.minio.messages.Item;
import io.minio.messages.ListBucketResultV2;
import okhttp3.Dispatcher;
import okhttp3.OkHttpClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 一个 Worker 共享一个只用于盘点的 MinIO 客户端和限速器。
 * 使用 8.6.0 的受保护单页入口，前缀分片按服务端令牌续扫，任意键区间按末键续扫。
 * 两种模式共用请求并发和速率配额，只有调用方持久化本页后才能进入下一页。
 * Spring 销毁此单例时调用继承的 close，释放 OkHttp 调度器及连接池。
 */
@Component
public final class S3Pages extends MinioAsyncClient {
    private static final int PAGE_SIZE = 1_000;
    private static final int MAX_ATTEMPTS = 4;
    private static final int MAX_REQUESTS = 8;
    private static final int WAIT_SECONDS = 35;

    private final String region;
    private final String bucket;
    private final String root;
    private final String sourceId;
    private final String rangeSourceId;
    private final Semaphore slots = new Semaphore(MAX_REQUESTS, true);
    private final ReentrantLock rateLock = new ReentrantLock(true);
    private final long spacingNanos;
    private long nextStart = SystemClock.nanoTime();

    /**
     * 构造 Worker 的扫描客户端。凭据仅在本机通过环境变量提供，不能从任务参数读取。
     *
     * @param endpoint 固定的 HTTPS 对象存储服务地址，不含访问凭据
     * @param region 桶所在区域，显式指定以免额外发起区域查询
     * @param bucket 盘点目标桶
     * @param root 四位哈希之前的原始键前缀，允许空串，末尾分隔符由应用提供
     * @param requestsPerSecond 当前 Worker 每秒允许发起的列表请求数，包含重试
     * @throws IllegalArgumentException 地址、区域、桶或速率无效
     */
    @Autowired
    public S3Pages(@Value("${inventory.endpoint}") String endpoint,
                   @Value("${inventory.region}") String region,
                   @Value("${inventory.bucket}") String bucket,
                   @Value("${inventory.root:}") String root,
                   @Value("${inventory.requests-per-second:50}") int requestsPerSecond) {
        this(endpoint, region, bucket, root, requestsPerSecond,
                new AwsEnvironmentProvider(), new OkHttpClient.Builder());
    }

    /**
     * 允许离线测试在传输层注入本地响应，签名、查询参数和 XML 解析仍走 SDK。
     *
     * @param endpoint 固定的 HTTPS 端点
     * @param region 非空区域
     * @param bucket 非空桶名
     * @param root 不含分片编号的原始前缀
     * @param requestsPerSecond 正整数请求速率
     * @param credentials 本机凭据提供者
     * @param http 由本客户端独占的 HTTP 客户端构建器
     * @throws IllegalArgumentException 客户端配置无效
     */
    S3Pages(String endpoint, String region, String bucket, String root, int requestsPerSecond,
            Provider credentials, OkHttpClient.Builder http) {
        super(client(endpoint, region, credentials, http));
        if (StrUtil.isBlank(bucket) || requestsPerSecond <= 0) {
            throw new IllegalArgumentException("必须指定桶名及正数请求速率");
        }
        this.region = region;
        this.bucket = bucket;
        this.root = root;
        this.sourceId = DigestUtil.sha256Hex(String.join("\n", endpoint, region, bucket, root));
        this.rangeSourceId = S3RangePlan.sourceId(endpoint, region, bucket);
        this.spacingNanos = (TimeUnit.SECONDS.toNanos(1) + requestsPerSecond - 1) / requestsPerSecond;
    }

    /**
     * 自行限制连接及整次请求耗时，禁用 HTTP 自动重试，统一在单页请求处重试和限流。
     * SDK 持有底层客户端的关闭责任，复制构造后由当前 S3Pages 独占。
     *
     * @param endpoint 仅允许直接配置 HTTPS 服务地址
     * @param region 存储区域
     * @param credentials 环境提供的凭据
     * @param http 设置传输参数的构建器
     * @return 供复制构造使用的已配置 SDK 客户端
     * @throws IllegalArgumentException 配置中包含非法地址或缺少区域
     */
    private static MinioAsyncClient client(String endpoint, String region,
                                           Provider credentials, OkHttpClient.Builder http) {
        if (!endpoint.startsWith("https://") || endpoint.contains("@") || endpoint.contains("?")
                || endpoint.contains("#") || StrUtil.isBlank(region)) {
            throw new IllegalArgumentException("请使用不含凭据的 HTTPS 端点并指定区域");
        }
        var dispatcher = new Dispatcher(Easy4jThreads.newFixedThreadPool(MAX_REQUESTS, "s3-list-"));
        dispatcher.setMaxRequests(MAX_REQUESTS);
        dispatcher.setMaxRequestsPerHost(MAX_REQUESTS);
        var transport = http.dispatcher(dispatcher)
                .connectTimeout(5, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .build();
        return MinioAsyncClient.builder()
                .endpoint(endpoint)
                .region(region)
                .credentialsProvider(credentials)
                .httpClient(transport, true)
                .build();
    }

    /**
     * 返回不包含凭据的存储范围摘要，作为共享进度表的联合主键之一。
     *
     * @return 当前应用的数据源标识
     */
    String sourceId() {
        return sourceId;
    }

    /**
     * 返回当前客户端的整桶范围标识，用于执行前核对扫描计划与实际连接目标。
     *
     * @return 不含根目录或凭据的范围摘要
     */
    String rangeSourceId() {
        return rangeSourceId;
    }

    /**
     * 每个分片只请求属于自己的前缀，包含所有子目录。服务端令牌按原值传递，不按键名解码。
     *
     * @param shard 已经确认与对象键布局匹配的分片快照
     * @param token 上一页提交的原始令牌，首页传空
     * @return 一页的累计增量和后续令牌，不持有 SDK 对象列表
     * @throws InterruptedException 在限速、等待响应或退避时收到中断
     * @throws IllegalStateException 不可重试的请求错误、重试耗尽或服务端分页异常
     */
    Page read(ShardInfo shard, String token) throws InterruptedException {
        String prefix = root + shard.hexPrefix() + "/";
        var result = requestPage(prefix, token, null);
        String next = result.isTruncated() ? result.nextContinuationToken() : null;
        if (result.isTruncated() && (StrUtil.isBlank(next) || next.equals(token))) {
            throw new IllegalStateException("截断的列表没有有效的下一页令牌");
        }
        long bytes = 0;
        for (var item : result.contents()) {
            if (!objectKey(item, result.encodingType()).startsWith(prefix)) {
                throw new IllegalStateException("列表返回了其他分片的对象");
            }
            bytes = Math.addExact(bytes, item.size());
        }
        return new Page(result.keyCount(), bytes, next);
    }

    /**
     * 在按 UTF-8 无符号字节序列举对象的桶中读取左开右闭区间的一页。
     * 请求不限制前缀，不按目录分组。每次从调用方已提交的末键继续，不依赖服务端令牌。
     *
     * @param startAfter 原始排他下界或已提交的末键，null 表示从桶首开始
     * @param upperInclusive 原始包含上界，null 表示一直扫描到桶尾
     * @return 本区间内的统计、实际末键和完成状态，空页末键保持原下界
     * @throws IllegalArgumentException 下界大于上界
     * @throws InterruptedException 在限速、等待响应或退避时收到中断
     * @throws IllegalStateException 请求失败、返回键未严格递增或截断页无进展
     */
    RangePage readRange(String startAfter, String upperInclusive) throws InterruptedException {
        if (startAfter != null && upperInclusive != null) {
            int order = S3KeyOrder.compare(startAfter, upperInclusive);
            if (order > 0) {
                throw new IllegalArgumentException("对象键区间下界不能大于上界");
            }
            if (order == 0) {
                return new RangePage(0, 0, startAfter, true);
            }
        }
        var result = requestPage(null, null, startAfter);
        if (result.isTruncated() && result.keyCount() == 0) {
            throw new IllegalStateException("截断的列表缺少可推进断点的对象键");
        }
        int objects = 0;
        long bytes = 0;
        String previous = startAfter;
        String lastKey = startAfter;
        boolean completed = !result.isTruncated();
        for (var item : result.contents()) {
            String key = objectKey(item, result.encodingType());
            if (previous != null && S3KeyOrder.compare(previous, key) >= 0) {
                throw new IllegalStateException("对象键没有按 S3 字节序严格递增");
            }
            previous = key;
            /*
             * 服务端没有上界参数。抵达上界即完成本片，越界键只参与本页顺序校验，
             * 不能记入本片的统计或断点。首次返回即越界也是已完成的空区间。
             */
            if (upperInclusive != null) {
                int order = S3KeyOrder.compare(key, upperInclusive);
                if (order >= 0) {
                    completed = true;
                }
                if (order > 0) {
                    continue;
                }
            }
            objects++;
            bytes = Math.addExact(bytes, item.size());
            lastKey = key;
        }
        return new RangePage(objects, bytes, lastKey, completed);
    }

    /**
     * 仅按响应声明解码一次。空白是合法键名，既不能裁剪，也不能当作空的分页游标。
     *
     * @param item 本次请求返回的对象元数据
     * @param encoding 列表声明的编码，未声明时原样读取
     * @return 未做规范化的对象键，可直接交给 SDK 作为下一次 StartAfter
     * @throws IllegalStateException 键缺失、百分号编码错误或对象大小非法
     */
    private static String objectKey(Item item, String encoding) {
        item.setEncodingType(encoding);
        String key;
        try {
            key = item.objectName();
        } catch (IllegalArgumentException malformed) {
            throw new IllegalStateException("列表返回了无效的对象键编码");
        }
        if (StrUtil.isEmpty(key) || item.size() < 0) {
            throw new IllegalStateException("列表缺少对象键或返回了无效的对象大小");
        }
        return key;
    }

    /**
     * 单页失败时沿用原始分页参数，短暂故障使用带抖动的指数退避。
     * SDK 异常可能包含签名请求头或原始响应，禁止把原异常直接送入任务日志及远程回调。
     *
     * @param prefix 完整目录前缀，区间模式传 null
     * @param token 前缀模式的续扫令牌，首页及区间模式传 null
     * @param startAfter 区间模式的排他下界，从桶首开始或前缀模式传 null
     * @return 已校验条数、编码和目录分组的一页列表
     * @throws InterruptedException 在限速、等待响应或退避时收到中断
     * @throws IllegalStateException 请求失败、重试耗尽或列表格式不符合约定
     */
    private ListBucketResultV2 requestPage(String prefix, String token, String startAfter) throws InterruptedException {
        for (int attempt = 1; ; attempt++) {
            ListBucketResultV2 result;
            try {
                result = fetch(prefix, token, startAfter);
            } catch (InterruptedException interrupted) {
                throw interrupted;
            } catch (Exception failure) {
                Throwable cause = failure instanceof ExecutionException ? failure.getCause() : failure;
                int status = 0;
                if (cause instanceof ErrorResponseException error && error.response() != null) {
                    status = error.response().code();
                } else if (cause instanceof ServerException server) {
                    status = server.statusCode();
                }
                boolean transientFailure = status == 429 || status >= 500 || cause instanceof TimeoutException
                        || (cause instanceof IOException && !(cause instanceof SSLException));
                if (!transientFailure || attempt >= MAX_ATTEMPTS) {
                    throw new IllegalStateException("ListObjectsV2 失败，尝试次数=" + attempt
                            + (status > 0 ? "，HTTP " + status : "，请检查存储连接及配置"));
                }
                int delay = 200 << (attempt - 1);
                Thread.sleep(RandomUtil.randomInt(delay, delay * 2));
                continue;
            }

            var contents = result.contents();
            if (contents.size() > PAGE_SIZE || result.keyCount() != contents.size()
                    || !result.commonPrefixes().isEmpty()) {
                throw new IllegalStateException("对象列表条数或分组不符合分页约定");
            }
            if (!StrUtil.isEmpty(result.encodingType()) && !"url".equals(result.encodingType())) {
                throw new IllegalStateException("对象列表使用了不支持的编码");
            }
            return result;
        }
    }

    /**
     * 在提交给 OkHttp 前限时取得请求名额，防止大量 Worker 任务在调度器中积压。
     * 等待结果有独立的超时，覆盖调度、传输和 XML 解析。
     *
     * @param prefix 此次请求限定的完整对象键前缀，区间模式传 null
     * @param token 续扫令牌，首页及区间模式传 null
     * @param startAfter 区间模式的排他下界，从桶首开始或前缀模式传 null
     * @return 经 SDK 解析的一页对象元数据
     * @throws InterruptedException 等待配额或结果时被中断
     * @throws TimeoutException 请求名额或结果等待超时
     * @throws Exception SDK 发起请求或解析响应失败，由上层统一脱敏
     */
    private ListBucketResultV2 fetch(String prefix, String token, String startAfter) throws Exception {
        if (!slots.tryAcquire(WAIT_SECONDS, TimeUnit.SECONDS)) {
            throw new TimeoutException();
        }
        CompletableFuture<ListObjectsV2Response> request;
        try {
            acquire();
            /*
             * 8.6.0 的第 5 个参数是 StartAfter，第 7、8 个依次是前缀和续扫令牌。
             * 传入原始键，由 SDK 统一转义并签名。空的 delimiter 和 prefix 不限制整桶列举。
             */
            request = listObjectsV2Async(bucket, region, null, "url", startAfter, PAGE_SIZE,
                    prefix, token, false, false, null, null);
        } catch (Exception | Error failure) {
            slots.release();
            throw failure;
        }
        /*
         * 8.6.0 在解析阶段关闭响应体，直接取消 SDK 的 Future 可能跳过关闭逻辑。
         * 超时或中断只取消本次结果接收。底层传输由 OkHttp 强制限时，
         * 实际请求结束后再归还名额，避免重试绕过并发上限。
         */
        request.whenComplete((response, failure) -> slots.release());
        var pending = request.thenApply(ListObjectsV2Response::result);
        try {
            return pending.get(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException | TimeoutException stopped) {
            pending.cancel(false);
            throw stopped;
        }
    }

    /**
     * 所有分片及重试共用一把公平锁，仅串行分配请求起点，网络传输和数据库提交均不持锁。
     *
     * @throws InterruptedException 等待本机请求配额时被中断
     */
    private void acquire() throws InterruptedException {
        rateLock.lockInterruptibly();
        try {
            long remaining = nextStart - SystemClock.nanoTime();
            if (remaining > 0) {
                TimeUnit.NANOSECONDS.sleep(remaining);
            }
            nextStart = SystemClock.nanoTime() + spacingNanos;
        } finally {
            rateLock.unlock();
        }
    }

    /**
     * 一页对象的统计增量，在工作线程内使用，提交后即可释放。
     *
     * @param objects 本页对象个数，包含零字节对象
     * @param bytes 本页对象总字节数
     * @param nextToken 下一页的原始令牌，末页为空
     */
    record Page(int objects, long bytes, String nextToken) {
    }

    /**
     * 一页内属于当前键区间的统计，供调用方与扫描断点一并提交。
     *
     * @param objects 本区间内的对象数，不含越界对象
     * @param bytes 本区间内对象的总字节数
     * @param lastKey 实际归属本片的最后一个原始键，空页返回原下界，可为 null
     * @param completed 已抵达区间上界或桶尾时为 true
     */
    record RangePage(int objects, long bytes, String lastKey, boolean completed) {
    }
}
