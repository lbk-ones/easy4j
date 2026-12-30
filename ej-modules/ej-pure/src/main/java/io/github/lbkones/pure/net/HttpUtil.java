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
package io.github.lbkones.pure.net;

import io.github.lbkones.pure.collection.ListTs;

import io.github.lbkones.pure.io.MimeType;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * 提供 HTTP 客户端请求、参数编解码及上传下载工具。
 * 同步 GET 和 POST 快捷方法使用 JDK HTTP/1.1 持久连接。可配置请求共享 JDK HttpClient 的连接池。
 * 两种方式均使用 JDK 的 TLS 信任链和主机名校验。Request 由单个调用方配置，响应可独立使用。
 */
public final class HttpUtil {

    private static final int DEFAULT_TIMEOUT_MS = 30_000;
    private static final String CONTENT_TYPE = "Content-Type";
    private static final String FORM_TYPE = "application/x-www-form-urlencoded";
    private static final Pattern CHARSET_PARAMETER = Pattern.compile(
            "(?i)(?:^|;)\\s*charset\\s*=\\s*(?:\"([^\"]+)\"|'([^']+)'|([^;\\s]+))");

    /**
     * 静态工具类，默认客户端由内部按需初始化。
     */
    private HttpUtil() {
    }

    /**
     * 判断文本是否表示使用 HTTP 协议且具有主机名的绝对地址。
     *
     * @param url 地址文本，可为空
     * @return 合法的 HTTP 地址时返回 true
     */
    public static boolean isHttp(String url) {
        return hasScheme(url, "http");
    }

    /**
     * 判断文本是否表示使用 HTTPS 协议且具有主机名的绝对地址。
     *
     * @param url 地址文本，可为空
     * @return 合法的 HTTPS 地址时返回 true
     */
    public static boolean isHttps(String url) {
        return hasScheme(url, "https");
    }

    /**
     * 创建带默认超时的请求配置，HTTP 方法既可为常用动词，也可为合法的扩展动词。
     *
     * @param method 非空 HTTP 方法名称
     * @param url    非空 HTTP 或 HTTPS 绝对地址
     * @return 可继续配置请求头、参数及请求体的请求
     */
    public static Request createRequest(String method, String url) {
        return new Request(method, URI.create(url));
    }

    /**
     * 创建 GET 请求。
     *
     * @param url 非空 HTTP 或 HTTPS 地址
     * @return 可配置的请求
     */
    public static Request createGet(String url) {
        return createRequest("GET", url);
    }

    /**
     * 创建 POST 请求。
     *
     * @param url 非空 HTTP 或 HTTPS 地址
     * @return 可配置的请求
     */
    public static Request createPost(String url) {
        return createRequest("POST", url);
    }

    /**
     * 以 GET 读取文本响应，按声明的字符集解码，未声明时使用 UTF-8。
     *
     * @param url 非空 HTTP 或 HTTPS 地址
     * @return 响应正文，服务端错误状态也可以返回正文
     */
    public static String get(String url) {
        return readText(URI.create(url), null, null, null, DEFAULT_TIMEOUT_MS);
    }

    /**
     * 在指定超时约束下以 GET 读取文本响应。
     *
     * @param url       非空 HTTP 或 HTTPS 地址
     * @param timeoutMs 建连和单次读取各自的超时毫秒数，必须大于零
     * @return 响应正文
     */
    public static String get(String url, int timeoutMs) {
        return readText(URI.create(url), null, null, null, timeoutMs);
    }

    /**
     * 附加查询参数后以 GET 读取文本响应。
     *
     * @param url    非空 HTTP 或 HTTPS 地址
     * @param params 可为空的查询参数，数组及可迭代值生成同名的多个参数
     * @return 响应正文
     */
    public static String get(String url, Map<String, ?> params) {
        URI target = appendQuery(URI.create(url), toParams(params));
        return readText(target, null, null, null, DEFAULT_TIMEOUT_MS);
    }

    /**
     * 以 GET 读取文本响应，并使用调用方指定的字符集。
     *
     * @param url     非空 HTTP 或 HTTPS 地址
     * @param charset 响应字符集，为空时自动识别
     * @return 解码后的响应正文
     */
    public static String get(String url, Charset charset) {
        return readText(URI.create(url), null, null, charset, DEFAULT_TIMEOUT_MS);
    }

    /**
     * 以 POST 提交文本。默认从内容推断 JSON、XML 或普通文本类型。
     *
     * @param url  非空 HTTP 或 HTTPS 地址
     * @param body 请求正文，为空时发送空正文
     * @return 响应正文
     */
    public static String post(String url, String body) {
        return post(url, body, DEFAULT_TIMEOUT_MS);
    }

