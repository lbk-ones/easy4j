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
package io.github.lbkones.sauth.controller;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.rbac.RbacService;
import io.github.lbkones.sauth.rbac.RbacTables.*;
import io.github.lbkones.pure.text.StrUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 内置 RBAC 的登录方只读接口。仅使用认证拦截器绑定的身份，不信任查询参数中的租户和成员编号。
 * 控制台维护数据和未发布配置不进入业务响应。控制器无会话状态，可跨请求复用。
 */
@RestController
@RequestMapping("/sauth")
public class RbacController {
    private final IDBAccess orm;
    private final RbacIdentity directory;

    /**
     * 绑定当前应用的 ORM 与租户服务。
     *
     * @param orm 应用数据库入口
     * @param rbac 内置租户权限服务
     */
    public RbacController(IDBAccess orm, RbacService rbac) {
        this.orm = orm;
        this.directory = new RbacIdentity(orm, rbac);
    }

    /**
     * 从拦截器读取身份，并验证其租户成员关系。
     *
     * @param request 已认证请求
     * @return 当前成员与组织链
     */
    private RbacIdentity.Context identity(HttpServletRequest request) {
        return directory.identity((OnlineUserInfo) request.getAttribute(OnlineUserInfo.class.getName()));
    }

    /**
     * 供业务应用展示的名称与编码。
     *
     * @param code 业务编码
     * @param name 显示名称
     */
    public record Label(String code, String name) {
    }

    /**
     * 当前成员的任职视图，不返回同账号在其他租户中的信息。
     *
     * @param tenantId 当前租户
     * @param username 登录账号
     * @param name 姓名
     * @param staffNo 工号，可为空
     * @param jobTitle 职务，可为空
     * @param organization 所属机构，可为空
     * @param departments 从直属部门向上的部门链
     */
    public record Profile(Long tenantId, String username, String name, String staffNo, String jobTitle,
                          Label organization, List<Label> departments) {
    }

    /**
     * 应用入口与当前用户在该应用中的有效资源。
     *
     * @param code 应用编码
     * @param name 应用名称
     * @param entryUrl 入口地址，可为空
     * @param permissions 应用资源与角色授权的交集
     * @param iconUrl 托管图标的固定相对地址，可为空
     * @param clientId 全局客户端标识，历史应用可为空
     * @param description 应用说明，可为空
     */
    public record AppView(String code, String name, String entryUrl, List<String> permissions,
                          String iconUrl, String clientId, String description) {
        /**
         * 保留原有构造方式，新字段为空。
         *
         * @param code 应用编码
         * @param name 应用名称
         * @param entryUrl 入口地址
         * @param permissions 有效权限列表
         */
        public AppView(String code, String name, String entryUrl, List<String> permissions) {
            this(code, name, entryUrl, permissions, null, null, null);
        }
    }

    /**
     * 供调用方构建导航的菜单。
     *
     * @param code 菜单权限编码
     * @param name 菜单名称
     * @param group 菜单分组
     * @param path 菜单路径
     * @param parentCode 可见上级菜单编码，根菜单或上级不可见时为空
     * @param sortOrder 同级排序号
     */
    public record Menu(String code, String name, String group, String path, String parentCode, Integer sortOrder) {
    }

    /**
     * 业务字典的可用选项。
     *
     * @param code 字典项编码
     * @param name 显示名称
     * @param value 业务值
     */
    public record Option(String code, String name, String value) {
    }

    /**
     * 显式发布的配置，调用方按声明类型解析文本。
     *
     * @param code 配置键
     * @param type 类型，支持 text、boolean、number 和 json
     * @param value 原始值
     */
    public record ConfigValue(String code, String type, String value) {
    }

    /**
     * 获取当前租户的任职信息。
     *
     * @param request 已认证请求
     * @return 当前成员的机构、部门及职务
     */
    @GetMapping("/profile")
    public EasyResult<Profile> profile(HttpServletRequest request) {
        return EasyResult.ok(directory.profile(identity(request)));
    }

    /**
     * 查询通过成员、机构、上级或直属部门、角色任一关系获得的应用入口。
     *
     * @param request 已认证请求
     * @return 启用且可见的应用与各自的权限编码
     */
    @GetMapping("/applications")
    public EasyResult<List<AppView>> applications(HttpServletRequest request) {
        return EasyResult.ok(directory.visibleApps(identity(request)));
    }

