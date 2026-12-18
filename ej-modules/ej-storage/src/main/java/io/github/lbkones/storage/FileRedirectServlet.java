package io.github.lbkones.storage;

import io.github.lbkones.context.api.storage.StoredFile;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.Set;

/**
 * 只按随机编号读取已公开的文件，拒绝传入桶、对象键或跳转目标。每次重新检查可见性，
 * 本地文件不泄露盘符，云端使用短期签名链接。实例与容器同生命周期。
 */
@RequiredArgsConstructor
public final class FileRedirectServlet extends HttpServlet {
    private static final Set<String> INLINE = Set.of("image/png", "image/jpeg", "image/webp", "image/gif");
    private final ManagedFileStorage files;

    /**
     * 固定入口返回 302。目录文件的内容入口在流式输出前再次校验可见性，仅安全图片内联。
     *
     * @param request 包含文件编号的 GET 或 HEAD 请求
     * @param response 不缓存重定向和响应内容；私有、删除和未知文件统一返回 404
     * @throws IOException 存储读取、签名或响应输出失败
     */
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String path = request.getPathInfo();
        response.setHeader("Cache-Control", "private, no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("X-Content-Type-Options", "nosniff");
        if (path == null || !path.matches("/[0-9a-f]{32}(/content)?")) {
            response.setStatus(404);
            return;
        }
        String id = path.substring(1, 33);
        try {
            if (!path.endsWith("/content")) {
                var signed = files.redirect(id);
                String target = signed.isPresent() ? signed.get().toASCIIString()
                        : request.getContextPath() + ManagedFileStorage.URL_PREFIX + id + "/content";
                response.setStatus(HttpServletResponse.SC_FOUND);
                response.setHeader("Location", target);
                return;
            }
            StoredFile file = files.find(id).filter(info -> info.url() != null).orElseThrow(FileNotFoundException::new);
            response.setContentType(file.contentType());
            response.setHeader("Content-Security-Policy", "default-src 'none'; sandbox");
            response.setHeader("Content-Disposition", INLINE.contains(file.contentType()) ? "inline" : "attachment");
            try (var input = files.open(id)) {
                response.setContentLengthLong(file.size());
                if (!"HEAD".equals(request.getMethod())) input.transferTo(response.getOutputStream());
            }
        } catch (FileNotFoundException | NoSuchFileException missing) {
            if (response.isCommitted()) throw missing;
            response.setStatus(404);
        }
    }
}