    /**
     * 在指定超时约束下以 POST 提交文本。
     *
     * @param url       非空 HTTP 或 HTTPS 地址
     * @param body      请求正文，为空时发送空正文
     * @param timeoutMs 建连和单次读取各自的超时毫秒数，必须大于零
     * @return 响应正文
     */
    public static String post(String url, String body, int timeoutMs) {
        byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        String contentType = getContentTypeByRequestBody(body) + "; charset=UTF-8";
        return readText(URI.create(url), bytes, contentType, null, timeoutMs);
    }

    /**
     * 以 POST 提交 URL 编码表单。
     *
     * @param url  非空 HTTP 或 HTTPS 地址
     * @param form 可为空的表单参数，数组及可迭代值生成同名的多个参数
     * @return 响应正文
     */
    public static String post(String url, Map<String, ?> form) {
        byte[] bytes = encodeParams(form, StandardCharsets.UTF_8, true).getBytes(StandardCharsets.UTF_8);
        return readText(URI.create(url), bytes, FORM_TYPE + "; charset=UTF-8", null, DEFAULT_TIMEOUT_MS);
    }

    /**
     * 以 GET 下载字节内容，遇到非成功状态时抛出异常。
     *
     * @param url 非空 HTTP 或 HTTPS 地址
     * @return 从响应中读取的字节
     */
    public static byte[] downloadBytes(String url) {
        Response response = createGet(url).setFollowRedirects(true).execute();
        requireSuccess(response.getStatus());
        return response.bodyBytes();
    }

    /**
     * 流式下载文件，完整读取后替换目标路径。下载失败时保留原目标文件。
     *
     * @param url         非空 HTTP 或 HTTPS 地址
     * @param destination 非空目标文件，父目录必须存在
     * @return 向目标文件写入的字节数
     * @throws UncheckedIOException 网络请求或文件操作失败时抛出
     */
    public static long downloadFile(String url, Path destination) {
        return createGet(url).setFollowRedirects(true).downloadFile(destination);
    }

    /**
     * 将参数编码为 UTF-8 查询字符串。
     *
     * @param params 参数映射，可为空，参数名须非空引用
     * @return 不含问号的查询字符串，空参数返回空字符串
     */
    public static String toParams(Map<String, ?> params) {
        return toParams(params, StandardCharsets.UTF_8);
    }

    /**
     * 将参数编码为查询字符串，空格编码为百分号形式。
     *
     * @param params  参数映射，可为空，数组与可迭代值按遍历顺序展开
     * @param charset 编码字符集，不能为空
     * @return 不含问号的查询字符串
     */
    public static String toParams(Map<String, ?> params, Charset charset) {
        return encodeParams(params, Objects.requireNonNull(charset, "参数字符集"), false);
    }

    /**
     * 解码查询字符串或表单参数，保留同名参数的顺序。
     *
     * @param params  参数文本，可带前导问号，可为空
     * @param charset 解码字符集，不能为空
     * @return 可修改的参数映射，重复参数保存在同一个值列表中
     * @throws IllegalArgumentException 百分号转义不完整或不合法时抛出
     */
    public static Map<String, List<String>> decodeParams(String params, Charset charset) {
        Objects.requireNonNull(charset, "参数字符集");
        Map<String, List<String>> decoded = new LinkedHashMap<>();
        if (params == null || params.isEmpty()) {
            return decoded;
        }
        int start = params.charAt(0) == '?' ? 1 : 0;
        int fragment = params.indexOf('#', start);
        String query = fragment < 0 ? params.substring(start) : params.substring(start, fragment);
        for (String part : query.split("&")) {
            if (part.isEmpty()) {
                continue;
            }
            int separator = part.indexOf('=');
            String key = URLDecoder.decode(separator < 0 ? part : part.substring(0, separator), charset);
            String value = separator < 0 ? "" : URLDecoder.decode(part.substring(separator + 1), charset);
            decoded.computeIfAbsent(key, unused -> new ArrayList<>()).add(value);
        }
        return decoded;
    }

    /**
     * 解码参数并为每个名称保留第一个值。
     *
     * @param params  参数文本，可带前导问号，可为空
     * @param charset 解码字符集，不能为空
     * @return 保留参数名称出现顺序的可修改映射
     */
    public static Map<String, String> decodeParamMap(String params, Charset charset) {
        Map<String, String> result = new LinkedHashMap<>();
        decodeParams(params, charset).forEach((name, values) -> result.put(name, values.get(0)));
        return result;
    }

