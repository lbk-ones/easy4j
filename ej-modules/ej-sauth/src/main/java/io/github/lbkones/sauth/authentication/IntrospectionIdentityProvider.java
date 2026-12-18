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
package io.github.lbkones.sauth.authentication;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Arrays;

/**
 * 单一授权服务器的 OAuth2 令牌内省客户端。按 RFC 7662 逐次校验访问令牌，
 * 使用受信端点返回的主体匹配唯一的本地账号。访问令牌不进入本地会话表。
 */
public final class IntrospectionIdentityProvider implements OAuth2IdentityProvider {
    private final RestClient client;
    private final SauthProperties.OAuth2 settings;
    private final IDBAccess orm;

    /**
     * 初始化限时的同一端点客户端，禁止跟随重定向转发凭据。
     *
     * @param settings 包含 HTTPS 内省地址、客户端凭据和受众的统一配置
     * @param orm 用于读取本地账号的 ORM
     */
    public IntrospectionIdentityProvider(SauthProperties.OAuth2 settings, IDBAccess orm) {
        this(settings, orm, createClient());
    }

    /**
     * 绑定主体映射所需的依赖，校验端点和客户端配置。
     *
     * @param settings 统一配置中的客户端和资源标识
     * @param orm 本地用户查询服务
     * @param transport 用于调用内省端点的客户端
     */
    IntrospectionIdentityProvider(SauthProperties.OAuth2 settings, IDBAccess orm, RestClient transport) {
        this.settings = settings;
        this.orm = orm;
        URI endpoint = URI.create(settings.getIntrospectionUri());
        Assert.state("https".equalsIgnoreCase(endpoint.getScheme()) && endpoint.getHost() != null
                        && !StrUtil.hasBlank(settings.getClientId(), settings.getClientSecret(), settings.getAudience()),
                "请配置 OAuth2 HTTPS 内省地址、客户端标识、密钥和受众");
        this.client = transport;
    }

    /**
     * 限制连接和响应等待时间，禁止将内省凭据转发至重定向地址。
     *
     * @return 供当前验证器复用的 HTTP 客户端
     */
    private static RestClient createClient() {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().requestFactory(factory).build();
    }

    /**
     * 发送客户端认证和表单令牌。远端异常、无效令牌和不唯一的映射均拒绝访问。
     * 发行方提供 tenant_id 时，仅接受正整数租户并绑定到本次返回的身份。
     *
     * @param token 请求中的访问令牌
     * @return 唯一匹配的本地账号，无法验证时返回空值
     */
    @Override
    public SecurityUser authenticate(String token) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("token", token);
        form.add("token_type_hint", "access_token");
        JsonNode claims;
        try {
            /*
             * 内省响应按提供方原始 JSON 读取，仅解析声明的身份字段。
             */
            var result = client.post().uri(settings.getIntrospectionUri())
                    .headers(headers -> headers.setBasicAuth(settings.getClientId(), settings.getClientSecret()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().toEntity(JsonNode.class);
            if (!result.getStatusCode().is2xxSuccessful()) return null;
            claims = result.getBody();
        } catch (RestClientException failure) {
            return null;
        }
        if (!accepts(claims, settings, SystemClock.now() / 1000L)) return null;
        String subject = claims.path("sub").stringValue();
        var users = orm.query("select * from sys_sec_user where map_code = ?", SecurityUser.class, subject);
        if (users.size() != 1 || !subject.equals(users.get(0).getMapCode())
                || Integer.valueOf(1).equals(users.get(0).getIsDeleted())) return null;
        var user = users.get(0);
        /*
         * 兼容没有租户声明的外部令牌。声明存在时禁止忽略格式错误或溢出的标识，
         * 否则调用方可能用请求头把受限身份降级成可任选租户的身份。
         */
        if (claims.has("tenant_id")) {
            var tenant = claims.path("tenant_id");
            String value = tenant.isIntegralNumber() ? tenant.toString() : tenant.stringValue("");
            if (!value.matches("[1-9][0-9]{0,18}")) return null;
            Long id = Convert.toLong(value, null);
            if (id == null || !id.toString().equals(value)) return null;
            user.setTenantId(id);
        }
        return user;
    }

    /**
     * 校验内省结果，受众可以是单个值或数组，作用域按完整单词匹配。
     *
     * @param claims 授权服务器响应，可为空
     * @param settings 本应用的受众和可选作用域
     * @param now 当前 Unix 秒数
     * @return 响应满足全部约束时为真
     */
    static boolean accepts(JsonNode claims, SauthProperties.OAuth2 settings, long now) {
        /*
         * Jackson 3 在节点类型不匹配时可能抛出异常。缺失或非文本声明按无效值处理，
         * 不将数字、布尔值等自动转成主体或受众标识。
         */
        if (claims == null || !claims.path("active").isBoolean() || !claims.path("active").booleanValue()
                || StrUtil.isBlank(claims.path("sub").stringValue(null))
                || (claims.has("exp") && (!claims.path("exp").canConvertToLong() || claims.path("exp").asLong() <= now))
                || (claims.has("nbf") && (!claims.path("nbf").canConvertToLong() || claims.path("nbf").asLong() > now))) return false;
        String scope = settings.getRequiredScope();
        if (StrUtil.isNotBlank(scope) && !Arrays.asList(claims.path("scope").stringValue("").split(" ")).contains(scope)) {
            return false;
        }
        var aud = claims.path("aud");
        if (!aud.isArray()) return settings.getAudience().equals(aud.stringValue(null));
        for (var value : aud) {
            if (settings.getAudience().equals(value.stringValue(null))) return true;
        }
        return false;
    }
}
