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
package io.github.lbkones.registry.nacos;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.naming.NamingFactory;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;
import easy4j.infra.base.properties.NacosPropetiesParse;
import easy4j.infra.base.resolve.StandAbstractEasy4jResolve;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.exception.EasyException;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import easy4j.infra.common.utils.json.JacksonUtil;
import easy4j.infra.context.AutoRegisterContext;
import easy4j.infra.context.Easy4jContext;
import easy4j.infra.context.api.sca.Easy4jNacosInvokerApi;
import easy4j.infra.context.api.sca.NacosInvokeDto;
import io.github.lbkones.cloud.openfeign.PublicHeaders;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 从nacos中找服务调用地址，然后使用RestTemplate进行调用
 *
 * @author bokun.li
 * @since 2.1.4
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public class NamingServerInvoker extends StandAbstractEasy4jResolve implements AutoRegisterContext, Easy4jNacosInvokerApi {

    // 命名空间
    private String nameSpace = "public";

    // 用户名
    private String username = "nacos";

    // 密码
    private String password = "nacos";

    // 组
    private String group = "DEFAULT_GROUP";

    // 启用https
    private boolean enableHttps = false;

    private String serverAddr = "localhost:8848";

    private final RestTemplate restTemplate;

    private static final Map<String, NamingService> namingServiceCache = new ConcurrentHashMap<>();


    /**
     * 使用指定的命名空间和服务连接访问命名服务，简写优先于传入的认证分项。
     *
     * @param nameSpace2 命名空间标识
     * @param serverAddr 服务地址或连接简写
     * @param username 备用用户名
     * @param password 备用密码
     * @param restTemplate 调用方提供并管理的 HTTP 客户端
     */
    public NamingServerInvoker(String nameSpace2, String serverAddr, String username,
                               String password, RestTemplate restTemplate) {
        ConnectionString connection = ConnectionString.parse(serverAddr).withDefaults(username, password);
        this.nameSpace = nameSpace2;
        this.serverAddr = connection.url();
        this.username = connection.username();
        this.password = connection.password();
        this.restTemplate = restTemplate;
    }

    /**
     * 使用默认命名空间和认证信息，连接简写可覆盖默认凭据。
     *
     * @param serverAddr 服务地址或连接简写
     * @param restTemplate 调用方持有的 HTTP 客户端
     */
    public NamingServerInvoker(String serverAddr, RestTemplate restTemplate) {
        ConnectionString connection = ConnectionString.parse(serverAddr).withDefaults(username, password);
        this.serverAddr = connection.url();
        this.username = connection.username();
        this.password = connection.password();
        this.restTemplate = restTemplate;
    }

    /**
     * 获取 Nacos 命名服务
     */
    public NamingService getNamingService() {
        return namingServiceCache.computeIfAbsent(serverAddr, addr -> {
            try {
                Properties properties = new Properties();
                properties.put("serverAddr", serverAddr);
                properties.put("namespace", this.nameSpace); // 可选，命名空间ID
                properties.put("username", this.username);
                properties.put("password", this.password);
                return NamingFactory.createNamingService(properties);
            } catch (NacosException e) {
                throw new RuntimeException("创建 Nacos 命名服务失败", e);
            }
        });
    }

    public String getToken(String accessToken) {

        if (StrUtil.isBlank(accessToken)) {
            Easy4jContext context = Easy4j.getContext();
            Optional<Object> threadHashValue = context.getThreadHashValue(SysConstant.X_ACCESS_TOKEN, SysConstant.X_ACCESS_TOKEN);
            return threadHashValue.map(Convert::toStr).orElse(null);
        }
        return accessToken;

    }

    /**
     * 调用远程服务（GET 请求）
     *
     * @param serviceName nacos注册服务名
     * @param group       nacos组
     * @param path        请求路径
     * @param params      请求参数
     * @param accesstoken 访问token
     * @return 响应结果
     */
    public String get(
            String serviceName,
            String group,
            String path,
            Map<String, Object> params,
            String accesstoken
    ) {
        try {
            Instance instance = selectInstance(serviceName, group);
            String url = buildUrl(instance, path, params);
            HttpHeaders httpHeaders = new HttpHeaders();
            initHeader(httpHeaders, accesstoken);
            HttpEntity<Object> objectHttpEntity = new HttpEntity<>(httpHeaders);
            ResponseEntity<String> exchange = restTemplate.exchange(
                    url,
                    HttpMethod.GET,
                    objectHttpEntity,
                    String.class
            );
            return exchange.getBody();
        } catch (Exception e) {
            throw new RuntimeException("调用服务失败", e);
        }
    }


    /**
     * 统一返回字符串
     * 增加直接指定origin这种情况
     * @param invokeDto
     * @return
     */
    public String exeMethod(NacosInvokeDto invokeDto) {
        try {
            String serverName = invokeDto.getServerName();
            String path = invokeDto.getPath();
            HttpMethod method = invokeDto.getMethod();
            if (method == null) {
                throw new EasyException("method is not null");
            }
            if (StrUtil.isBlank(path)) {
                throw new EasyException("path is not null");
            }
            if (StrUtil.isBlank(serverName)) {
                throw new EasyException("serverName is not null");
            }
            path = StrUtil.addPrefixIfNot(path, SP.SLASH);
            Object body = invokeDto.getBody();
            String accessToken = invokeDto.getAccessToken();
            boolean resetHeader = invokeDto.isResetHeader();
            HttpHeaders httpHeaders = invokeDto.getHttpHeaders();
            Map<String, Object> paramMap = invokeDto.getParamMap();
            String origin = StrUtil.removeSuffix(StrUtil.trimToNull(invokeDto.getOrigin()), SP.SLASH);
            String url = null;
            if (StrUtil.isBlank(origin)) {
                Instance instance = selectInstance(serverName, invokeDto.getGroup());
                url = buildUrl(instance, path, paramMap);
            } else {
                url = origin + path;
            }
            if (httpHeaders == null) {
                httpHeaders = new HttpHeaders();
            }
            if (!resetHeader) {
                initHeader(httpHeaders, accessToken);
            }
            MediaType contentType = httpHeaders.getContentType();
            if (contentType == null) {
                if (body instanceof MultipartFile) {
                    httpHeaders.setContentType(MediaType.MULTIPART_FORM_DATA);
                } else {
                    // body自动序列化为json
                    if (invokeDto.isJson() && body != null) {
                        httpHeaders.setContentType(MediaType.APPLICATION_JSON);
                    } else {
                        // 默认 application/x-www-form-urlencoded
                        httpHeaders.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
                    }
                }
            }
            HttpEntity<Object> objectHttpEntity = null;
            if (body != null) {
                objectHttpEntity = new HttpEntity<>(body, httpHeaders);
            } else {
                objectHttpEntity = new HttpEntity<>(httpHeaders);
            }
            ResponseEntity<byte[]> exchange = restTemplate.exchange(
                    url,
                    method,
                    objectHttpEntity,
                    byte[].class
            );
            HttpHeaders headers = exchange.getHeaders();
            MediaType contentType1 = headers.getContentType();
            if (log.isDebugEnabled()) {
                log.debug(LogUtil.compact("res content type ->" + contentType1));
            }
            if (contentType1 != MediaType.APPLICATION_OCTET_STREAM) {
                byte[] body1 = exchange.getBody();

                if (body1 != null) {
                    String s = new String(body1, StandardCharsets.UTF_8);
                    if (log.isDebugEnabled()) {
                        log.debug(LogUtil.compact("res str is ->" + s));
                    }
                    return s;
                }
            } else {
                invokeDto.setResData(exchange.getBody());
            }
            return null;
        } catch (Exception e) {
            throw new RuntimeException("调用服务失败", e);
        }
    }

    /**
     * 简单get请求
     *
     * @param serviceName
     * @param group
     * @param path
     * @return
     */
    public String get(
            String serviceName,
            String group,
            String path
    ) {
        try {
            Instance instance = selectInstance(serviceName, group);
            String url = buildUrl(instance, path, null);
            HttpHeaders httpHeaders = new HttpHeaders();
            initHeader(httpHeaders, null);
            HttpEntity<Object> objectHttpEntity = new HttpEntity<>(httpHeaders);
            ResponseEntity<Object> exchange = restTemplate.exchange(
                    url,
                    HttpMethod.GET,
                    objectHttpEntity,
                    Object.class
            );
            return JacksonUtil.toJson(exchange.getBody());
        } catch (Exception e) {
            throw new RuntimeException("调用服务失败", e);
        }
    }

    /**
     * 简单get请求
     *
     * @param serviceName
     * @param group
     * @param path
     * @return
     */
    public String putJson(
            Object body,
            String serviceName,
            String group,
            String path
    ) {
        try {
            Instance instance = selectInstance(serviceName, group);
            String url = buildUrl(instance, path, null);
            HttpHeaders httpHeaders = new HttpHeaders();
            initHeader(httpHeaders, null);
            HttpEntity<Object> objectHttpEntity = new HttpEntity<>(body, httpHeaders);
            ResponseEntity<String> exchange = restTemplate.exchange(
                    url,
                    HttpMethod.PUT,
                    objectHttpEntity,
                    String.class
            );
            return exchange.getBody();
        } catch (Exception e) {
            throw new RuntimeException("调用服务失败", e);
        }
    }

    /**
     * 简单get请求
     *
     * @param serviceName
     * @param group
     * @param path
     * @return
     */
    public String delete(
            String serviceName,
            String group,
            String path
    ) {
        return delete(serviceName, group, path, null);
    }

    public String delete(
            String serviceName,
            String group,
            String path,
            String accessToken
    ) {
        try {
            Instance instance = selectInstance(serviceName, group);
            String url = buildUrl(instance, path, null);
            //Map<String, Object> objectObjectHashMap = Maps.newHashMap();
            //objectObjectHashMap.put(SysConstant.X_ACCESS_TOKEN, getToken(accessToken));
            //MultiValueMap<String, String> multiValueMap = toMultiValueMap(objectObjectHashMap);
            HttpHeaders httpHeaders = new HttpHeaders();
            initHeader(httpHeaders, accessToken);
            HttpEntity<Object> objectHttpEntity = new HttpEntity<>(httpHeaders);
            ResponseEntity<String> exchange = restTemplate.exchange(
                    url,
                    HttpMethod.DELETE,
                    objectHttpEntity,
                    String.class
            );
            return exchange.getBody();
        } catch (Exception e) {
            throw new RuntimeException("调用服务失败", e);
        }
    }


    /**
     * 调用远程服务（POST 请求 - 表单参数）
     *
     * @param serviceName 服务名
     * @param group       组
     * @param path        请求路径
     * @param params      请求参数
     * @return 响应结果
     */
    public String postForm(
            String serviceName,
            String group,
            String path,
            Map<String, Object> params,
            String accessToken
    ) {
        try {
            Instance instance = selectInstance(serviceName, group);
            String url = buildUrl(instance, path, null);

            // 设置表单头
            HttpHeaders headers = new HttpHeaders();
            initHeader(headers, accessToken);
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

            // 转换参数
            MultiValueMap<String, String> formParams = new LinkedMultiValueMap<>();
            if (params != null) {
                params.forEach((key, value) -> formParams.add(key, value.toString()));
            }

            HttpEntity<MultiValueMap<String, String>> request = new HttpEntity<>(formParams, headers);
            ResponseEntity<String> response = restTemplate.postForEntity(url, request, String.class);

            return response.getBody();
        } catch (Exception e) {
            throw new RuntimeException("调用服务失败", e);
        }
    }

    /**
     * 调用远程服务（POST 请求 - JSON 参数）
     *
     * @param serviceName 服务名
     * @param group       组
     * @param path        请求路径
     * @param body        请求体
     * @param accessToken 请求token
     * @return 响应结果
     */
    public String postJson(
            String serviceName,
            String group,
            String path,
            Object body,
            String accessToken
    ) {
        try {
            Instance instance = selectInstance(serviceName, group);
            String url = buildUrl(instance, path, null);

            // 设置 JSON 头
            HttpHeaders headers = new HttpHeaders();
            initHeader(headers, accessToken);
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set(SysConstant.X_ACCESS_TOKEN, getToken(accessToken));

            HttpEntity<Object> request = new HttpEntity<>(body, headers);
            ResponseEntity<String> response = restTemplate.postForEntity(url, request, String.class);

            return response.getBody();
        } catch (Exception e) {
            throw new RuntimeException("调用服务失败", e);
        }
    }

    private void initHeader(HttpHeaders headers, String accessToken) {
        //headers.setContentType(MediaType.APPLICATION_JSON);
        PublicHeaders.initHeader(headers);
        headers.set(SysConstant.X_ACCESS_TOKEN, getToken(accessToken));
    }

    /**
     * 选择一个服务实例（简单随机策略）
     */
    private Instance selectInstance(String serviceName, String groupName) throws NacosException {
        if (StrUtil.isBlank(groupName)) {
            groupName = this.group;
        }
        List<Instance> instances = ListTs.newArrayList();
        String dUrl = Easy4j.getProperty("feign." + SP.DOT + serviceName + SP.DOT + groupName + SP.DOT + SP.URL);
        if (StrUtil.isNotBlank(dUrl)) {
            try {
                Instance instance = new Instance();
                if (!StrUtil.startWith(dUrl, "http://") && !StrUtil.startWith(dUrl, "https://")) {
                    dUrl = "http://" + dUrl;
                }
                URL uri = new URL(dUrl);
                String host = uri.getHost();
                instance.setIp(host);
                instance.setPort(uri.getPort());
                instances.add(instance);
            } catch (Exception e) {
                log.error("地址解析异常", e);
                throw new NacosException(NacosException.CLIENT_ERROR, e);
            }
        } else {
            NamingService namingService = getNamingService();
            instances = namingService.selectInstances(serviceName, groupName, true);
        }

        if (instances == null || instances.isEmpty()) {
            throw new RuntimeException("找不到可用的服务实例: " + serviceName);
        }

        // 简单随机负载均衡
        Random random = new Random();
        return instances.get(random.nextInt(instances.size()));
    }

    /**
     * 构建请求 URL
     */
    private String buildUrl(Instance instance, String path, Map<String, Object> params) {
        String baseUrl = String.format(enableHttps ? "https" : "http" + "://%s:%d", instance.getIp(), instance.getPort());
        URI uri = UriComponentsBuilder.fromUriString(baseUrl + path)
                .queryParams(toMultiValueMap(params))
                .build()
                .toUri();
        return uri.toString();
    }

    /**
     * 将 Map 转换为 MultiValueMap
     */
    private MultiValueMap<String, String> toMultiValueMap(Map<String, Object> params) {
        MultiValueMap<String, String> result = new LinkedMultiValueMap<>();
        if (params != null) {
            params.forEach((key, value) -> {
                if (value != null) {
                    result.add(key, value.toString());
                }
            });
        }
        return result;
    }

    public static volatile NamingServerInvoker HOLDER = null;

    public static NamingServerInvoker createByEnv(RestTemplate restTemplate) {
        if (HOLDER == null) {
            synchronized (NamingServerInvoker.class) {
                if (HOLDER == null) {
                    NacosPropetiesParse build = NacosPropetiesParse.build(null, false);
                    String nacosDiscoveryUrl = build.getNacosDiscoveryUrl();
                    String nacosDiscoveryNameSpace = build.getNacosDiscoveryNameSpace();
                    String nacosDiscoveryUsername = build.getNacosDiscoveryUsername();
                    String nacosDiscoveryPassword = build.getNacosDiscoveryPassword();
                    HOLDER = new NamingServerInvoker(
                            nacosDiscoveryNameSpace,
                            nacosDiscoveryUrl,
                            nacosDiscoveryUsername,
                            nacosDiscoveryPassword,
                            restTemplate
                    );
                }
            }
        }
        return HOLDER;
    }

    @Override
    public String get(NacosInvokeDto nacosInvokeDto) {
        String group1 = nacosInvokeDto.getGroup();
        Map<String, Object> paramMap = nacosInvokeDto.getParamMap();
        String accessToken = nacosInvokeDto.getAccessToken();
        String path = nacosInvokeDto.getPath();
        String serverName = nacosInvokeDto.getServerName();

        if (StrUtil.isNotBlank(accessToken)) {
            return get(serverName, group1, path, paramMap, accessToken);
        } else {
            return get(serverName, group1, path);
        }
    }

    @Override
    public String post(NacosInvokeDto nacosInvokeDto) {
        String group1 = nacosInvokeDto.getGroup();
        Map<String, Object> paramMap = nacosInvokeDto.getParamMap();
        String accessToken = nacosInvokeDto.getAccessToken();
        Object body = nacosInvokeDto.getBody();
        String path = nacosInvokeDto.getPath();
        String serverName = nacosInvokeDto.getServerName();
        if (nacosInvokeDto.isJson()) {
            return postJson(serverName, group1, path, body, accessToken);
        } else {
            return postForm(serverName, group1, path, paramMap, accessToken);
        }
    }

    @Override
    public String put(NacosInvokeDto nacosInvokeDto) {
        String group1 = nacosInvokeDto.getGroup();
        Object body = nacosInvokeDto.getBody();
        String path = nacosInvokeDto.getPath();
        String serverName = nacosInvokeDto.getServerName();
        if (nacosInvokeDto.isJson()) {
            return putJson(body, serverName, group1, path);
        }
        return null;
    }

    @Override
    public String delete(NacosInvokeDto nacosInvokeDto) {
        String group1 = nacosInvokeDto.getGroup();
        String accessToken = nacosInvokeDto.getAccessToken();
        String path = nacosInvokeDto.getPath();
        String serverName = nacosInvokeDto.getServerName();
        return delete(serverName, group1, path, accessToken);
    }

    @Override
    public String exe(NacosInvokeDto nacosInvokeDto) {
        return exeMethod(nacosInvokeDto);
    }

    @Override
    public void registerToContext(Easy4jContext easy4jContext) {
        // 不用代理 直接这样就行
        easy4jContext.register(createByEnv(SpringUtil.getBean(RestTemplate.class)));
    }
}