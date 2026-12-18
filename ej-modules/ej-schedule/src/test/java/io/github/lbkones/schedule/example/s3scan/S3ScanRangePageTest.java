package io.github.lbkones.schedule.example.s3scan;

import okhttp3.HttpUrl;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.lbkones.schedule.example.s3scan.S3ScanExampleTest.pages;
import static io.github.lbkones.schedule.example.s3scan.S3ScanExampleTest.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 通过真实 MinIO 签名和 XML 解析验证区间分页协议。拦截器在建立连接前返回固定响应，
 * 不访问云服务，不记录签名内容。每个场景独占并关闭客户端。
 */
class S3ScanRangePageTest {
    /**
     * 构造没有续扫令牌的单页列表。每个对象大小固定为 7 字节，便于识别误计入的越界键。
     *
     * @param truncated 桶内是否还有后续对象
     * @param keys 已按 URL 规则转义且可直接放入 XML 的键，按传入顺序返回
     * @return 由真实 SDK 解析的 ListObjectsV2 响应正文
     */
    static String listing(boolean truncated, String... keys) {
        var xml = new StringBuilder("""
                <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
                  <Name>inventory</Name><EncodingType>url</EncodingType>
                """);
        xml.append("<KeyCount>").append(keys.length).append("</KeyCount>")
                .append("<IsTruncated>").append(truncated).append("</IsTruncated>");
        for (String key : keys) {
            xml.append("<Contents><Key>").append(key).append("</Key>")
                    .append("<LastModified>2026-01-01T00:00:00.000Z</LastModified>")
                    .append("<Size>7</Size></Contents>");
        }
        return xml.append("</ListBucketResult>").toString();
    }

    /**
     * 真实签名请求必须把末键放入 StartAfter。百分号、加号、斜线、空格和中文只转义一次，
     * 重试时沿用同一原始键。私用区字符 U+E000 与补充平面字符 U+10000 的 UTF-16 顺序
     * 恰好和 UTF-8 顺序相反，能够发现直接使用 String.compareTo 的错误。
     *
     * @throws Exception 单页读取或释放客户端失败
     */
    @Test
    void resumesAtDecodedKeyAndRetriesTheSameSignedRequest() throws Exception {
        List<HttpUrl> urls = new CopyOnWriteArrayList<>();
        var signed = new AtomicInteger();
        String cursor = "book/%2B+ 中";
        try (var client = pages(chain -> {
            var request = chain.request();
            urls.add(request.url());
            if (request.header("Authorization") != null) {
                signed.incrementAndGet();
            }
            return switch (urls.size()) {
                case 1 -> response(request, 200, listing(true, "%20", "%2B", "book%2F%252B%2B%20%E4%B8%AD"));
                case 2 -> response(request, 503, "<Error><Code>SlowDown</Code><Message>retry</Message></Error>");
                default -> response(request, 200, listing(false, "%EE%80%80", "%F0%90%80%80"));
            };
        })) {
            var first = client.readRange(null, null);
            assertThat(first).isEqualTo(new S3Pages.RangePage(3, 21, cursor, false));
            var second = client.readRange(first.lastKey(), null);
            assertThat(second).isEqualTo(new S3Pages.RangePage(2, 14, Character.toString(0x10000), true));
        }
        assertThat(urls).hasSize(3);
        assertThat(signed.get()).isEqualTo(3);
        assertThat(urls.get(0).queryParameter("start-after")).isNull();
        assertThat(urls.get(1).queryParameter("start-after")).isEqualTo(cursor);
        assertThat(urls.get(2).queryParameter("start-after")).isEqualTo(cursor);
        for (var url : urls) {
            assertThat(url.queryParameter("list-type")).isEqualTo("2");
            assertThat(url.queryParameter("max-keys")).isEqualTo("1000");
            assertThat(url.queryParameter("encoding-type")).isEqualTo("url");
            assertThat(url.queryParameter("prefix")).isNullOrEmpty();
            assertThat(url.queryParameter("delimiter")).isNullOrEmpty();
            assertThat(url.queryParameter("continuation-token")).isNull();
        }
    }

