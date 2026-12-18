package io.github.lbkones.storage;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.common.utils.servletmvc.MethodType;
import io.github.lbkones.common.utils.servletmvc.UMapping;
import io.github.lbkones.context.api.storage.FileStorage.Visibility;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.pure.system.SysConstant;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ContentDisposition;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.Map;

/**
 * 供控制台管理员管理当前应用的托管文件，包括私有文件。仅由控制台 Servlet 注册并执行认证。
 * 无请求级共享状态，每次从所属应用获取服务。输入流和存储读取流在本次调用内关闭。
 */
public final class StorageConsoleController {

    /**
     * 按存储和原文件名分页，返回命名实例和提供方类型，不包含物理路径、桶名或连接凭据。
     *
     * @param request 首次查询可省略 store，此后可传 name 和从 1 开始的 page
     * @param response 指定禁止缓存和参数错误状态
     * @return 存储名称、默认实例、文件分页和上下文路径，失败时返回错误提示
     */
    @UMapping(url = "/api/storage", method = MethodType.GET)
    public Object list(HttpServletRequest request, HttpServletResponse response) {
        var files = service(request, response, true);
        if (files == null) return Map.of("message", "请检查存储实例名称及文件元数据服务");
        var manager = Easy4j.currentApplicationContext().getBean(StorageManager.class);
        String store = request.getParameter("store");
        if (store == null) store = manager.defaultStore();
        String name = request.getParameter("name");
        String page = request.getParameter("page");
        int size = Math.min(20, Math.max(1, Easy4j.getEjSysProperties().getConsole().getMaxPageSize()));
        try {
            int number = page == null ? 1 : Integer.parseInt(page);
            CheckUtils.checkTrue(number < 1 || number > Integer.MAX_VALUE / size
                    || name != null && name.length() > 255, "分页或名称不合法");
            var stores = manager.names().stream()
                    .map(key -> Map.of("name", key, "type", manager.store(key).type().name())).toList();
            return Map.of("store", store, "defaultStore", manager.defaultStore(), "stores", stores,
                    "contextPath", request.getContextPath(), "page", files.list(store, name, new Page<>(number, size)));
        } catch (EasyException | NumberFormatException invalid) {
            response.setStatus(400);
            return Map.of("message", "请检查分页参数、文件名和元数据配置");
        }
    }

    /**
     * 直接接收原始字节，避免 Servlet 解码表单或将大文件整体加载至内存。必须显式选定存储及可见性。
     *
     * @param request 包含 store、name、type 和 visibility 参数，正文为已知长度的二进制流
     * @param response 失败时标记状态并禁止缓存
     * @return 新文件快照或错误提示
     */
    @UMapping(url = "/api/storage/upload", method = MethodType.POST)
    public Object upload(HttpServletRequest request, HttpServletResponse response) {
        var files = service(request, response, false);
        if (files == null) return Map.of("message", "请从控制台选择有效的存储实例");
        long size = request.getContentLengthLong();
        if (size < 0) {
            response.setStatus(411);
            return Map.of("message", "上传需要明确的文件长度");
        }
        if (!"application/octet-stream".equalsIgnoreCase(request.getContentType())) {
            response.setStatus(415);
            return Map.of("message", "请以二进制流上传文件");
        }
        try (var input = request.getInputStream()) {
            String visibility = request.getParameter("visibility");
            CheckUtils.checkTrue(visibility == null, "请选择文件可见性");
            return files.upload(request.getParameter("store"), request.getParameter("name"),
                    request.getParameter("type"), input, size, Visibility.valueOf(visibility));
        } catch (EasyException | IllegalArgumentException invalid) {
            response.setStatus(400);
            return Map.of("message", "请检查文件名、媒体类型和可见性");
        } catch (IOException failed) {
            response.setStatus(502);
            return Map.of("message", "上传失败，请检查文件长度与存储状态");
        }
    }

