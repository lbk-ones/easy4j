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
package easy4j.module.sauth.admin;

import io.github.lbkones.pure.system.SysConstant;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.exception.EasyException;
import easy4j.infra.common.utils.json.JacksonUtil;
import easy4j.infra.common.utils.servletmvc.MethodType;
import easy4j.infra.common.utils.servletmvc.UMapping;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DuplicateKeyException;

import java.io.IOException;
import java.util.Map;

/**
 * 仅由控制台 Servlet 注册，使用同一控制台管理员认证。控制器无状态，每次请求解析所属应用的服务。
 */
public class SauthConsoleController {
    /**
     * 获取当前租户的管理数据，避免在浏览器缓存成员和会话信息。
     *
     * @param request 允许传入 tenantId，view 为 joinable 时仅返回该租户可加入的账号
     * @param response 当前响应
     * @return 页面数据、账号选项或错误说明
     */
    @UMapping(url = "/api/sauth", method = MethodType.GET)
    public Object snapshot(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(SysConstant.CACHE_CONTROL, SysConstant.CACHE_NO_STORE);
        var service = Easy4j.currentApplicationContext().getBeanProvider(AccessManagement.class).getIfAvailable();
        if (service == null) {
            response.setStatus(404);
            return Map.of("message", "请启用内置租户授权与控制台");
        }
        try {
            String tenant = request.getParameter("tenantId");
            Long tenantId = tenant == null ? null : Long.valueOf(tenant);
            if ("joinable".equals(request.getParameter("view"))) {
                return service.joinableAccounts(tenantId);
            }
            return service.snapshot(tenantId);
        } catch (EasyException | NumberFormatException failure) {
            response.setStatus(400);
            return Map.of("message", "请检查用户存储配置或租户编号");
        }
    }

    /**
     * 只允许带管理标记的同源 JSON 变更。操作账号取自已完成认证的控制台配置。
     *
     * @param request 包含管理命令的请求，正文最多 64 KB
     * @param response 用于设置失败状态
     * @return 操作结果，隐藏数据库和密码细节
     */
    @UMapping(url = "/api/sauth", method = MethodType.POST)
    public Object change(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(SysConstant.CACHE_CONTROL, SysConstant.CACHE_NO_STORE);
        var service = Easy4j.currentApplicationContext().getBeanProvider(AccessManagement.class).getIfAvailable();
        String site = request.getHeader(SysConstant.SEC_FETCH_SITE);
        if (service == null || !"1".equals(request.getHeader("X-Sauth-Admin"))
                || (site != null && !"same-origin".equals(site))
                || request.getContentType() == null
                || !"application/json".equalsIgnoreCase(request.getContentType().split(";", 2)[0].trim())) {
            response.setStatus(403);
            return Map.of("message", "请通过当前应用的管理页面提交");
        }
        try {
            byte[] bytes = request.getInputStream().readNBytes(65537);
            if (bytes.length > 65536) {
                response.setStatus(413);
                return Map.of("message", "请求超过 64 KB");
            }
            var command = JacksonUtil.getMapper().readerFor(AccessManagement.Command.class)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).<AccessManagement.Command>readValue(bytes);
            service.execute(command, Easy4j.getEjSysProperties().getConsole().getUsername());
            return Map.of("message", "操作成功");
        } catch (DuplicateKeyException duplicate) {
            response.setStatus(409);
            return Map.of("message", "账号、编码、统一社会信用代码或关联关系已经存在");
        } catch (EasyException problem) {
            response.setStatus(400);
            return Map.of("message", problem.getMessage());
        } catch (IOException | JacksonException | IllegalArgumentException problem) {
            response.setStatus(400);
            return Map.of("message", "请检查输入内容");
        }
    }
}
