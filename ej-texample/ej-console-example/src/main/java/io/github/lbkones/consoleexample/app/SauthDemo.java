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
package io.github.lbkones.consoleexample.app;

import io.github.lbkones.sauthadmin.AccessManagement;
import io.github.lbkones.sauthadmin.AccessManagement.Command;
import io.github.lbkones.sauth.annotations.HasPermission;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/**
 * 只在权限演示配置下向独立内存库写入示例数据，使用和控制台相同的事务入口。
 * 启用单点登录时，订单、报表客户端的凭据仅交给同进程内的演示后端。
 */
@RestController
@Profile("sauth-demo & !sauth-client")
@ConditionalOnProperty(name = "easy4j.sauth.rbac-enabled", havingValue = "true")
public class SauthDemo implements CommandLineRunner {
    private final AccessManagement admin;
    private final ObjectProvider<SsoClientDemo> clients;

    /**
     * 注入当前应用的管理服务。
     *
     * @param admin 内置授权管理入口
     * @param clients 按开关装配的应用回调后端
     */
    public SauthDemo(AccessManagement admin, ObjectProvider<SsoClientDemo> clients) {
        this.admin = admin;
        this.clients = clients;
    }

    /**
     * 初始化两个租户与仅供本机体验的邮箱标识，同一账号在不同租户下持有不同角色和应用范围。
     *
     * @param args 启动参数，示例只读取固定的本地数据
     */
    @Override
    public void run(String... args) {
        if (!admin.snapshot(null).tenants().isEmpty()) return;
        for (long tenant : List.of(1001L, 1002L)) {
            var create = command(tenant, "createTenant");
            create.setSortOrder(tenant == 1001 ? 10 : 20);
            create.setDisplayName(tenant == 1001 ? "云杉科技" : "星河零售");
            admin.execute(create, "demo");
            directory(tenant);
            var resources = List.of("order:read", "order:edit", "workspace", "report:read", "member:read", "report:export");
            var names = List.of("查询订单", "编辑订单", "工作台", "报表中心", "成员目录", "导出报表");
            var types = List.of("api", "button", "menu", "menu", "menu", "button");
            for (int i = 0; i < resources.size(); i++) {
                var resource = command(tenant, "savePermission");
                resource.setCode(resources.get(i));
                resource.setSortOrder((i + 1) * 10);
                resource.setDisplayName(names.get(i));
                resource.setResourceType(types.get(i));
                resource.setGroupCode(resources.get(i).split(":")[0]);
                if (i == 3 || i == 4) resource.setParentCode("workspace");
                if (i == 0) resource.setResourcePath("/example/sauth/orders");
                admin.execute(resource, "demo");
            }
            role(tenant, 10, "admin", "租户管理员", Set.copyOf(resources));
            role(tenant, 20, "operator", "订单运营", Set.of("order:read", "order:edit"));
            role(tenant, 30, "analyst", "数据分析师", Set.of("report:read", "report:export"));
            role(tenant, 40, "viewer", "只读访客", Set.of("member:read"));
        }
        var accounts = List.of("lin", "chen", "luna", "zhou", "li", "sun", "he", "xu");
        var names = List.of("林晓雨", "陈宇航", "陆安然", "周一鸣", "李思远", "孙佳宁", "何远", "徐文静");
        var roles = List.of("admin", "operator", "analyst", "viewer");
        for (int i = 0; i < accounts.size(); i++) {
            var user = command(1001L, "createUser");
            user.setSortOrder((i + 1) * 10);
            user.setUsername(accounts.get(i));
            user.setDisplayName(names.get(i));
            user.setEmail(accounts.get(i) + "@example.org");
            user.setPassword("Easy4j-demo-2026");
            admin.execute(user, "demo");
            if (i < 3) {
                var join = command(1002L, "join");
                join.setSortOrder((i + 1) * 10);
                join.setUsername(accounts.get(i));
                admin.execute(join, "demo");
            }
        }
        for (long tenant : List.of(1001L, 1002L)) {
            int i = 0;
            for (var account : admin.snapshot(tenant).members()) {
                var edit = command(tenant, "editMember");
                edit.setUserId(account.getUserId());
                edit.setOrgCode("hq");
                edit.setDeptCode(i % 2 == 0 ? "ops" : "sales");
                edit.setStaffNo("E" + (1001 + i));
                edit.setJobTitle(i == 0 ? "业务负责人" : i % 2 == 0 ? "运营专员" : "客户经理");
                edit.setExtraJson("{\"office\":\"A 区\",\"onboarding\":{\"completed\":true}}");
                admin.execute(edit, "demo");
                var assign = command(tenant, "assignRoles");
                assign.setUserId(account.getUserId());
                assign.setGrants(Set.of(tenant == 1001 ? roles.get(i % roles.size()) : "viewer"));
                i++;
                admin.execute(assign, "demo");
            }
            var link = command(tenant, "linkTargets");
            link.setCode("orders");
            link.setTargetType("department");
            link.setGrants(Set.of("ops"));
            admin.execute(link, "demo");
            link.setTargetType("permission");
            link.setGrants(Set.of("order:read", "order:edit", "workspace", "member:read"));
            admin.execute(link, "demo");
            /*
             * 订单按部门开放，报表只对管理员和分析师可见，验证同一会话跨应用时仍重新授权。
             */
            if (clients.getIfAvailable() != null) {
                link.setCode("reports");
                link.setTargetType("role");
                link.setGrants(Set.of("admin", "analyst"));
                admin.execute(link, "demo");
                link.setTargetType("permission");
                link.setGrants(Set.of("report:read", "report:export"));
                admin.execute(link, "demo");
            }
        }
    }

