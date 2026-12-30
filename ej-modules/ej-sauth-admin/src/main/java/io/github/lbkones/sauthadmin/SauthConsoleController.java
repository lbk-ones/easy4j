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
package io.github.lbkones.sauthadmin;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.github.lbkones.context.api.storage.FileStorage;
import io.github.lbkones.sauth.login.LoginPolicy;
import io.github.lbkones.pure.system.SysConstant;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.common.utils.servletmvc.MethodType;
import io.github.lbkones.common.utils.servletmvc.UMapping;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DuplicateKeyException;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 仅由控制台 Servlet 注册，使用同一控制台管理员认证。控制器无状态，每次请求解析所属应用的服务。
 */
public class SauthConsoleController {
    /**
     * 仅为控制台补充可选功能状态，展开原快照字段，保持已有 JSON 结构。
     *
     * @param data 本次查询的租户快照
     * @param oauth2Enabled 当前认证端是否开启单点登录
     * @param iconsEnabled 当前上下文是否存在托管文件服务
     * @param passwordRule 创建和重置账号密码时生效的合并要求
     * @param apiPrefix 业务身份和租户接口在应用上下文内的前缀，默认空串
     */
    private record ConsoleSnapshot(@JsonUnwrapped AccessManagement.Snapshot data,
                                   boolean oauth2Enabled, boolean iconsEnabled, String passwordRule, String apiPrefix) {
    }

