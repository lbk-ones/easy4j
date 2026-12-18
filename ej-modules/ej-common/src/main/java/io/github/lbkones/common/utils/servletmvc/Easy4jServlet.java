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
package io.github.lbkones.common.utils.servletmvc;
import io.github.lbkones.pure.io.MimeType;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.common.utils.json.JacksonUtil;
import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ContentDisposition;
import org.springframework.util.StreamUtils;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 提供基于注解的 Servlet 接口、ClassPath 静态资源和模板渲染。
 *
 * @author bokun
 * @since 2.0.1
 */
public class Easy4jServlet extends HttpServlet {

    private static final int CACHE_SECONDS = 86400 * 7;
    private static final String REALM = "Easy-CodeGen";
    private static final String BASIC = "Basic ";

    public Map<Class<?>, Object> CACHE_OBJECT = new ConcurrentHashMap<>();

    /**
     * @deprecated 路由查找已改用控制器的声明映射。
     */
    @Deprecated
    public Map<String, Boolean> CLASS_MAP_BOOL = new ConcurrentHashMap<>();

    public String classPath;

    private final ConcurrentMap<Class<?>, ServletRoutes> controllerRoutes = new ConcurrentHashMap<>();
    private final ModalViewExe viewRenderer = new ModalViewExe(getClass().getClassLoader());
    private boolean enableCrossOrigin;
    private boolean enableBasicAuth;
    private String username;
    private String password;
    private volatile String redirectHome;
    private volatile Class<?>[] obtainClasses = new Class<?>[0];
    private ViewEngine viewEngine = ViewEngine.THYMELEAF;

    public Easy4jServlet(String classPath) {
        this.classPath = classPath;
    }

    @Override
    public void init(ServletConfig config) throws ServletException {
        super.init(config);
        enableCrossOrigin = "true".equalsIgnoreCase(config.getInitParameter("enableCrossOrigin"));
        enableBasicAuth = "true".equalsIgnoreCase(config.getInitParameter("enableBasicAuth"));
        username = StrUtil.blankToDefault(config.getInitParameter("username"), "easy4j");
        password = StrUtil.blankToDefault(config.getInitParameter("password"), "easy@123456");
        try {
            viewEngine = ViewEngine.of(StrUtil.blankToDefault(config.getInitParameter("viewEngine"), "THYMELEAF"));
        } catch (IllegalArgumentException e) {
            throw new ServletException(e.getMessage(), e);
        }
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        String path = getPath(request);
        String resourcePath = path != null && path.startsWith("/") ? path.substring(1) : path;
        if (!isResourcePath(resourcePath)) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }

