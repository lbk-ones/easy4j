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

import org.springframework.aop.support.AopUtils;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 单个控制器的路由索引，键只来自已声明的映射。
 */
final class ServletRoutes {

    private static final Pattern VARIABLE = Pattern.compile("\\{([A-Za-z_][A-Za-z0-9_-]*)}");
    private static final String ANY = MethodType.ANY.name();
    private static final Set<String> HTTP_METHODS = Arrays.stream(MethodType.values())
            .filter(method -> method != MethodType.ANY)
            .map(MethodType::name)
            .collect(Collectors.toUnmodifiableSet());

    private final Class<?> targetClass;
    private final Class<?> invocableClass;
    private final Map<String, Map<String, Route>> exactPaths = new HashMap<>();
    private final List<Template> templates;

    ServletRoutes(Class<?> controllerClass, Class<?> targetClass, Class<?> invocableClass) {
        this.targetClass = targetClass;
        this.invocableClass = invocableClass;
        Map<String, Template> templatesByPath = new HashMap<>();
        Map<String, Map<String, Route>> templateShapes = new HashMap<>();
        UMapping typeMapping = controllerClass.getAnnotation(UMapping.class);
        String prefix = typeMapping == null ? "" : typeMapping.url();
        for (Method declared : controllerClass.getMethods()) {
            if (declared.isBridge() || declared.isSynthetic() || Modifier.isStatic(declared.getModifiers())) {
                continue;
            }
            Method binding = AopUtils.getMostSpecificMethod(declared, targetClass);
            UMapping mapping = AnnotatedElementUtils.findMergedAnnotation(binding, UMapping.class);
            if (mapping == null) {
                mapping = declared.getAnnotation(UMapping.class);
            }
            if (mapping == null) {
                continue;
            }
            Method invocable = AopUtils.selectInvocableMethod(declared, invocableClass);
            ReflectionUtils.makeAccessible(invocable);
            String path = Easy4jServlet.handlerPath(prefix + "/" + mapping.url());
            String httpMethod = mapping.method().name();
            if (path.indexOf('{') >= 0 || path.indexOf('}') >= 0) {
                Template template = templatesByPath.computeIfAbsent(path, Template::new);
                Route route = new Route(binding, invocable, mapping,
                        new HandlerArguments(binding, declared, targetClass, template.names));
                register(templateShapes.computeIfAbsent(template.shape, ignored -> new HashMap<>()), httpMethod, path, route);
                template.methods.putIfAbsent(httpMethod, route);
            } else {
                Route route = new Route(binding, invocable, mapping,
                        new HandlerArguments(binding, declared, targetClass, Set.of()));
                register(exactPaths.computeIfAbsent(path, ignored -> new HashMap<>()), httpMethod, path, route);
            }
        }
        templates = new ArrayList<>(templatesByPath.values());
        templates.sort(Comparator.comparingInt((Template template) -> template.specificity).reversed()
                .thenComparing(template -> template.path));
    }

    private static void register(Map<String, Route> methods, String httpMethod, String path, Route route) {
        Route previous = methods.putIfAbsent(httpMethod, route);
        if (previous != null && !previous.bindingMethod.equals(route.bindingMethod)) {
            throw new IllegalStateException("重复的 Servlet 路由 " + httpMethod + " " + path
                    + "，方法 " + previous.bindingMethod + " 和 " + route.bindingMethod);
        }
    }

    boolean matches(Class<?> target, Class<?> invocable) {
        return targetClass == target && invocableClass == invocable;
    }

    Map<String, Route> at(String path) {
        return exactPaths.getOrDefault(path, Map.of());
    }

    boolean hasTemplates() {
        return !templates.isEmpty();
    }

    static Route matchMethod(Map<String, Route> methods, String method) {
        if (!HTTP_METHODS.contains(method)) {
            return null;
        }
        return methods.getOrDefault(method, methods.get(ANY));
    }

    static void allow(Map<String, Route> methods, Set<String> allowedMethods) {
        allowedMethods.addAll(methods.containsKey(ANY) ? HTTP_METHODS : methods.keySet());
    }

    Match matchTemplate(String[] segments, String method, Set<String> allowedMethods) {
        Match best = null;
        for (Template template : templates) {
            if (best != null && best.specificity() > template.specificity) {
                break;
            }
            if (template.matches(segments)) {
                Route route = matchMethod(template.methods, method);
                if (route != null) {
                    if (best == null || (best.route().acceptsAnyMethod() && !route.acceptsAnyMethod())) {
                        best = new Match(route, template.extract(segments), template.specificity);
                    }
                } else {
                    allow(template.methods, allowedMethods);
                }
            }
        }
        return best;
    }

    record Match(Route route, Map<String, String> variables, int specificity) {
        boolean preferredTo(Match other) {
            return other == null || specificity > other.specificity
                    || (specificity == other.specificity && other.route.acceptsAnyMethod() && !route.acceptsAnyMethod());
        }
    }

    record Route(Method bindingMethod, Method invocableMethod, UMapping mapping, HandlerArguments arguments) {
        boolean acceptsAnyMethod() {
            return mapping.method() == MethodType.ANY;
        }
    }

    private static final class Template {
        private final String path;
        private final String shape;
        private final String[] parts;
        private final String[] variables;
        private final Set<String> names = new HashSet<>();
        private final int specificity;
        private final Map<String, Route> methods = new HashMap<>();

        private Template(String path) {
            this.path = path;
            this.parts = path.split("/", -1);
            this.variables = new String[parts.length];
            String[] normalized = Arrays.copyOf(parts, parts.length);
            for (int i = 0; i < parts.length; i++) {
                Matcher matcher = VARIABLE.matcher(parts[i]);
                if (matcher.matches()) {
                    String name = matcher.group(1);
                    if (!names.add(name)) {
                        throw new IllegalStateException("路径模板包含重复变量 " + name + "，路由 " + path);
                    }
                    variables[i] = name;
                    normalized[i] = "{}";
                } else if (parts[i].indexOf('{') >= 0 || parts[i].indexOf('}') >= 0) {
                    throw new IllegalStateException("路径变量必须占用一个完整路径段，路由 " + path);
                }
            }
            shape = String.join("/", normalized);
            specificity = parts.length - names.size();
        }

        private boolean matches(String[] segments) {
            if (parts.length != segments.length) {
                return false;
            }
            for (int i = 0; i < parts.length; i++) {
                if (variables[i] == null ? !parts[i].equals(segments[i]) : segments[i].isEmpty()) {
                    return false;
                }
            }
            return true;
        }

        private Map<String, String> extract(String[] segments) {
            Map<String, String> values = new LinkedHashMap<>();
            for (int i = 0; i < variables.length; i++) {
                if (variables[i] != null) {
                    values.put(variables[i], segments[i]);
                }
            }
            return values;
        }
    }
}
