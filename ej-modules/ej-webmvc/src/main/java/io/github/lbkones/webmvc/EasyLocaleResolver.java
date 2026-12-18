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
package io.github.lbkones.webmvc;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.servlet.LocaleResolver;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 在 Servlet 请求进入时选择消息和校验使用的语言。
 * 单例只持有请求代理，不保存各请求的语言；线程上下文由 DispatcherServlet 在请求结束时恢复。
 *
 * @author bokun.li
 * @date 2023/11/23
 */
@Slf4j
public class EasyLocaleResolver implements LocaleResolver, InitializingBean {

    private static final String LANG = "lang";
    private static final Pattern LANGUAGE_TAG = Pattern.compile("[a-zA-Z]{2}([_-][a-zA-Z]{2})?");

    @Resource
    private HttpServletRequest request;

    /**
     * 注册完成后记录解析器启用状态，默认语言仍按请求所属的环境读取。
     */
    @Override
    public void afterPropertiesSet() throws Exception {
        log.debug("已启用 Easy4j 请求语言解析器");
    }

    /**
     * 在活跃的 Servlet 请求中按与 MVC 相同的规则读取语言。
     *
     * @return 当前请求的语言，始终非空
     */
    public Locale getLocal() {
        return resolveLocale(request);
    }

    /**
     * 优先使用有效的 lang 参数，其次是同名请求头，最后读取当前环境的默认语言。
     *
     * @param request 正在处理的非空请求，JSON 正文不参与语言协商
     * @return 选定的语言，配置无效时使用框架默认语言
     */
    @Override
    public Locale resolveLocale(HttpServletRequest request) {
        Locale locale = parseLocale(request.getParameter(LANG));
        if (locale == null) {
            locale = parseLocale(request.getHeader(LANG));
        }
        if (locale == null) {
            locale = parseLocale(Easy4j.getProperty(SysConstant.EASY4J_DEFAULT_I18N));
        }
        return locale != null ? locale : Locale.SIMPLIFIED_CHINESE;
    }

    /**
     * 兼容下划线和连字符分隔的语言地区标识，并将中英文短名映射到内置资源。
     *
     * @param value 可空的语言参数、请求头或配置值
     * @return 规范化的语言，空白或格式错误时返回 null，以便尝试下一来源
     */
    private Locale parseLocale(String value) {
        if (StrUtil.isBlank(value)) {
            return null;
        }
        String tag = value.trim();
        if (!LANGUAGE_TAG.matcher(tag).matches()) {
            return null;
        }
        if ("zh".equalsIgnoreCase(tag)) {
            return Locale.SIMPLIFIED_CHINESE;
        }
        if ("en".equalsIgnoreCase(tag)) {
            return Locale.US;
        }
        return Locale.forLanguageTag(tag.replace(SP.UNDERSCORE, SP.DASH));
    }

    /**
     * 兼容公共语言拦截器和应用主动切换语言的调用，变更只作用于当前请求线程。
     *
     * @param request 当前请求，用于识别拦截器触发的二次解析
     * @param response 可空的响应，不写入 Cookie
     * @param locale 无 lang 参数时显式指定的语言，传 null 时清除线程语言
     */
    @Override
    public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
        /*
         * 公共拦截器会把 en 解析成无地区的语言，还可能把空串解析成 null。
         * 沿用请求入口的优先级，保证路由匹配前后的错误消息使用同一套资源。
         */
        Locale selected = request.getParameter(LANG) == null ? locale : resolveLocale(request);
        if (!LocaleContextHolder.getLocale().equals(selected)) {
            LocaleContextHolder.setLocale(selected);
        }
    }
}
