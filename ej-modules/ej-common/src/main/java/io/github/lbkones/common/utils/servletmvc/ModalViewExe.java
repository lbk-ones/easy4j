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

import freemarker.cache.ClassTemplateLoader;
import freemarker.template.Configuration;
import freemarker.template.TemplateException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.util.ConcurrentLruCache;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;

public class ModalViewExe {

    private static final String UTF_8 = StandardCharsets.UTF_8.name();
    private static final ModalViewExe DEFAULT_RENDERER = new ModalViewExe();

    private final ClassLoader classLoader;
    private final ConcurrentLruCache<String, TemplateEngine> thymeleaf = new ConcurrentLruCache<>(8, this::newThymeleaf);
    private final ConcurrentLruCache<String, Configuration> freemarker = new ConcurrentLruCache<>(8, this::newFreemarker);

    public ModalViewExe() {
        this(ModalViewExe.class.getClassLoader());
    }

    ModalViewExe(ClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    public static void exe(ModalView modalView, HttpServletResponse response, String classPath) throws IOException {
        DEFAULT_RENDERER.render(modalView, response, classPath, ViewEngine.THYMELEAF);
    }

    void render(ModalView modalView, HttpServletResponse response, String classPath, ViewEngine defaultEngine)
            throws IOException {
        ViewEngine engine = modalView.getViewEngine() == null ? defaultEngine : modalView.getViewEngine();
        String prefix = Easy4jServlet.classPathPrefix(classPath);
        String view = viewName(modalView.getView());
        Map<String, Object> model = modalView.getModal();
        String html;
        if (engine == ViewEngine.FREEMARKER) {
            try (StringWriter output = new StringWriter()) {
                freemarker.get(prefix).getTemplate(view + ".ftl").process(
                        model == null ? Collections.emptyMap() : model, output);
                html = output.toString();
            } catch (TemplateException | IOException e) {
                throw new IOException("FreeMarker 模板渲染失败", e);
            }
        } else {
            Context context = new Context();
            if (model != null) {
                context.setVariables(model);
            }
            html = thymeleaf.get(prefix).process(view, context);
        }
        ServletHandler.writeText(response, modalView.getMimeType() == null ? MimeType.TEXT_HTML : modalView.getMimeType(), html);
    }

    private TemplateEngine newThymeleaf(String prefix) {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver(classLoader);
        resolver.setPrefix(prefix);
        resolver.setSuffix(".html");
        resolver.setForceSuffix(true);
        resolver.setTemplateMode("HTML");
        resolver.setCharacterEncoding(UTF_8);
        TemplateEngine engine = new TemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine;
    }

    private Configuration newFreemarker(String prefix) {
        Configuration configuration = new Configuration(Configuration.VERSION_2_3_31);
        configuration.setTemplateLoader(new ClassTemplateLoader(classLoader, prefix));
        configuration.setDefaultEncoding(UTF_8);
        configuration.setLogTemplateExceptions(false);
        return configuration;
    }

    private static String viewName(String view) {
        if (view == null || view.trim().isEmpty()) {
            throw new IllegalArgumentException("模板名称不能为空");
        }
        String name = view.startsWith("/") ? view.substring(1) : view;
        int dot = name.lastIndexOf('.');
        if (dot > name.lastIndexOf('/')) {
            String suffix = name.substring(dot).toLowerCase(Locale.ROOT);
            if (suffix.equals(".html") || suffix.equals(".htm") || suffix.equals(".ftl")) {
                return name.substring(0, dot);
            }
        }
        return name;
    }
}