        ClassPathResource resource = new ClassPathResource(classPathPrefix(classPath) + resourcePath,
                getClass().getClassLoader());
        if (!resource.isReadable()) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }

        try (InputStream stream = resource.getInputStream()) {
            setResponseHeaders(response, resourcePath);
            StreamUtils.copy(stream, response.getOutputStream());
        }
    }

    public void setRedirectHome(String redirectHome) {
        this.redirectHome = redirectHome;
    }

    public void setObtainClasses(Class<?>[] obtainClasses) {
        this.obtainClasses = obtainClasses == null ? new Class<?>[0] : obtainClasses.clone();
        controllerRoutes.clear();
    }

    public boolean intercept(HttpServletRequest request, HttpServletResponse response) {
        return true;
    }

    public void crossOrigin(HttpServletRequest request, HttpServletResponse response) {
        if (enableCrossOrigin) {
            response.setHeader("Access-Control-Allow-Origin", "*");
            response.setHeader("Access-Control-Allow-Methods", "GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS");
            response.setHeader("Access-Control-Max-Age", "3600");
            String requestedHeaders = request.getHeader("Access-Control-Request-Headers");
            response.setHeader("Access-Control-Allow-Headers", StrUtil.blankToDefault(requestedHeaders, "*"));
            response.addHeader("Vary", "Access-Control-Request-Headers");
        }
    }

    public boolean authentication(HttpServletRequest request, HttpServletResponse response) {
        if (!enableBasicAuth) {
            return true;
        }
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, BASIC, 0, BASIC.length())
                && matchesCredentials(header.substring(BASIC.length()).trim())) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader("WWW-Authenticate", "Basic realm=\"" + REALM + "\", charset=\"UTF-8\"");
        ServletHandler.writeText(response, MimeType.TEXT_HTML, "<h1 style=\"color:red\">请输入正确的用户名密码!</h1>");
        return false;
    }

    private boolean matchesCredentials(String value) {
        String credentials;
        try {
            credentials = new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return false;
        }
        int separator = credentials.indexOf(':');
        return separator >= 0 && username.equals(credentials.substring(0, separator))
                && MessageDigest.isEqual(password.getBytes(StandardCharsets.UTF_8),
                credentials.substring(separator + 1).getBytes(StandardCharsets.UTF_8));
    }

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        try {
            if (!intercept(request, response)) {
                return;
            }
            crossOrigin(request, response);
            if (enableCrossOrigin && "OPTIONS".equalsIgnoreCase(request.getMethod())
                    && StrUtil.isNotBlank(request.getHeader("Origin"))
                    && StrUtil.isNotBlank(request.getHeader("Access-Control-Request-Method"))) {
                response.setStatus(HttpServletResponse.SC_NO_CONTENT);
                return;
            }
            if (authentication(request, response)) {
                Class<?>[] classes = obtainClasses;
                if (classes.length == 0) {
                    dispatchFallback(request, response, handlerPath(getPath(request)));
                } else {
                    selectAndInvokeHandler(request, response, classes);
                }
            }
        } catch (ServletHandler.BadRequestException e) {
            writeError(request, response, HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
        } catch (UncheckedIOException e) {
            throw e.getCause();
        } catch (ServletException | RuntimeException e) {
            if (response.isCommitted()) {
                throw e;
            }
            if (getServletConfig() != null) {
                log("Servlet 请求处理失败", e);
            }
            writeError(request, response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "系统错误");
        }
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response, int status, String message) {
        if (!response.isCommitted() && response.getStatus() != HttpServletResponse.SC_UNAUTHORIZED) {
            response.reset();
            crossOrigin(request, response);
            response.setStatus(status);
            response.setHeader("Cache-Control", "no-store");
            if (!"HEAD".equalsIgnoreCase(request.getMethod())) {
                ServletHandler.writeText(response, MimeType.APPLICATION_JSON, SRes.error(message).toString());
            }
        }
    }

    /**
     * 返回 Servlet 映射之后的请求路径，例如 /css/style.css。
     */
    public String getPath(HttpServletRequest request) {
        String pathInfo = request.getPathInfo();
        if (pathInfo != null) {
            return pathInfo;
        }
        return rawServletPath(request);
    }

    private String rawServletPath(HttpServletRequest request) {
        String prefix = StrUtil.nullToEmpty(request.getContextPath()) + StrUtil.nullToEmpty(request.getServletPath());
        String uri = request.getRequestURI();
        return uri != null && uri.startsWith(prefix + "/") ? uri.substring(prefix.length()) : null;
    }

    private String[] templateSegments(HttpServletRequest request, String decodedPath) {
        String rawPath = rawServletPath(request);
        if (rawPath == null) {
            return decodedPath.split("/", -1);
        }
        // 先分段再解码，编码后的分隔符只属于原来的路径段。
        String[] segments = handlerPath(rawPath).split("/", -1);
        try {
            for (int i = 0; i < segments.length; i++) {
                String segment = segments[i];
                int matrixStart = segment.indexOf(';');
                if (matrixStart >= 0) {
                    segment = segment.substring(0, matrixStart);
                }
                segments[i] = UriUtils.decode(segment, StandardCharsets.UTF_8);
            }
        } catch (IllegalArgumentException e) {
            throw new ServletHandler.BadRequestException("请求路径编码不正确", e);
        }
        return segments;
    }

    private static boolean isResourcePath(String path) {
        if (StrUtil.isBlank(path) || path.indexOf('\\') >= 0 || path.indexOf(':') >= 0
                || path.chars().anyMatch(Character::isISOControl)) {
            return false;
        }
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                return false;
            }
        }
        return true;
    }

    static String classPathPrefix(String classPath) {
        if (StrUtil.isBlank(classPath)) {
            return "";
        }
        String path = classPath.trim().replaceAll("^/+|/+$", "");
        return path.isEmpty() ? "" : path + "/";
    }

    protected void setResponseHeaders(HttpServletResponse response, String resourcePath) {
        response.setContentType(MimeType.fromFileName(resourcePath).getFullMimeTypeWithUtf8());
        response.setHeader("Cache-Control", (enableBasicAuth ? "private" : "public") + ", max-age=" + CACHE_SECONDS);
        response.setDateHeader("Expires", System.currentTimeMillis() + CACHE_SECONDS * 1000L);

        String filename = resourcePath.substring(resourcePath.lastIndexOf('/') + 1);
        response.setHeader("Content-Disposition", ContentDisposition.inline()
                .filename(filename, StandardCharsets.UTF_8).build().toString());
    }

    public boolean isSkipClass(Class<?> type) {
        return type.isEnum() || type.isArray() || type.isInterface() || type.isPrimitive()
                || Modifier.isAbstract(type.getModifiers()) || type == Object.class;
    }

    /**
     * 优先查找控制器，路径没有匹配时再交给首页重定向或 HttpServlet。
     */
    public void selectAndInvokeHandler(HttpServletRequest request, HttpServletResponse response, Class<?>... classes)
            throws ServletException, IOException {
        String path = handlerPath(getPath(request));
        String requestMethod = request.getMethod().toUpperCase(Locale.ROOT);
        String routeMethod = "HEAD".equals(requestMethod) ? "GET" : requestMethod;
        Set<String> allowedMethods = new TreeSet<>();
        List<TemplateController> templateControllers = new ArrayList<>();
        ServletRoutes.Route fallbackRoute = null;
        Object fallbackController = null;
        for (Class<?> controllerClass : classes) {
            Object controller = CACHE_OBJECT.computeIfAbsent(controllerClass, this::resolveController);
            if (controller == null) {
                continue;
            }
            ServletRoutes routes = routesFor(controllerClass, controller);
            Map<String, ServletRoutes.Route> methods = routes.at(path);
            ServletRoutes.Route route = ServletRoutes.matchMethod(methods, routeMethod);
            if (route != null) {
                if (!route.acceptsAnyMethod()) {
                    invoke(request, response, path, controller, route, Map.of());
                    return;
                }
                if (fallbackRoute == null) {
                    fallbackRoute = route;
                    fallbackController = controller;
                }
            }
            ServletRoutes.allow(methods, allowedMethods);
            if (routes.hasTemplates()) {
                templateControllers.add(new TemplateController(controller, routes));
            }
        }
        if (fallbackRoute != null) {
            invoke(request, response, path, fallbackController, fallbackRoute, Map.of());
            return;
        }
        if (!templateControllers.isEmpty()) {
            String[] segments = templateSegments(request, path);
            ServletRoutes.Match best = null;
            Object controller = null;
            for (TemplateController candidate : templateControllers) {
                ServletRoutes.Match match = candidate.routes().matchTemplate(segments, routeMethod, allowedMethods);
                if (match != null && match.preferredTo(best)) {
                    best = match;
                    controller = candidate.instance();
                }
            }
            if (best != null) {
                invoke(request, response, path, controller, best.route(), best.variables());
                return;
            }
        }
        if (!allowedMethods.isEmpty()) {
            if (allowedMethods.contains("GET")) {
                allowedMethods.add("HEAD");
            }
            allowedMethods.add("OPTIONS");
            response.setHeader("Allow", String.join(", ", allowedMethods));
            response.setStatus("OPTIONS".equals(requestMethod)
                    ? HttpServletResponse.SC_NO_CONTENT : HttpServletResponse.SC_METHOD_NOT_ALLOWED);
            return;
        }
        dispatchFallback(request, response, path);
    }

    private record TemplateController(Object instance, ServletRoutes routes) {
    }

    private void dispatchFallback(HttpServletRequest request, HttpServletResponse response, String path)
            throws IOException, ServletException {
        String redirect = redirectHome;
        if (("GET".equalsIgnoreCase(request.getMethod()) || "HEAD".equalsIgnoreCase(request.getMethod()))
                && "/".equals(path) && StrUtil.isNotBlank(redirect)) {
            response.sendRedirect(redirect);
        } else {
            super.service(request, response);
        }
    }

    /**
     * 优先获取 Spring 管理的控制器，并支持脱离 Spring 容器的 Servlet 部署。
     *
     * @param type 非空控制器类型
     * @return Spring Bean 或新建的控制器实例，跳过的类型返回 null
     * @throws NoUniqueBeanDefinitionException 存在多个候选控制器且无法选择时抛出
     */
    private Object resolveController(Class<?> type) {
        var context = SpringUtil.getApplicationContext();
        if (context != null) {
            try {
                return context.getBean(type);
            } catch (NoUniqueBeanDefinitionException ambiguous) {
                throw ambiguous;
            } catch (NoSuchBeanDefinitionException ignored) {
                /*
                 * 容器中未注册该控制器时，沿用普通 Servlet 控制器的实例化流程。
                 */
            }
        }
        return isSkipClass(type) ? null : ReflectUtil.newInstance(type);
    }

    private ServletRoutes routesFor(Class<?> controllerClass, Object controller) {
        Class<?> targetClass = AopUtils.getTargetClass(controller);
        Class<?> invocableClass = controller.getClass();
        ServletRoutes routes = controllerRoutes.get(controllerClass);
        if (routes == null || !routes.matches(targetClass, invocableClass)) {
            routes = controllerRoutes.compute(controllerClass, (type, existing) ->
                    existing != null && existing.matches(targetClass, invocableClass)
                            ? existing : new ServletRoutes(type, targetClass, invocableClass));
        }
        return routes;
    }

    static String handlerPath(String path) {
        if (path == null || path.isEmpty()) {
            return "/";
        }
        StringBuilder normalized = new StringBuilder(path.length() + 1).append('/');
        for (int i = 0; i < path.length(); i++) {
            char current = path.charAt(i);
            if (current != '/' || normalized.charAt(normalized.length() - 1) != '/') {
                normalized.append(current);
            }
        }
        return normalized.toString();
    }

    private void invoke(HttpServletRequest request, HttpServletResponse response, String path,
                        Object controller, ServletRoutes.Route route, Map<String, String> pathVariables)
            throws IOException, ServletException {
        ServletHandler handler = new ServletHandler();
        handler.setRequest(request);
        handler.setResponse(response);
        handler.setMethod(route.bindingMethod());
        handler.setUrl(path);
        handler.setPathVariables(pathVariables);
        Object[] arguments = route.arguments().resolve(handler, this::isSkipClass);
        Object result;
        try {
            result = route.invocableMethod().invoke(controller, arguments);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw new ServletException("控制器处理失败", cause);
        } catch (IllegalAccessException e) {
            throw new ServletException("无法调用 Servlet 控制器", e);
        }
        if (result == null || result.getClass() == Object.class || response.isCommitted()) {
            return;
        }
        if (result instanceof ModalView) {
            try {
                viewRenderer.render((ModalView) result, response, classPath, viewEngine);
            } catch (IOException e) {
                throw new ServletException("无法渲染 Servlet 视图", e);
            }
        } else if (result instanceof byte[]) {
            response.setContentType(route.mapping().returnContentType().getFullMimeTypeWithUtf8());
            response.getOutputStream().write((byte[]) result);
            response.flushBuffer();
        } else {
            String content = result instanceof CharSequence ? result.toString() : JacksonUtil.toJsonContainNull(result);
            ServletHandler.writeText(response, route.mapping().returnContentType(), content);
        }
    }

    public void response(HttpServletResponse response, String data) {
        try {
            response.getWriter().write(data);
            response.flushBuffer();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