    /**
     * 获取当前租户的管理数据和实际启用的接入能力，避免在浏览器缓存成员和会话信息。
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
            /*
             * 存储模块可单独启用对象操作。只有已注册的文件接口才支持图标上传。
             */
            var settings = Easy4j.getSauthProperties();
            return new ConsoleSnapshot(service.snapshot(tenantId), settings.getOauth2().isServerEnabled(),
                    !Easy4j.getContext().getMapOfType(FileStorage.class).isEmpty(),
                    LoginPolicy.passwordRule(), settings.getApiPrefix());
        } catch (EasyException | NumberFormatException failure) {
            response.setStatus(400);
            return Map.of("message", "请检查用户存储配置或租户编号");
        }
    }

    /**
     * 固定管理路由限定允许的操作，禁止由请求正文切换处理器。
     */
    private enum Operation {
        COMMAND, CREATE_APPLICATION, CREATE_ORGANIZATION, GRANTS, USERS, DETAIL, ICON, POOL, POOL_CHANGE, POOL_AUDIT
    }

    /**
     * 提交完整的控制台管理指令。
     *
     * @param request 带控制台管理标记的同源请求
     * @param response 用于禁止缓存和报告状态
     * @return 受保护的操作结果或错误说明
     */
    @UMapping(url = "/api/sauth", method = MethodType.POST)
    public Object change(HttpServletRequest request, HttpServletResponse response) {
        return handle(request, response, Operation.COMMAND);
    }

    /**
     * 创建租户应用，编码已存在时拒绝覆盖，密钥只随本次响应返回。
     *
     * @param request 带控制台管理标记的同源请求
     * @param response 用于禁止缓存和报告状态
     * @return 受保护的操作结果或错误说明
     */
    @UMapping(url = "/api/sauth/applications", method = MethodType.POST)
    public Object createApplication(HttpServletRequest request, HttpServletResponse response) {
        return handle(request, response, Operation.CREATE_APPLICATION);
    }

    /**
     * 创建机构，拒绝以重复编码隐式修改已有资料。
     *
     * @param request 带控制台管理标记的同源请求
     * @param response 用于禁止缓存和报告状态
     * @return 受保护的操作结果或错误说明
     */
    @UMapping(url = "/api/sauth/organizations", method = MethodType.POST)
    public Object createOrganization(HttpServletRequest request, HttpServletResponse response) {
        return handle(request, response, Operation.CREATE_ORGANIZATION);
    }

    /**
     * 按用户、角色或应用替换选定关系的完整授权集合。
     *
     * @param request 带控制台管理标记的同源请求
     * @param response 用于禁止缓存和报告状态
     * @return 受保护的操作结果或错误说明
     */
    @UMapping(url = "/api/sauth/grants", method = MethodType.POST)
    public Object grants(HttpServletRequest request, HttpServletResponse response) {
        return handle(request, response, Operation.GRANTS);
    }

    /**
     * 在请求体中接收组合查询条件，避免在 URL 暴露联系方式。
     *
     * @param request 带控制台管理标记的同源请求
     * @param response 用于禁止缓存和报告状态
     * @return 受保护的操作结果或错误说明
     */
    @UMapping(url = "/api/sauth/users", method = MethodType.POST)
    public Object users(HttpServletRequest request, HttpServletResponse response) {
        return handle(request, response, Operation.USERS);
    }

    /**
     * 在当前租户按一个用户标识精确查询，返回角色和实时访问范围。
     *
     * @param request 带控制台管理标记的同源请求
     * @param response 用于禁止缓存和报告状态
     * @return 受保护的操作结果或错误说明
     */
    @UMapping(url = "/api/sauth/users/detail", method = MethodType.POST)
    public Object detail(HttpServletRequest request, HttpServletResponse response) {
        return handle(request, response, Operation.DETAIL);
    }

    /**
     * 分页查询全局账号。不接受租户过滤条件，未加入任何租户的账号仍可管理。
     *
     * @param request 控制台管理员发出的同源 JSON 请求
     * @param response 禁止缓存查询结果，并返回校验状态
     * @return 脱敏的账号分页或错误提示
     */
    @UMapping(url = "/api/sauth/pool", method = MethodType.POST)
    public Object pool(HttpServletRequest request, HttpServletResponse response) {
        return handle(request, response, Operation.POOL);
    }

    /**
     * 提交用户池管理指令，全局操作和审计一并提交。
     *
     * @param request 控制台管理员发出的同源 JSON 请求
     * @param response 禁止缓存并返回操作状态
     * @return 操作回执或错误提示
     */
    @UMapping(url = "/api/sauth/pool/change", method = MethodType.POST)
    public Object poolChange(HttpServletRequest request, HttpServletResponse response) {
        return handle(request, response, Operation.POOL_CHANGE);
    }

    /**
     * 独立查询用户池的全局审计记录，不混入任何单租户管理记录。
     *
     * @param request 控制台管理员发出的同源 JSON 请求
     * @param response 禁止缓存并返回查询状态
     * @return 最新的用户池变更或错误提示
     */
    @UMapping(url = "/api/sauth/pool/audit", method = MethodType.POST)
    public Object poolAudit(HttpServletRequest request, HttpServletResponse response) {
        return handle(request, response, Operation.POOL_AUDIT);
    }

    /**
     * 上传租户应用图标，接收受限的 PNG 或 JPEG 二进制内容。
     *
     * @param request 带控制台管理标记的同源请求
     * @param response 用于禁止缓存和报告状态
     * @return 图标的固定地址或错误说明
     */
    @UMapping(url = "/api/sauth/applications/icon", method = MethodType.POST)
    public Object icon(HttpServletRequest request, HttpServletResponse response) {
        return handle(request, response, Operation.ICON);
    }

    /**
     * 统一校验来源、媒体类型和请求上限。操作人取自已完成认证的控制台，不接受外部传入。
     *
     * @param request 控制台 Servlet 已鉴权的请求
     * @param response 失败时设置相应状态
     * @param operation 路由固定的业务操作
     * @return 操作回执或错误说明
     */
    private Object handle(HttpServletRequest request, HttpServletResponse response, Operation operation) {
        response.setHeader(SysConstant.CACHE_CONTROL, SysConstant.CACHE_NO_STORE);
        var service = Easy4j.currentApplicationContext().getBeanProvider(AccessManagement.class).getIfAvailable();
        String site = request.getHeader(SysConstant.SEC_FETCH_SITE);
        String media = request.getContentType() == null ? ""
                : request.getContentType().split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        boolean icon = operation == Operation.ICON;
        boolean accepted = icon ? Set.of("image/png", "image/jpeg").contains(media) : "application/json".equals(media);
        if (service == null || !"1".equals(request.getHeader("X-Sauth-Admin"))
                || (site != null && !"same-origin".equals(site)) || !accepted) {
            response.setStatus(403);
            return Map.of("message", "请通过当前应用的管理页面提交并检查内容类型");
        }
        try {
            int limit = icon ? ApplicationIcons.MAX_BYTES : 65536;
            byte[] bytes = request.getInputStream().readNBytes(limit + 1);
            if (bytes.length > limit) {
                response.setStatus(413);
                return Map.of("message", icon ? "图标超过 512 KiB" : "请求超过 64 KiB");
            }
            if (icon) {
                return service.uploadIcon(Long.valueOf(request.getParameter("tenantId")),
                        request.getParameter("code"), bytes, Easy4j.getConsoleProperties().getUsername());
            }
            var reader = JacksonUtil.getMapper().reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
            /*
             * 全局账号与成员指令禁止混用，严格拒绝 tenantId、权限和其他非用户池字段。
             */
            var strict = reader.with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
            if (operation == Operation.POOL) {
                return service.pool().list(strict.forType(UserPool.Query.class).readValue(bytes));
            }
            if (operation == Operation.POOL_AUDIT) {
                return service.pool().history(strict.forType(UserPool.History.class).readValue(bytes));
            }
            if (operation == Operation.USERS || operation == Operation.DETAIL) {
                AdminUsers.Filter filter = strict.forType(AdminUsers.Filter.class).readValue(bytes);
                return operation == Operation.USERS ? service.users().list(filter) : service.users().detail(filter);
            }
            /*
             * 查询接口不记录操作人。写入前再读取当前控制台账号，以便审计跟随配置刷新。
             */
            String operator = Easy4j.getConsoleProperties().getUsername();
            if (operation == Operation.POOL_CHANGE) {
                return service.pool().change(strict.forType(UserPool.Change.class).readValue(bytes), operator);
            }
            AccessManagement.Command command = reader.forType(AccessManagement.Command.class).readValue(bytes);
            CheckUtils.notNull(command, "command");
            if (operation == Operation.CREATE_APPLICATION || operation == Operation.CREATE_ORGANIZATION) {
                command.setCreateOnly(true);
                command.setAction(operation == Operation.CREATE_APPLICATION ? "saveApplication" : "saveOrganization");
            } else if (operation == Operation.GRANTS) {
                CheckUtils.checkTrue(command.getAction() == null
                        || !Set.of("assignRoles", "assignPermissions", "linkApps", "linkTargets").contains(command.getAction()),
                        "授权接口只接受角色、权限或应用授权");
            }
            return service.executeWithResult(command, operator);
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
