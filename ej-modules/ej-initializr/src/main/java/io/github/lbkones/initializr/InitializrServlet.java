package io.github.lbkones.initializr;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import io.github.lbkones.common.utils.servletmvc.Easy4jServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.Map;

/**
 * 内嵌与独立运行共用的项目生成入口。认证和静态文件分发沿用 Easy4j Servlet。
 * 目录和线程安全的解析器随 Servlet 共享，不保留用户提交的项目。
 */
public final class InitializrServlet extends Easy4jServlet {
    private static final int MAX_BYTES = 16384;
    private final JsonMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .build();
    private final ProjectGenerator generator;

    /**
     * 加载当前类路径下的生成目录和页面入口。
     *
     * @throws IOException 目录或模板不可读
     */
    public InitializrServlet() throws IOException {
        super("easy4j-initializr/ui");
        setRedirectHome("index.html");
        generator = new ProjectGenerator(mapper);
    }

    /**
     * 固定名称的页面和脚本随目录一起升级，防止缓存旧脚本使用已移除的选项。
     *
     * @param response 当前响应
     * @param resourcePath 资源相对路径
     */
    @Override
    protected void setResponseHeaders(HttpServletResponse response, String resourcePath) {
        super.setResponseHeaders(response, resourcePath);
        response.setHeader("Cache-Control", "no-store");
    }

    /**
     * 返回已加载的公共选项，其他路径只允许访问页面资源目录。
     *
     * @param request 已通过访问校验的请求
     * @param response 目录或资源内容
     * @throws IOException 读写响应失败
     * @throws jakarta.servlet.ServletException 静态资源分发失败
     */
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException, jakarta.servlet.ServletException {
        if ("/catalog".equals(getPath(request))) {
            response.setContentType("application/json;charset=UTF-8");
            response.setHeader("Cache-Control", "no-store");
            mapper.writeValue(response.getOutputStream(), generator.catalog);
            return;
        }
        super.doGet(request, response);
    }

    /**
     * 校验单个 JSON 请求，返回文件预览或 ZIP。限制实际读取字节数，覆盖分块传输。
     *
     * @param request 已认证的页面请求
     * @param response 下载结果或可展示的错误说明
     * @throws IOException 请求流或响应流失败
     */
    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String path = getPath(request);
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json;charset=UTF-8");
        if (!"/preview".equals(path) && !"/generate".equals(path)) {
            response.sendError(404);
            return;
        }
        if (request.getContentType() == null
                || !"application/json".equalsIgnoreCase(request.getContentType().split(";", 2)[0].trim())) {
            response.sendError(415);
            return;
        }
        byte[] body = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (body.length > MAX_BYTES) {
            response.sendError(413);
            return;
        }
        ProjectRequest project;
        Map<String, String> files;
        try {
            project = mapper.readValue(body, ProjectRequest.class);
            if (project == null) {
                throw new IllegalArgumentException("请填写项目信息");
            }
            files = generator.render(project);
        } catch (JacksonException | IllegalArgumentException failure) {
            response.setStatus(400);
            String message = failure instanceof JacksonException ? "项目参数格式错误" : failure.getMessage();
            mapper.writeValue(response.getOutputStream(), Map.of("message", message));
            return;
        }
        if ("/preview".equals(path)) {
            mapper.writeValue(response.getOutputStream(), files);
            return;
        }
        byte[] zip = generator.zip(project.artifact(), files);
        response.setContentType("application/zip");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + project.artifact() + ".zip\"");
        response.setContentLength(zip.length);
        response.getOutputStream().write(zip);
    }
}