    /**
     * 校验文件所属存储后读取原始字节。下载始终使用附件形式，预览由管理页按安全类型解析。
     *
     * @param request 必须携带 store 和 id，HEAD 请求仅返回响应头
     * @param response 文件流直接写入响应，输出流由 Servlet 容器管理
     * @return 成功时为空，文件不可用时返回错误提示
     * @throws IOException 传输途中存储读取失败或客户端断开
     */
    @UMapping(url = "/api/storage/file", method = MethodType.GET)
    public Object download(HttpServletRequest request, HttpServletResponse response) throws IOException {
        var files = service(request, response, false);
        if (files == null) return Map.of("message", "请从控制台选择有效的存储实例");
        var file = files.find(request.getParameter("id"))
                .filter(item -> item.store().equals(request.getParameter("store")));
        if (file.isPresent()) {
            var item = file.get();
            /*
             * 不信任上传者指定的媒体类型。即使用户直接打开管理端下载地址，也不执行 HTML 等主动内容。
             */
            try (var input = files.open(item.id())) {
                response.setHeader("Content-Disposition", ContentDisposition.attachment()
                        .filename(item.name(), StandardCharsets.UTF_8).build().toString());
                response.setHeader("X-Content-Type-Options", "nosniff");
                response.setHeader("Content-Security-Policy", "default-src 'none'; sandbox");
                response.setContentType("application/octet-stream");
                response.setContentLengthLong(item.size());
                if (!"HEAD".equals(request.getMethod())) input.transferTo(response.getOutputStream());
                return null;
            } catch (FileNotFoundException | NoSuchFileException missing) {
                if (response.getContentType() != null) throw missing;
            }
        }
        response.setStatus(404);
        return Map.of("message", "文件不存在或已删除");
    }

    /**
     * 按明确的存储名称与文件编号删除。底层清理失败时可再次提交同一请求。
     *
     * @param request 包含 store 和 id 的同源管理请求
     * @param response 禁止缓存并标明操作结果
     * @return 删除结果或失败说明
     */
    @UMapping(url = "/api/storage/delete", method = MethodType.POST)
    public Object delete(HttpServletRequest request, HttpServletResponse response) {
        var files = service(request, response, false);
        if (files == null) return Map.of("message", "请从控制台选择有效的存储实例");
        try {
            if (files.delete(request.getParameter("store"), request.getParameter("id"))) {
                return Map.of("deleted", true);
            }
            response.setStatus(404);
            return Map.of("message", "文件不存在或已删除");
        } catch (IOException failed) {
            response.setStatus(502);
            return Map.of("message", "文件清理未完成，请恢复存储后重试删除");
        }
    }

    /**
     * 在控制台认证后限制请求来源和可访问的实例。禁止缺失名称时由文件服务回退到默认实例操作。
     *
     * @param request 已通过控制台认证的请求，写操作需要自定义头
     * @param response 失败时设置状态，所有管理响应禁止缓存
     * @param allowDefault 仅列表入口可以省略存储名称
     * @return 当前应用的文件服务，拒绝访问时返回空
     */
    private ManagedFileStorage service(HttpServletRequest request, HttpServletResponse response, boolean allowDefault) {
        response.setHeader(SysConstant.CACHE_CONTROL, SysConstant.CACHE_NO_STORE);
        String site = request.getHeader(SysConstant.SEC_FETCH_SITE);
        boolean write = "POST".equalsIgnoreCase(request.getMethod());
        if (site != null && !"same-origin".equals(site) && (write || !"none".equals(site))
                || write && !"1".equals(request.getHeader("X-Storage-Admin"))) {
            response.setStatus(403);
            return null;
        }
        var context = Easy4j.currentApplicationContext();
        var files = context == null ? null : context.getBeanProvider(ManagedFileStorage.class).getIfAvailable();
        if (files == null) {
            response.setStatus(404);
            return null;
        }
        /*
         * 只有列表入口允许省略实例名。拒绝重复参数，避免不同解析顺序将操作指向其他实例。
         */
        var stores = request.getParameterValues("store");
        if (stores == null && allowDefault) return files;
        if (stores == null || stores.length != 1 || !context.getBean(StorageManager.class).names().contains(stores[0])) {
            response.setStatus(400);
            return null;
        }
        return files;
    }
}