    /**
     * 验证上界恰好出现在页尾、落在两个键之间、首键就越界，以及整页为空的情况。
     * 即便桶还有后续页，抵达上界后也不能继续列举，更不能把下一片的键写入当前断点。
     *
     * @throws Exception 单页读取或释放客户端失败
     */
    @Test
    void stopsAtInclusiveBoundaryAndKeepsOnlyOwnedKeys() throws Exception {
        var calls = new AtomicInteger();
        try (var client = pages(chain -> {
            String xml = switch (calls.incrementAndGet()) {
                case 1 -> listing(true, "b", "d");
                case 2 -> listing(true, "b", "d", "f");
                case 3 -> listing(true, "e");
                default -> listing(false);
            };
            return response(chain.request(), 200, xml);
        })) {
            assertThat(client.readRange("a", "d")).isEqualTo(new S3Pages.RangePage(2, 14, "d", true));
            assertThat(client.readRange(null, "c")).isEqualTo(new S3Pages.RangePage(1, 7, "b", true));
            assertThat(client.readRange("b", "c")).isEqualTo(new S3Pages.RangePage(0, 0, "b", true));
            assertThat(client.readRange("z", null)).isEqualTo(new S3Pages.RangePage(0, 0, "z", true));
            assertThat(client.readRange(null, null)).isEqualTo(new S3Pages.RangePage(0, 0, null, true));
            assertThat(client.readRange("a", "a")).isEqualTo(new S3Pages.RangePage(0, 0, "a", true));
            assertThatThrownBy(() -> client.readRange("z", "a")).isInstanceOf(IllegalArgumentException.class);
            assertThat(calls.get()).isEqualTo(5);
        }
    }

    /**
     * 空白键可以单独作为断点。兼容未声明 URL 编码的响应，保留原始加号和百分号。
     *
     * @throws Exception 单页读取或释放客户端失败
     */
    @Test
    void preservesWhitespaceAndRawUnencodedKeys() throws Exception {
        List<HttpUrl> urls = new CopyOnWriteArrayList<>();
        try (var client = pages(chain -> {
            urls.add(chain.request().url());
            String xml = urls.size() == 1 ? listing(true, "%20")
                    : listing(false, "+%20").replace("<EncodingType>url</EncodingType>", "");
            return response(chain.request(), 200, xml);
        })) {
            var first = client.readRange(null, null);
            assertThat(first).isEqualTo(new S3Pages.RangePage(1, 7, " ", false));
            var second = client.readRange(first.lastKey(), null);
            assertThat(second).isEqualTo(new S3Pages.RangePage(1, 7, "+%20", true));
            assertThat(urls.get(1).queryParameter("start-after")).isEqualTo(" ");
        }
    }

    /**
     * 服务器忽略排他下界、返回重复键或乱序键、截断页没有对象以及编码错误时，
     * 不提交任何统计，也不重试这些确定的协议错误。
     *
     * @throws Exception 释放客户端失败
     */
    @Test
    void rejectsUnorderedKeysAndPagesWithoutProgress() throws Exception {
        var invalid = List.of(
                listing(true, "a"),
                listing(false, "%20"),
                listing(false, "b", "b"),
                listing(true, "c", "b"),
                listing(false, "%F0%90%80%80", "%EE%80%80"),
                listing(true),
                listing(false, "bad%ZZ"),
                listing(false, "b").replace("<KeyCount>1", "<KeyCount>2"),
                listing(false, "b").replace("<Size>7", "<Size>-1"));
        var calls = new AtomicInteger();
        try (var client = pages(chain -> response(chain.request(), 200, invalid.get(calls.getAndIncrement())))) {
            for (int index = 0; index < invalid.size(); index++) {
                assertThatThrownBy(() -> client.readRange("a", null))
                        .as("无效列表 %d", index)
                        .isInstanceOf(IllegalStateException.class);
                assertThat(calls.get()).isEqualTo(index + 1);
            }
        }
    }

    /**
     * 规划端只用端点、区域和桶即可计算与 Worker 一致的摘要，应与带根目录的前缀模式隔离。
     *
     * @throws Exception 释放客户端失败
     */
    @Test
    void identifiesTheBucketIndependentlyOfTheConfiguredRoot() throws Exception {
        String endpoint = "https://127.0.0.1";
        String expected = S3RangePlan.sourceId(endpoint, "us-east-1", "inventory");
        try (var client = pages(chain -> response(chain.request(), 200, listing(false)))) {
            assertThat(client.rangeSourceId()).isEqualTo(expected).isNotEqualTo(client.sourceId());
        }
        assertThat(S3RangePlan.sourceId("https://127.0.0.2", "us-east-1", "inventory")).isNotEqualTo(expected);
        assertThat(S3RangePlan.sourceId(endpoint, "us-east-2", "inventory")).isNotEqualTo(expected);
        assertThat(S3RangePlan.sourceId(endpoint, "us-east-1", "archive")).isNotEqualTo(expected);
    }
}
