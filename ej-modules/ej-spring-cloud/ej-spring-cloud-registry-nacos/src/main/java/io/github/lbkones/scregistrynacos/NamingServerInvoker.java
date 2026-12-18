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
package io.github.lbkones.scregistrynacos;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.text.StrUtil;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.naming.NamingFactory;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.resolve.StandAbstractEasy4jResolve;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.context.AutoRegisterContext;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.sca.Easy4jNacosInvokerApi;
import io.github.lbkones.context.api.sca.NacosInvokeDto;
import io.github.lbkones.scopenfeign.PublicHeaders;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.EqualsAndHashCode;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/**
 * 在所属应用的注册分组中发现可用实例，通过应用提供的 HTTP 客户端调用服务。
 * 每个调用器独立持有按需创建的命名客户端，容器关闭时释放。手动创建的调用器由调用方销毁。
 *
 * @author bokun.li
 * @since 2.1.4
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class NamingServerInvoker extends StandAbstractEasy4jResolve
        implements AutoRegisterContext, Easy4jNacosInvokerApi, DisposableBean {

    // 命名空间
    private String nameSpace = "public";

    // 用户名
    private String username = "nacos";

    // 密码
    @ToString.Exclude
    private String password = "nacos";

    // 组
    private String group = "DEFAULT_GROUP";

    // 启用https
    private boolean enableHttps = false;

    private String serverAddr = "localhost:8848";

    private final RestClient restClient;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    private NamingService namingService;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @EqualsAndHashCode.Exclude
    private volatile boolean closed;


    /**
     * 使用指定的命名空间和服务连接访问命名服务，简写优先于传入的认证分项。
     *
     * @param nameSpace2 命名空间标识
     * @param serverAddr 服务地址或连接简写
     * @param username 备用用户名
     * @param password 备用密码
     * @param restClient 调用方提供并管理的 HTTP 客户端
     */
    public NamingServerInvoker(String nameSpace2, String serverAddr, String username,
                               String password, RestClient restClient) {
        ConnectionString connection = ConnectionString.parse(serverAddr).withDefaults(username, password);
        this.nameSpace = nameSpace2;
        this.serverAddr = connection.url();
        this.username = connection.username();
        this.password = connection.password();
        this.restClient = restClient;
    }

    /**
     * 使用默认命名空间和认证信息，连接简写可覆盖默认凭据。
     *
     * @param serverAddr 服务地址或连接简写
     * @param restClient 调用方持有的 HTTP 客户端
     */
    public NamingServerInvoker(String serverAddr, RestClient restClient) {
        ConnectionString connection = ConnectionString.parse(serverAddr).withDefaults(username, password);
        this.serverAddr = connection.url();
        this.username = connection.username();
        this.password = connection.password();
        this.restClient = restClient;
    }

    /**
     * 复用本调用器所属的命名服务。相同地址上的命名空间和账号可能不同，禁止按地址全局复用。
     *
     * @return 当前调用器持有的客户端，调用方无需单独关闭
     * @throws IllegalStateException 调用器已销毁或命名客户端创建失败
     */
    public synchronized NamingService getNamingService() {
        if (closed) {
            throw new IllegalStateException("Nacos 调用器已关闭");
        }
        if (namingService == null) {
            Properties properties = new Properties();
            properties.setProperty("serverAddr", serverAddr);
            /*
             * 无认证地址不带账号和密码。Properties 拒绝空值，缺省字段应交给客户端处理。
             */
            if (StrUtil.isNotBlank(nameSpace)) properties.setProperty("namespace", nameSpace);
            if (StrUtil.isNotBlank(username)) properties.setProperty("username", username);
            if (StrUtil.isNotBlank(password)) properties.setProperty("password", password);
            try {
                namingService = NamingFactory.createNamingService(properties);
            } catch (NacosException e) {
                throw new IllegalStateException("创建 Nacos 命名服务失败", e);
            }
        }
        return namingService;
    }

    /**
     * 应用关闭时阻止新请求再次创建客户端，释放本实例的订阅及连接，不关闭共享的 HTTP 客户端。
     *
     * @throws NacosException 命名客户端关闭失败
     */
    @Override
    public synchronized void destroy() throws NacosException {
        closed = true;
        if (namingService != null) {
            namingService.shutDown();
            namingService = null;
        }
    }

    /**
     * 按当前环境配置创建调用器。每个 Spring 容器负责销毁自己的实例。
     *
     * @param restClient 当前应用共享的 HTTP 客户端
     * @return 尚未创建 Nacos 连接的调用器
     */
    public static NamingServerInvoker createByEnv(RestClient restClient) {
        NacosPropetiesParse config = NacosPropetiesParse.build(null, false);
        var invoker = new NamingServerInvoker(config.getNacosDiscoveryNameSpace(),
                config.getNacosDiscoveryUrl(), config.getNacosDiscoveryUsername(),
                config.getNacosDiscoveryPassword(), restClient);
        invoker.setGroup(StrUtil.blankToDefault(config.getNacosDiscoveryGroup(), invoker.getGroup()));
        return invoker;
    }

    /**
     * 发送带查询参数的 GET 请求。
     *
     * @param serviceName 注册服务名
     * @param group 注册分组，空白时使用应用默认分组
     * @param path 服务路径
     * @param params 查询参数，允许为空
     * @param accessToken 调用令牌，空白时沿用当前线程的令牌
     * @return 响应原文，没有正文时返回 null
     * @throws RestClientException HTTP 调用失败
     */
    public String get(String serviceName, String group, String path, Map<String, Object> params, String accessToken) {
        return get(NacosInvokeDto.builder().serverName(serviceName).group(group).path(path)
                .paramMap(params).accessToken(accessToken).build());
    }

    /**
     * 使用当前线程的公共请求头读取服务响应。
     *
     * @param serviceName 注册服务名
     * @param group 注册分组，空白时使用应用默认分组
     * @param path 服务路径
     * @return 响应原文，没有正文时返回 null
     * @throws RestClientException HTTP 调用失败
     */
    public String get(String serviceName, String group, String path) {
        return get(serviceName, group, path, null, null);
    }

    /**
     * 使用当前线程的公共请求头提交 JSON 更新。
     *
     * @param body 请求对象，允许为空
     * @param serviceName 注册服务名
     * @param group 注册分组，空白时使用应用默认分组
     * @param path 服务路径
     * @return 响应原文，没有正文时返回 null
     * @throws RestClientException HTTP 调用失败
     */
    public String putJson(Object body, String serviceName, String group, String path) {
        return put(NacosInvokeDto.builder().serverName(serviceName).group(group).path(path)
                .body(body).isJson(true).build());
    }

    /**
     * 使用当前线程的令牌发送删除请求。
     *
     * @param serviceName 注册服务名
     * @param group 注册分组，空白时使用应用默认分组
     * @param path 服务路径
     * @return 响应原文，没有正文时返回 null
     * @throws RestClientException HTTP 调用失败
     */
    public String delete(String serviceName, String group, String path) {
        return delete(serviceName, group, path, null);
    }

    /**
     * 按指定令牌发送删除请求。
     *
     * @param serviceName 注册服务名
     * @param group 注册分组，空白时使用应用默认分组
     * @param path 服务路径
     * @param accessToken 调用令牌，空白时沿用当前线程的令牌
     * @return 响应原文，没有正文时返回 null
     * @throws RestClientException HTTP 调用失败
     */
    public String delete(String serviceName, String group, String path, String accessToken) {
        return delete(NacosInvokeDto.builder().serverName(serviceName).group(group).path(path)
                .accessToken(accessToken).build());
    }

    /**
     * 将非空参数作为表单字段提交。
     *
     * @param serviceName 注册服务名
     * @param group 注册分组，空白时使用应用默认分组
     * @param path 服务路径
     * @param params 表单字段，允许为空
     * @param accessToken 调用令牌，空白时沿用当前线程的令牌
     * @return 响应原文，没有正文时返回 null
     * @throws RestClientException HTTP 调用失败
     */
    public String postForm(String serviceName, String group, String path,
                           Map<String, Object> params, String accessToken) {
        return post(NacosInvokeDto.builder().serverName(serviceName).group(group).path(path)
                .paramMap(params).accessToken(accessToken).build());
    }

    /**
     * 通过注册中心选择可用实例，以 JSON 请求体调用服务。
     *
     * @param serviceName 注册服务名
     * @param group 注册分组，空白时使用应用默认分组
     * @param path 服务路径
     * @param body 请求体，允许为空
     * @param accessToken 调用令牌，空白时沿用当前线程的令牌
     * @return 响应原文，没有正文时返回 null
     * @throws RestClientException HTTP 调用失败
     */
    public String postJson(String serviceName, String group, String path, Object body, String accessToken) {
        return post(NacosInvokeDto.builder().serverName(serviceName).group(group).path(path)
                .body(body).isJson(true).accessToken(accessToken).build());
    }

    /**
     * 发送 GET 请求，是否携带令牌不影响查询参数。
     *
     * @param request 服务地址、请求头和查询参数
     * @return 响应文本，空响应或二进制响应返回 null
     * @throws RestClientException HTTP 调用失败
     */
    @Override
    public String get(NacosInvokeDto request) {
        return exchange(request, HttpMethod.GET, null, request.getParamMap());
    }

    /**
     * 提交 JSON 或表单。未指定正文的表单将参数写入请求体。
     *
     * @param request 服务地址、请求头和提交内容
     * @return 响应文本，空响应或二进制响应返回 null
     * @throws RestClientException HTTP 调用失败
     */
    @Override
    public String post(NacosInvokeDto request) {
        if (request.getBody() == null && usesForm(request)) {
            return exchange(request, HttpMethod.POST, formFields(request.getParamMap()), null);
        }
        return exchange(request, HttpMethod.POST, request.getBody(), request.getParamMap());
    }

    /**
     * 提交更新，保留指定的令牌和查询条件。
     *
     * @param request 服务地址、请求头和更新内容
     * @return 响应文本，空响应或二进制响应返回 null
     * @throws RestClientException HTTP 调用失败
     */
    @Override
    public String put(NacosInvokeDto request) {
        return exchange(request, HttpMethod.PUT, request.getBody(), request.getParamMap());
    }

    /**
     * 发送带查询条件的删除请求。
     *
     * @param request 服务地址、请求头和查询参数
     * @return 响应文本，空响应或二进制响应返回 null
     * @throws RestClientException HTTP 调用失败
     */
    @Override
    public String delete(NacosInvokeDto request) {
        return exchange(request, HttpMethod.DELETE, request.getBody(), request.getParamMap());
    }

    /**
     * 按请求指定的 HTTP 方法调用，允许直连地址和自定义请求头。
     *
     * @param request 仅供本次调用使用，二进制响应写入其 resData
     * @return 响应文本，空响应或二进制响应返回 null
     * @throws RestClientException HTTP 调用失败
     */
    @Override
    public String exe(NacosInvokeDto request) {
        CheckUtils.checkParamNotNull(request.getMethod(), "method");
        return exchange(request, request.getMethod(), request.getBody(), request.getParamMap());
    }

    /**
     * 为单次调用构建请求并消费响应。客户端复用连接，请求头和结果仅属于本次调用。
     *
     * @param request 调用参数，调用方不可在多线程间共享
     * @param method 发送方法
     * @param body 待发送内容，空引用表示无正文
     * @param query 追加到地址的原始查询值，可为空
     * @return 按上游字符集解码的文本，二进制写回请求，空响应返回 null
     * @throws IllegalStateException 调用器已关闭或服务发现失败
     * @throws RestClientException HTTP 传输失败或上游返回错误状态
     */
    private String exchange(NacosInvokeDto request, HttpMethod method, Object body, Map<String, Object> query) {
        if (closed) {
            throw new IllegalStateException("Nacos 调用器已关闭");
        }
        request.setResData(null);
        var spec = restClient.method(method).uri(requestUri(request, query));
        /*
         * 只修改 RestClient 本次请求的头。显式令牌覆盖上下文令牌；
         * 外部服务可通过 resetHeader 关闭整组上下文透传。
         */
        spec.headers(headers -> {
            if (request.getHttpHeaders() != null) {
                headers.putAll(request.getHttpHeaders());
            }
            if (!request.isResetHeader()) {
                PublicHeaders.initHeader(headers);
                if (StrUtil.isNotBlank(request.getAccessToken())) {
                    headers.set(SysConstant.X_ACCESS_TOKEN, request.getAccessToken());
                }
            }
            if (body != null && headers.getContentType() == null) {
                if (body instanceof MultipartFile) {
                    headers.setContentType(MediaType.MULTIPART_FORM_DATA);
                } else if (request.isJson()) {
                    headers.setContentType(MediaType.APPLICATION_JSON);
                } else if (body instanceof Map<?, ?>) {
                    headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
                }
            }
        });
        if (body instanceof MultipartFile file) {
            var parts = new LinkedMultiValueMap<String, Object>();
            parts.add(file.getName(), file.getResource());
            spec.body(parts);
        } else if (body instanceof Map<?, ?> map && !(body instanceof MultiValueMap) && usesForm(request)) {
            spec.body(formFields(map));
        } else if (body != null) {
            spec.body(body);
        }
        /*
         * 使用原始字节，避免把 JSON 字符串或大数二次序列化。响应类型可以带参数，
         * 用媒体类型匹配判断二进制，不能依赖对象引用相等。
         */
        var response = spec.retrieve().toEntity(byte[].class);
        byte[] bytes = response.getBody();
        MediaType type = response.getHeaders().getContentType();
        if (type != null && MediaType.APPLICATION_OCTET_STREAM.isCompatibleWith(type)) {
            request.setResData(bytes);
            return null;
        }
        if (bytes == null) {
            return null;
        }
        return new String(bytes, type != null && type.getCharset() != null ? type.getCharset() : StandardCharsets.UTF_8);
    }

    /**
     * 直连地址与注册发现使用相同的路径和查询编码策略。
     *
     * @param request 包含服务名或直连地址、路径的调用描述
     * @param query 原始查询参数，可为空，忽略空值
     * @return 已完成一次编码的绝对地址
     * @throws IllegalStateException 服务发现失败
     * @throws IllegalArgumentException 地址格式无效
     */
    private URI requestUri(NacosInvokeDto request, Map<String, Object> query) {
        CheckUtils.checkParamNotNull(request.getPath(), "path");
        String origin = StrUtil.trimToNull(request.getOrigin());
        if (origin == null) {
            CheckUtils.checkParamNotNull(request.getServerName(), "serverName");
            origin = serviceOrigin(request.getServerName(), StrUtil.blankToDefault(request.getGroup(), group));
        }
        String path = StrUtil.addPrefixIfNot(request.getPath(), SP.SLASH);
        var uri = UriComponentsBuilder.fromUriString(StrUtil.removeSuffix(origin, SP.SLASH) + path);
        /*
         * 将查询值作为变量展开，使加号、分隔符和百分号按数据编码。
         * 向 RestClient 传 URI 可防止客户端再次编码。
         */
        Map<String, Object> variables = new HashMap<>();
        if (query != null) {
            query.forEach((key, value) -> {
                if (value != null) {
                    String variable = "param" + variables.size();
                    uri.queryParam(key, "{" + variable + "}");
                    variables.put(variable, value);
                }
            });
        }
        return uri.encode().buildAndExpand(variables).toUri();
    }

    /**
     * 优先使用服务分组配置的固定地址，否则由 Nacos 选择健康实例。
     *
     * @param serviceName 注册服务名
     * @param groupName 有效注册分组
     * @return 含协议及端口的服务地址
     * @throws IllegalStateException 注册中心连接失败或无可用实例
     */
    private String serviceOrigin(String serviceName, String groupName) {
        String url = Easy4j.getProperty("feign." + serviceName + SP.DOT + groupName + SP.DOT + SP.URL);
        String scheme = enableHttps ? "https" : "http";
        if (StrUtil.isNotBlank(url)) {
            return url.contains("://") ? url : scheme + "://" + url;
        }
        try {
            Instance instance = getNamingService().selectOneHealthyInstance(serviceName, groupName);
            if (instance == null) {
                throw new IllegalStateException("找不到可用的服务实例 " + serviceName);
            }
            return UriComponentsBuilder.newInstance().scheme(scheme)
                    .host(instance.getIp()).port(instance.getPort()).build().toUriString();
        } catch (NacosException e) {
            throw new IllegalStateException("Nacos 服务发现失败 " + serviceName, e);
        }
    }

    /**
     * 确定 Map 的写入方式。显式媒体类型优先，防止 JSON 对象被转为多值表单后字段多包一层数组。
     *
     * @param request 本次调用的参数和可选媒体类型
     * @return 需要表单转换器时返回 true，未指定媒体类型时按调用方的 JSON 标记判断
     */
    private boolean usesForm(NacosInvokeDto request) {
        MediaType type = request.getHttpHeaders() == null ? null : request.getHttpHeaders().getContentType();
        return type == null ? !request.isJson() : MediaType.APPLICATION_FORM_URLENCODED.includes(type)
                || MediaType.MULTIPART_FORM_DATA.includes(type);
    }

    /**
     * 生成表单转换器所需的文本字段，空值不发送。
     *
     * @param params 原始表单字段，可为空
     * @return 仅供本次请求写入的表单
     */
    private MultiValueMap<String, String> formFields(Map<?, ?> params) {
        MultiValueMap<String, String> result = new LinkedMultiValueMap<>();
        if (params != null) {
            params.forEach((key, value) -> {
                if (key != null && value != null) {
                    result.add(key.toString(), value.toString());
                }
            });
        }
        return result;
    }

    /**
     * 将当前容器管理的调用器注册到 Easy4j 上下文。
     *
     * @param easy4jContext 当前应用的上下文
     */
    @Override
    public void registerToContext(Easy4jContext easy4jContext) {
        easy4jContext.register(this);
    }
}