    /**
     * 获取登录后可展示的菜单。
     *
     * @param request 已认证请求
     * @param appCode 可选应用编码，提供时限制在可访问的应用资源内
     * @return 按资源排序的菜单
     */
    @GetMapping("/menus")
    public EasyResult<List<Menu>> menus(HttpServletRequest request,
                                        @RequestParam(name = "appCode", required = false) String appCode) {
        var identity = identity(request);
        /*
         * 应用范围或角色过滤后，未授权的上级不应出现在结果中。
         * 保留原来的扁平列表，缺少可见上级的子菜单作为根节点展示。
         */
        var allowed = new HashSet<>(directory.permissions(identity, appCode));
        var menus = new LinkedHashMap<String, Menu>();
        for (var item : identity.online().getAuthorityList()) {
            String code = item.getMenuCode();
            if (!item.isEnabled() || code == null || !allowed.contains(code)) continue;
            String parent = allowed.contains(item.getParentMenuCode()) ? item.getParentMenuCode() : null;
            menus.putIfAbsent(code, new Menu(code, item.getMenuName(), item.getGroup(), item.getPath(),
                    parent, item.getOrder()));
        }
        /*
         * 移动后不同层级的排序号可以重叠。按查询顺序收集同级节点，
         * 通过显式栈输出父节点优先的列表，避免深层导航递归占用调用栈。
         */
        var children = new HashMap<String, List<Menu>>();
        for (Menu menu : menus.values()) {
            children.computeIfAbsent(menu.parentCode(), key -> new ArrayList<>()).add(menu);
        }
        var result = new ArrayList<Menu>();
        var pending = new ArrayDeque<>(children.getOrDefault(null, List.of()));
        while (!pending.isEmpty()) {
            var menu = pending.removeFirst();
            result.add(menu);
            var branch = children.getOrDefault(menu.code(), List.of());
            for (int i = branch.size() - 1; i >= 0; i--) {
                pending.addFirst(branch.get(i));
            }
        }
        return EasyResult.ok(result);
    }

    /**
     * 查询指定权限是否可用，供前端决定控件显示，业务接口仍需独立鉴权。
     *
     * @param request 已认证请求
     * @param permission 要检查的权限编码
     * @param appCode 可选的应用范围
     * @return 不可见应用及未知权限均返回 false
     */
    @GetMapping("/check")
    public EasyResult<Boolean> check(HttpServletRequest request, @RequestParam("permission") String permission,
                                     @RequestParam(name = "appCode", required = false) String appCode) {
        return EasyResult.ok(directory.permissions(identity(request), appCode).contains(permission));
    }

    /**
     * 查询当前租户已启用的字典项。
     *
     * @param request 已认证请求
     * @param code 字典编码
     * @return 字典不存在或停用时返回空列表
     */
    @GetMapping("/dictionaries")
    public EasyResult<List<Option>> dictionary(HttpServletRequest request, @RequestParam("code") String code) {
        Long tenant = identity(request).member().getTenantId();
        if (StrUtil.isBlank(code)) return EasyResult.ok(List.of());
        var dict = orm.queryOne(WhereBuild.get().eq("tenant_id", tenant).eq("active", 1)
                .eq("dict_code", code), Dictionary.class);
        if (dict == null) return EasyResult.ok(List.of());
        return EasyResult.ok(orm.query(WhereBuild.get().eq("tenant_id", tenant).eq("dict_code", code)
                        .eq("active", 1).asc("sort_order", "item_code"), DictItem.class).stream()
                .map(i -> new Option(i.getItemCode(), i.getDisplayName(), i.getItemValue())).toList());
    }

    /**
     * 按键读取当前租户显式发布的业务配置，禁止枚举内部配置。
     *
     * @param request 已认证请求
     * @param code 配置键
     * @return 已发布的配置
     * @throws EasyException 配置不可见或不存在时统一拒绝
     */
    @GetMapping("/settings")
    public EasyResult<ConfigValue> setting(HttpServletRequest request, @RequestParam("code") String code) {
        Long tenant = identity(request).member().getTenantId();
        if (StrUtil.isBlank(code)) throw new EasyException(BusCode.A00051);
        var setting = orm.queryOne(WhereBuild.get().eq("tenant_id", tenant)
                .eq("active", 1).eq("published", 1).eq("setting_code", code), Setting.class);
        if (setting == null) throw new EasyException(BusCode.A00051);
        return EasyResult.ok(new ConfigValue(setting.getSettingCode(), setting.getValueType(), setting.getConfigValue()));
    }

}