    /**
     * 从 Content-Type 参数中提取响应声明的字符集名称。
     *
     * @param contentType Content-Type 响应头，可为空
     * @return 字符集名称，未声明时返回 null
     */
    public static String getCharset(String contentType) {
        if (contentType == null) {
            return null;
        }
        Matcher matcher = CHARSET_PARAMETER.matcher(contentType);
        if (!matcher.find()) {
            return null;
        }
        for (int group = 1; group <= 3; group++) {
            if (matcher.group(group) != null) {
                return matcher.group(group).trim();
            }
        }
        return null;
    }

    /**
     * 按文件名推断 MIME 类型。
     *
     * @param filePath 文件路径或文件名，可为空
     * @return 基础 MIME 类型，无法识别时使用 application/octet-stream
     */
    public static String getMimeType(String filePath) {
        return getMimeType(filePath, MimeType.APPLICATION_OCTET_STREAM.getBaseMimeType());
    }

    /**
     * 按文件名推断 MIME 类型，无法识别时使用指定默认值。
     *
     * @param filePath     文件路径或文件名，可为空
     * @param defaultValue 无法识别时的返回值，可为空
     * @return 基础 MIME 类型或指定默认值
     */
    public static String getMimeType(String filePath, String defaultValue) {
        MimeType mimeType = MimeType.fromFileName(filePath, null);
        return mimeType == null ? defaultValue : mimeType.getBaseMimeType();
    }

    /**
     * 生成 HTTP Basic Authentication 请求头的值。
     *
     * @param username 非空用户名，不能含冒号
     * @param password 非空密码
     * @param charset  编码字符集，不能为空
     * @return 带有 Basic 前缀的授权值
     */
    public static String buildBasicAuth(String username, String password, Charset charset) {
        Objects.requireNonNull(username, "用户名");
        Objects.requireNonNull(password, "密码");
        if (username.indexOf(':') >= 0) {
            throw new IllegalArgumentException("Basic Auth 用户名不能包含冒号");
        }
        return "Basic " + Base64.getEncoder().encodeToString(
                (username + ":" + password).getBytes(Objects.requireNonNull(charset, "认证字符集")));
    }

    /**
     * 从文本中尝试识别适用的请求内容类型。
     *
     * @param body 文本请求体，可为空
     * @return JSON、XML 或普通文本的 MIME 类型
     */
    public static String getContentTypeByRequestBody(String body) {
        String content = body == null ? "" : body.stripLeading();
        if (content.startsWith("{") || content.startsWith("[")) {
            return "application/json";
        }
        return content.startsWith("<") ? "application/xml" : "text/plain";
    }

    /**
     * 使用 JDK 的阻塞式 HTTP 连接执行简单的 GET 或 POST，并在当前线程读取完整文本响应。
     *
     * @param uri             HTTP 或 HTTPS 地址，不能携带用户信息
     * @param body            POST 请求体，传入 null 时执行 GET
     * @param contentType     POST 请求的内容类型，GET 时可为空
     * @param responseCharset 响应字符集，可为空，按响应头解码并默认使用 UTF-8
     * @param timeoutMs       建连和单次读取各自的超时毫秒数，必须大于零
     * @return 响应正文，包含服务端返回的错误正文
     * @throws UncheckedIOException 建连、传输或解码失败时抛出
     */
    private static String readText(URI uri, byte[] body, String contentType, Charset responseCharset, int timeoutMs) {
        requireHttpAddress(uri);
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("请求超时必须大于 0");
        }
        HttpURLConnection connection = null;
        boolean consumed = false;
        try {
            connection = (HttpURLConnection) new URL(uri.toASCIIString()).openConnection();
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setInstanceFollowRedirects(false);
            if (body != null) {
                connection.setRequestMethod("POST");
                connection.setRequestProperty(CONTENT_TYPE, contentType);
                connection.setDoOutput(true);
                /*
                 * 简单入口的正文已在内存中。维持 JDK 的缓冲发送方式，避免小正文因请求头和正文分批发送而等待 TCP 回执。
                 */
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }
            int status = connection.getResponseCode();
            if (status < 100) {
                throw new IOException("服务器未返回有效的 HTTP 状态码");
            }
            try (InputStream input = status >= 400 ? connection.getErrorStream() : connection.getInputStream()) {
                byte[] content = input == null ? new byte[0] : input.readAllBytes();
                if (status != 204 && status != 304 && connection.getHeaderField("Transfer-Encoding") == null
                        && connection.getContentLengthLong() > content.length) {
                    throw new IOException("服务器提前终止了 HTTP 响应");
                }
                consumed = input != null;
                return new String(
                        decodeResponseBody(content, connection.getContentEncoding()),
                        responseCharset == null
                                ? responseCharset(connection.getHeaderField(CONTENT_TYPE), StandardCharsets.UTF_8)
                                : responseCharset);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("HTTP 请求失败", failure);
        } finally {
            /*
             * 完整读取后由 JDK 将持久连接归还连接池。读取失败时主动关闭当前连接。
             */
            if (connection != null && !consumed) {
                connection.disconnect();
            }
        }
    }