    /**
     * 创建同编码但数据相互隔离的两套企业目录。两套客户端回调使用容器实际端口，示例信用代码仅用于本地测试。
     *
     * @param tenant 已初始化的演示租户
     */
    private void directory(long tenant) {
        var org = command(tenant, "saveOrganization");
        org.setCode("hq");
        org.setDisplayName(tenant == 1001 ? "云杉科技有限公司" : "星河零售有限公司");
        org.setShortName(tenant == 1001 ? "云杉科技" : "星河零售");
        org.setCreditCode(tenant == 1001 ? "91310000123456789A" : "91310000123456789B");
        org.setOrgType("有限责任公司");
        org.setLegalPerson("林晓雨");
        org.setAddress(tenant == 1001 ? "上海市浦东新区" : "杭州市西湖区");
        org.setExtraJson("{\"industry\":\"企业服务\",\"tags\":[\"总部\",\"示例\"]}");
        admin.execute(org, "demo");
        var dept = command(tenant, "saveDepartment");
        dept.setOrgCode("hq");
        dept.setCode("ops");
        dept.setDisplayName("运营中心");
        admin.execute(dept, "demo");
        dept.setParentCode("ops");
        dept.setCode("sales");
        dept.setDisplayName("客户服务部");
        admin.execute(dept, "demo");
        var app = command(tenant, "saveApplication");
        app.setCode("orders");
        app.setDisplayName("订单工作台");
        app.setDescription("订单管理与成员协作");
        var client = clients.getIfAvailable();
        if (client == null) {
            admin.execute(app, "demo");
        } else {
            client.register(admin, app);
            var reports = command(tenant, "saveApplication");
            reports.setCode("reports");
            reports.setDisplayName("报表中心");
            reports.setDescription("销售报表与数据分析");
            reports.setSortOrder(10);
            client.register(admin, reports);
        }
        var dict = command(tenant, "saveDictionary");
        dict.setCode("order.status");
        dict.setDisplayName("订单状态");
        admin.execute(dict, "demo");
        dict.setAction("saveDictItem");
        dict.setDictCode("order.status");
        dict.setCode("pending");
        dict.setDisplayName("待处理");
        dict.setItemValue("0");
        admin.execute(dict, "demo");
        dict.setCode("completed");
        dict.setDisplayName("已完成");
        dict.setItemValue("1");
        dict.setSortOrder(10);
        admin.execute(dict, "demo");
        var setting = command(tenant, "saveSetting");
        setting.setCode("orders.pageSize");
        setting.setDisplayName("订单列表每页条数");
        setting.setValueType("number");
        setting.setConfigValue(tenant == 1001 ? "20" : "50");
        setting.setPublished(1);
        admin.execute(setting, "demo");
    }

    /**
     * 创建演示角色并授予当前租户的资源。
     *
     * @param tenant 租户编号
     * @param sortOrder 展示顺序，数值越小越靠前
     * @param code 角色编码
     * @param name 展示名称
     * @param grants 权限编码集合
     */
    private void role(long tenant, int sortOrder, String code, String name, Set<String> grants) {
        var role = command(tenant, "saveRole");
        role.setSortOrder(sortOrder);
        role.setCode(code);
        role.setDisplayName(name);
        admin.execute(role, "demo");
        role.setAction("assignPermissions");
        role.setGrants(grants);
        admin.execute(role, "demo");
    }

    /**
     * 创建默认启用的管理指令。
     *
     * @param tenant 租户编号
     * @param action 操作名
     * @return 新的演示命令
     */
    private Command command(long tenant, String action) {
        var command = new Command();
        command.setTenantId(tenant);
        command.setAction(action);
        command.setActive(1);
        return command;
    }

    /**
     * 使用真实权限注解验证角色变更。
     *
     * @return 允许读取的示例订单
     */
    @GetMapping("/example/sauth/orders")
    @HasPermission("order:read")
    public List<String> orders() {
        return List.of("SO-2026-001", "SO-2026-002");
    }
}