    /**
     * 校验两种请求入口共用的地址约束。
     *
     * @param uri 待校验的绝对地址
     * @throws IllegalArgumentException 地址缺少 HTTP 协议或主机名，或携带用户信息时抛出
     */
    private static void requireHttpAddress(URI uri) {
        String scheme = uri.getScheme();
        if (uri.getHost() == null || uri.getUserInfo() != null
                || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("需要含主机名的 HTTP 或 HTTPS 地址，使用请求头配置认证");
        }
    }

    /**
     * 选择响应声明的字符集，缺失或无法识别时采用请求的默认值。
     *
     * @param contentType 响应的 Content-Type，可为空
     * @param fallback    非空默认字符集
     * @return 用于解码响应字节的字符集
     */
    private static Charset responseCharset(String contentType, Charset fallback) {
        String declared = getCharset(contentType);
        if (declared != null) {
            try {
                return Charset.forName(declared);
            } catch (IllegalArgumentException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    /**
     * 将已缓冲的响应正文按内容编码解压，空正文保持原样。
     *
     * @param content  已缓冲的响应字节
     * @param encoding 响应声明的内容编码，可为空
     * @return 解压后的字节，未压缩时返回原数组
     * @throws IOException 正文无法解压时抛出
     */
    private static byte[] decodeResponseBody(byte[] content, String encoding) throws IOException {
        if (content.length == 0 || encoding == null || encoding.isBlank() || encoding.equalsIgnoreCase("identity")) {
            return content;
        }
        try (InputStream decoded = decodeBody(new ByteArrayInputStream(content), encoding)) {
            return decoded.readAllBytes();
        }
    }

    /**
     * 校验文本的绝对地址及协议，不对服务器发起请求。
     *
     * @param url    待判断文本，可为空
     * @param scheme 期望协议名称
     * @return 地址和协议均匹配时返回 true
     */
    private static boolean hasScheme(String url, String scheme) {
        if (url == null) {
            return false;
        }
        try {
            URI uri = URI.create(url);
            return scheme.equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    /**
     * 按查询字符串或表单的转义规则编码参数。
     *
     * @param params  参数映射，可为空
     * @param charset 字符集，不能为空
     * @param form    是否用加号编码空格
     * @return 参数编码，不含前导问号
     */
    private static String encodeParams(Map<String, ?> params, Charset charset, boolean form) {
        if (ListTs.isEmpty(params)) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        params.forEach((name, value) -> {
            String encodedName = encodeComponent(Objects.requireNonNull(name, "参数名"), charset, form);
            forEachParameterValue(value, item -> appendParam(result, encodedName, item, charset, form));
        });
        return result.toString();
    }

    /**
     * 展开数组和可迭代参数，单值及空引用各产生一项参数。
     *
     * @param value    原始参数值
     * @param consumer 接收展开值的操作
     */
    private static void forEachParameterValue(Object value, Consumer<Object> consumer) {
        if (value instanceof Iterable<?> || value != null && value.getClass().isArray()) {
            ListTs.loop(value, consumer);
        } else {
            consumer.accept(value);
        }
    }

    /**
     * 向查询或表单文本追加一项参数。
     *
     * @param output      累积参数文本
     * @param encodedName 已编码的参数名
     * @param value       参数值，为空时编码为空字符串
     * @param charset     用于编码的字符集
     * @param form        是否用加号编码空格
     */
    private static void appendParam(
            StringBuilder output, String encodedName, Object value, Charset charset, boolean form) {
        if (!output.isEmpty()) {
            output.append('&');
        }
        output.append(encodedName).append('=');
        if (value != null) {
            output.append(encodeComponent(String.valueOf(value), charset, form));
        }
    }

    /**
     * 编码一个参数名或参数值，将空格按目标上下文表示。
     *
     * @param text    原始参数文本
     * @param charset 编码字符集
     * @param form    表单模式下空格使用加号
     * @return 已转义的参数片段
     */
    private static String encodeComponent(String text, Charset charset, boolean form) {
        String encoded = URLEncoder.encode(text, charset);
        return form ? encoded : encoded.replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
    }

    /**
     * 为原地址追加已编码的查询参数，保留已有参数及片段的位置。
     *
     * @param uri   原始地址
     * @param query 已编码查询文本，可为空字符串
     * @return 包含新参数的地址
     */
    private static URI appendQuery(URI uri, String query) {
        if (query.isEmpty()) {
            return uri;
        }
        String text = uri.toASCIIString();
        int fragmentStart = text.indexOf('#');
        String prefix = fragmentStart < 0 ? text : text.substring(0, fragmentStart);
        String fragment = fragmentStart < 0 ? "" : text.substring(fragmentStart);
        String separator = uri.getRawQuery() == null ? "?" : prefix.endsWith("?") || prefix.endsWith("&") ? "" : "&";
        return URI.create(prefix + separator + query + fragment);
    }

    /**
     * 确认响应状态允许作为下载内容处理。
     *
     * @param status HTTP 响应状态码
     * @throws IllegalStateException 响应状态不在 2xx 范围内时抛出
     */
    private static void requireSuccess(int status) {
        if (status < 200 || status >= 300) {
            throw new IllegalStateException("下载失败，HTTP 状态码 " + status);
        }
    }

    /**
     * 根据 Content-Encoding 包装响应流，关闭结果流会关闭原始流。
     *
     * @param body     原始响应体流
     * @param encoding 响应声明的编码，可为空
     * @return 解压后的流或原始流
     * @throws IOException 不支持所声明的编码或压缩数据不可读时抛出
     */
    private static InputStream decodeBody(InputStream body, String encoding) throws IOException {
        if (encoding == null || encoding.isBlank()) {
            return body;
        }
        String[] codings = encoding.split(",");
        InputStream decoded = body;
        for (int index = codings.length - 1; index >= 0; index--) {
            decoded = switch (codings[index].strip().toLowerCase(Locale.ROOT)) {
                case "identity" -> decoded;
                case "gzip", "x-gzip" -> new GZIPInputStream(decoded);
                case "deflate" -> new InflaterInputStream(decoded);
                default -> throw new IOException("不支持的 HTTP 内容编码 " + codings[index].strip());
            };
        }
        return decoded;
    }

    /**
     * 请求配置及执行入口。重复执行时会为当前配置生成新的 HTTP 请求。
     * 配置方法由同一个线程调用，自定义客户端可用于指定代理、Cookie 容器及 TLS 参数。
     */
    public static final class Request {

        private final URI uri;
        private final String method;
        private final Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        private final Map<String, Object> query = new LinkedHashMap<>();
        private final Map<String, Object> form = new LinkedHashMap<>();
        private final List<FilePart> files = new ArrayList<>();
        private Charset charset = StandardCharsets.UTF_8;
        private Duration timeout = Duration.ofMillis(DEFAULT_TIMEOUT_MS);
        private boolean followRedirects;
        private HttpClient customClient;
        private BodyPublisher body;
        private String bodyType;

        /**
         * 校验并保存请求方法与地址。
         *
         * @param method HTTP 方法
         * @param uri    HTTP 或 HTTPS 绝对地址
         */
        private Request(String method, URI uri) {
            this.method = Objects.requireNonNull(method, "HTTP 方法").toUpperCase(Locale.ROOT);
            requireHttpAddress(uri);
            this.uri = uri;
        }

        /**
         * 设置该请求用于参数和文本正文的字符集。
         *
         * @param charset 非空字符集
         * @return 当前请求
         */
        public Request charset(Charset charset) {
            this.charset = Objects.requireNonNull(charset, "字符集");
            return this;
        }

        /**
         * 设置 JDK HttpClient 的单次请求超时。
         *
         * @param milliseconds 超时毫秒数，必须大于零
         * @return 当前请求
         */
        public Request timeout(int milliseconds) {
            if (milliseconds <= 0) {
                throw new IllegalArgumentException("请求超时必须大于 0");
            }
            this.timeout = Duration.ofMillis(milliseconds);
            return this;
        }

        /**
         * 控制默认客户端是否跟随重定向，启用时仍受 JDK NORMAL 重定向规则限制。
         *
         * @param followRedirects 是否跟随重定向
         * @return 当前请求
         */
        public Request setFollowRedirects(boolean followRedirects) {
            this.followRedirects = followRedirects;
            return this;
        }

        /**
         * 指定调用方创建的共享客户端，连接及重定向规则由该客户端提供。
         *
         * @param client 自定义客户端，为空时使用工具类的默认客户端
         * @return 当前请求
         */
        public Request client(HttpClient client) {
            this.customClient = client;
            return this;
        }

        /**
         * 设置一个请求头值，并覆盖同名请求头。
         *
         * @param name  非空请求头名称，大小写不敏感
         * @param value 非空请求头值
         * @return 当前请求
         */
        public Request header(String name, String value) {
            headers.put(Objects.requireNonNull(name, "请求头名称"), new ArrayList<>(List.of(value)));
            return this;
        }

        /**
         * 在同名请求头之后追加一个值。
         *
         * @param name  非空请求头名称，大小写不敏感
         * @param value 非空请求头值
         * @return 当前请求
         */
        public Request addHeader(String name, String value) {
            Objects.requireNonNull(value, "请求头值");
            headers.computeIfAbsent(Objects.requireNonNull(name, "请求头名称"), unused -> new ArrayList<>()).add(value);
            return this;
        }

        /**
         * 添加查询参数，同名参数以最近设置的值为准。
         *
         * @param params 参数映射，可为空，数组及可迭代值在发送时展开
         * @return 当前请求
         */
        public Request query(Map<String, ?> params) {
            if (params != null) {
                query.putAll(params);
            }
            return this;
        }

        /**
         * 设置表单参数，已设置的原始请求体会被表单替换。
         *
         * @param fields 表单字段，可为空
         * @return 当前请求
         */
        public Request form(Map<String, ?> fields) {
            if (fields != null) {
                form.putAll(fields);
                body = null;
            }
            return this;
        }

        /**
         * 设置单个表单字段并替换原始请求体。与批量表单共用插入顺序，重复设置同名字段只更新值。
         *
         * @param name 非空字段名
         * @param value 字段原值，可为空，发送时按当前字符集编码
         * @return 当前请求
         * @throws NullPointerException 字段名为 null 时抛出
         */
        public Request form(String name, Object value) {
            form.put(Objects.requireNonNull(name, "表单字段名"), value);
            body = null;
            return this;
        }

        /**
         * 追加以文件为内容的多部分表单项。已有表单字段将作为普通多部分字段发送。
         *
         * @param name 非空字段名称
         * @param file 要上传的本地文件路径，发送期间由调用方保留文件
         * @return 当前请求
         */
        public Request multipart(String name, Path file) {
            files.add(new FilePart(quotePart(name), Objects.requireNonNull(file, "上传文件")));
            body = null;
            return this;
        }

        /**
         * 设置原始文本请求体，并从文本开头推断内容类型。
         *
         * @param value 请求正文，为空时发送空正文
         * @return 当前请求
         */
        public Request body(String value) {
            return body(value, getContentTypeByRequestBody(value) + "; charset=" + charset.name());
        }

        /**
         * 设置文本请求体及指定的内容类型，正文使用当前请求字符集编码。
         *
         * @param value       请求正文，为空时发送空正文
         * @param contentType MIME 类型，可为空，显式请求头优先
         * @return 当前请求
         */
        public Request body(String value, String contentType) {
            return body(value == null ? BodyPublishers.noBody() : BodyPublishers.ofString(value, charset), contentType);
        }

        /**
         * 设置字节请求体。方法调用时复制字节，调用方可继续使用原数组。
         *
         * @param value       非空请求体字节数组
         * @param contentType MIME 类型，可为空
         * @return 当前请求
         */
        public Request body(byte[] value, String contentType) {
            return body(BodyPublishers.ofByteArray(value.clone()), contentType);
        }

        /**
         * 使用 JDK 正文发布器设置请求体，适用于流式上传或已有的请求体实现。
         *
         * @param publisher   非空请求体发布器
         * @param contentType MIME 类型，可为空
         * @return 当前请求
         */
        public Request body(BodyPublisher publisher, String contentType) {
            body = Objects.requireNonNull(publisher, "请求体");
            bodyType = contentType;
            form.clear();
            files.clear();
            return this;
        }

        /**
         * 同步执行并读取完整响应体。调用方可使用响应状态判断业务是否成功。
         *
         * @return 可重复读取正文和响应头的响应
         * @throws UncheckedIOException 请求失败、等待被中断或正文无法解码时抛出
         */
        public Response execute() {
            return Response.from(send(BodyHandlers.ofByteArray()), charset);
        }

        /**
         * 异步执行并读取完整响应体，取消返回的任务时会请求取消本次 HTTP 交换。
         *
         * @return 执行结果的 CompletableFuture
         */
        public CompletableFuture<Response> executeAsync() {
            Charset fallback = charset;
            CompletableFuture<HttpResponse<byte[]>> exchange = resolveClient()
                    .sendAsync(build(), BodyHandlers.ofByteArray());
            CompletableFuture<Response> result = exchange.thenApply(response -> Response.from(response, fallback));
            result.whenComplete((response, failure) -> {
                if (result.isCancelled()) {
                    exchange.cancel(true);
                }
            });
            return result;
        }

        /**
         * 将成功响应流式写入目标路径，完整写入后才替换目标文件。
         *
         * @param destination 非空目标文件，父目录必须存在
         * @return 写入的字节数
         * @throws UncheckedIOException 网络或文件操作失败时抛出
         */
        public long downloadFile(Path destination) {
            Path target = Objects.requireNonNull(destination, "目标文件").toAbsolutePath();
            Path temporary = null;
            try {
                temporary = Files.createTempFile(target.getParent(), ".http-download-", ".tmp");
                Path outputFile = temporary;
                HttpResponse<Path> response = send(info -> {
                    BodyHandler<Path> handler = info.statusCode() >= 200 && info.statusCode() < 300
                            ? BodyHandlers.ofFile(outputFile) : BodyHandlers.replacing(outputFile);
                    return handler.apply(info);
                });
                requireSuccess(response.statusCode());
                String encoding = response.headers().firstValue("Content-Encoding").orElse("");
                if (!encoding.isBlank() && !encoding.equalsIgnoreCase("identity") && Files.size(temporary) > 0) {
                    /*
                     * 压缩响应先保存为临时文件，再流式解压，避免为大文件分配整块内存。
                     */
                    Path decoded = Files.createTempFile(target.getParent(), ".http-download-", ".tmp");
                    try {
                        try (InputStream raw = Files.newInputStream(temporary);
                             InputStream input = decodeBody(raw, encoding);
                             OutputStream output = Files.newOutputStream(decoded)) {
                            input.transferTo(output);
                        }
                        Files.delete(temporary);
                    } catch (IOException | RuntimeException failure) {
                        deleteTemporary(decoded);
                        throw failure;
                    }
                    temporary = decoded;
                }
                long bytes = Files.size(temporary);
                try {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException | FileAlreadyExistsException ignored) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
                return bytes;
            } catch (IOException failure) {
                throw new UncheckedIOException("写入下载文件失败 " + target, failure);
            } finally {
                deleteTemporary(temporary);
            }
        }

        /**
         * 选择请求使用的共享客户端。
         *
         * @return 调用方客户端或按重定向规则选择的默认客户端
         */
        private HttpClient resolveClient() {
            if (customClient != null) {
                return customClient;
            }
            return followRedirects ? Clients.REDIRECTING : Clients.DIRECT;
        }

        /**
         * 执行 JDK 请求并按指定正文处理方式返回。
         *
         * @param handler 响应体处理器
         * @param <T>     处理后的正文类型
         * @return 包含正文、响应头和响应状态的原始响应
         */
        private <T> HttpResponse<T> send(BodyHandler<T> handler) {
            try {
                return resolveClient().send(build(), handler);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                InterruptedIOException failure = new InterruptedIOException("等待 HTTP 响应时线程被中断");
                failure.initCause(interrupted);
                throw new UncheckedIOException(failure);
            } catch (IOException failure) {
                throw new UncheckedIOException("HTTP 请求失败", failure);
            }
        }

        /**
         * 根据当前配置生成不可变的 JDK HTTP 请求。
         *
         * @return JDK 请求，显式设置的 Content-Type 优先于推断值
         */
        private HttpRequest build() {
            URI target = appendQuery(uri, toParams(query, charset));
            HttpRequest.Builder request = HttpRequest.newBuilder(target).timeout(timeout);
            BodyPublisher publisher = body;
            String contentType = bodyType;
            if (!files.isEmpty()) {
                String boundary = "easy4j-" + UUID.randomUUID();
                publisher = multipartBody(boundary);
                contentType = "multipart/form-data; boundary=" + boundary;
            } else if (!form.isEmpty()) {
                publisher = BodyPublishers.ofString(encodeParams(form, charset, true), charset);
                contentType = FORM_TYPE + "; charset=" + charset.name();
            }
            headers.forEach((name, values) -> values.forEach(value -> request.header(name, value)));
            if (contentType != null && !headers.containsKey(CONTENT_TYPE)) {
                request.header(CONTENT_TYPE, contentType);
            }
            return request.method(method, publisher == null ? BodyPublishers.noBody() : publisher).build();
        }

        /**
         * 将文本字段和文件发布器串联，文件内容由 JDK 在发送时直接读取。
         *
         * @param boundary 本次表单使用的分隔标记
         * @return 多部分请求体发布器
         */
        private BodyPublisher multipartBody(String boundary) {
            List<BodyPublisher> publishers = new ArrayList<>();
            form.forEach((name, value) -> {
                String part = "--" + boundary + "\r\nContent-Disposition: form-data; name=\""
                        + quotePart(name) + "\"\r\nContent-Type: text/plain; charset=" + charset.name() + "\r\n\r\n";
                forEachParameterValue(value, item -> {
                    publishers.add(BodyPublishers.ofString(part, StandardCharsets.UTF_8));
                    if (item != null) {
                        publishers.add(BodyPublishers.ofString(String.valueOf(item), charset));
                    }
                    publishers.add(BodyPublishers.ofString("\r\n"));
                });
            });
            for (FilePart file : files) {
                String fileName = file.path().getFileName().toString();
                String part = "--" + boundary + "\r\nContent-Disposition: form-data; name=\""
                        + file.quotedName() + "\"; filename=\"" + quotePart(fileName)
                        + "\"\r\nContent-Type: " + getMimeType(fileName) + "\r\n\r\n";
                publishers.add(BodyPublishers.ofString(part, StandardCharsets.UTF_8));
                try {
                    publishers.add(BodyPublishers.ofFile(file.path()));
                } catch (IOException failure) {
                    throw new UncheckedIOException("无法读取上传文件 " + file.path(), failure);
                }
                publishers.add(BodyPublishers.ofString("\r\n"));
            }
            publishers.add(BodyPublishers.ofString("--" + boundary + "--\r\n"));
            return BodyPublishers.concat(publishers.toArray(BodyPublisher[]::new));
        }
    }

    /**
     * 缓存已读取的 HTTP 状态码、响应头和正文。
     * 二进制正文在返回给外部时复制，响应可供多个线程读取。
     */
    public static final class Response {
        private final int status;
        private final HttpHeaders headers;
        private final byte[] bytes;
        private final Charset fallbackCharset;

        /**
         * 保存已经读取完毕的响应数据。
         *
         * @param status          响应状态码
         * @param headers         JDK 提供的只读响应头
         * @param bytes           已解压的响应字节
         * @param fallbackCharset 响应未声明字符集时使用的字符集
         */
        private Response(int status, HttpHeaders headers, byte[] bytes, Charset fallbackCharset) {
            this.status = status;
            this.headers = headers;
            this.bytes = bytes;
            this.fallbackCharset = fallbackCharset;
        }

        /**
         * 将 JDK 的字节响应转换为工具类响应，必要时按声明的内容编码解压。
         *
         * @param response        JDK 响应
         * @param fallbackCharset 默认字符集
         * @return 已缓冲的响应
         */
        private static Response from(HttpResponse<byte[]> response, Charset fallbackCharset) {
            try {
                byte[] content = decodeResponseBody(response.body(),
                        response.headers().firstValue("Content-Encoding").orElse(null));
                return new Response(response.statusCode(), response.headers(), content, fallbackCharset);
            } catch (IOException failure) {
                throw new UncheckedIOException("无法解压 HTTP 响应", failure);
            }
        }

        /**
         * 取得响应状态码。
         *
         * @return HTTP 响应状态码
         */
        public int getStatus() {
            return status;
        }

        /**
         * 判断响应是否属于成功状态。
         *
         * @return 状态码处于 2xx 时返回 true
         */
        public boolean isOk() {
            return status >= 200 && status < 300;
        }

        /**
         * 取得所有响应头。
         *
         * @return 只读响应头及其值列表
         */
        public Map<String, List<String>> headers() {
            return headers.map();
        }

        /**
         * 忽略名称大小写取得第一个响应头值。
         *
         * @param name 非空响应头名称
         * @return 首个响应头值，不存在时返回 null
         */
        public String header(String name) {
            return headers.firstValue(name).orElse(null);
        }

        /**
         * 按响应声明的字符集解码正文，未声明或字符集无法识别时使用请求指定的默认值。
         *
         * @return 响应文本
         */
        public String body() {
            return body(null);
        }

        /**
         * 按指定或自动选择的字符集解码正文。
         *
         * @param charset 显式字符集，可为空
         * @return 响应文本
         */
        public String body(Charset charset) {
            Charset resolved = charset == null ? responseCharset(header(CONTENT_TYPE), fallbackCharset) : charset;
            return new String(bytes, resolved);
        }

        /**
         * 取得响应体的独立字节副本。
         *
         * @return 已按响应编码完成解压的字节
         */
        public byte[] bodyBytes() {
            return bytes.clone();
        }
    }

    /**
     * 转义多部分表单的字段名或文件名，并拒绝能破坏分行边界的内容。
     *
     * @param value 非空字段名或文件名
     * @return 可安全放在引号中的参数文本
     */
    private static String quotePart(String value) {
        Objects.requireNonNull(value, "多部分名称");
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("多部分名称包含无效控制字符");
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /**
     * 尽力清理下载产生的临时文件，保留原始请求或写入异常。
     *
     * @param file 待清理路径，可为空
     */
    private static void deleteTemporary(Path file) {
        if (file != null) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
                /*
                 * 清理失败不得覆盖原始下载错误。
                 */
            }
        }
    }

    /**
     * 保存一个多部分文件字段，实际文件字节在发送时读取。
     *
     * @param quotedName 已转义的表单字段名
     * @param path       本地文件路径
     */
    private record FilePart(String quotedName, Path path) {
    }

    /**
     * 按需初始化可在线程间复用的默认客户端及其连接池。
     */
    private static final class Clients {
        private static final HttpClient DIRECT = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        private static final HttpClient REDIRECTING = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }
}
