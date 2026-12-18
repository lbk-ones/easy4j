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

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.IWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauthadmin.AccessManagement.Command;
import io.github.lbkones.sauth.oauth.OAuthClients;
import io.github.lbkones.sauth.rbac.RbacTables.*;
import io.github.lbkones.sauth.rbac.RbacTables.Dictionary;
import io.github.lbkones.pure.text.StrUtil;
import lombok.RequiredArgsConstructor;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static io.github.lbkones.common.header.CheckUtils.checkTrue;

/**
 * 管理单个租户的企业目录和应用关系。每次请求创建一个实例，写操作由管理入口持有租户锁和事务。
 * 不接受客户端指定表名、主键或其他行的租户编号。
 */
@RequiredArgsConstructor
public final class DirectoryAdmin {
    private final IDBAccess orm;
    private final Long tenant;

    /**
     * 管理页面所需的企业目录，所有列表均限定到同一租户。
     *
     * @param organizations 机构
     * @param departments 部门树的平铺节点
     * @param applications 应用
     * @param appLinks 应用关联的唯一数据源
     * @param dictionaries 字典目录
     * @param dictItems 字典值
     * @param settings 业务配置，含未发布项，仅控制台管理员可见
     */
    public record Directory(List<Organization> organizations, List<Department> departments,
                            List<Application> applications, List<AppLink> appLinks,
                            List<Dictionary> dictionaries, List<DictItem> dictItems, List<Setting> settings) {
    }

    /**
     * 以当前租户为每次查询的首个条件，构造器仅供一次调用使用。
     *
     * @return 带租户编号的可变条件
     */
    private IWhereBuild scope() {
        return WhereBuild.get().eq("tenant_id", tenant);
    }

    /**
     * 读取当前租户企业目录，脱敏后的应用关系在浏览器内按同一份数据双向展示。
     *
     * @return 以排序号及业务编码稳定排序的目录
     */
    Directory snapshot() {
        var apps = orm.query(scope().asc("sort_order", "app_code"), Application.class);
        apps.forEach(app -> app.setClientSecretHash(null));
        return new Directory(
                orm.query(scope().asc("sort_order", "org_code"), Organization.class),
                orm.query(scope().asc("sort_order", "dept_code"), Department.class),
                apps,
                orm.query(scope().asc("app_code", "target_type", "target_code"), AppLink.class),
                orm.query(scope().asc("sort_order", "dict_code"), Dictionary.class),
                orm.query(scope().asc("dict_code", "sort_order", "item_code"), DictItem.class),
                orm.query(scope().asc("sort_order", "setting_code"), Setting.class));
    }

    /**
     * 限制扩展字段为单个 JSON 对象，以 UTF-8 字节数保证各方言可存储。空值表示保留，清空请提交空对象。
     *
     * @param input 原始文本，允许为空
     * @return 去除无意义空白的 JSON 或空值
     * @throws IllegalArgumentException 结构或大小非法
     */
    static String json(String input) {
        if (input == null) return null;
        try {
            JsonNode node = JacksonUtil.getMapper().readerFor(JsonNode.class)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readValue(input);
            checkTrue(node == null || !node.isObject(), "扩展信息必须是 JSON 对象");
            String result = node.toString();
            checkTrue(result.getBytes(StandardCharsets.UTF_8).length > 4096, "扩展信息不能超过 4096 字节");
            return result;
        } catch (JacksonException malformed) {
            throw new IllegalArgumentException("扩展信息格式有误", malformed);
        }
    }

    /**
     * 维护目录定义和关系。批量操作全部在当前事务内执行，任意一行失败都回滚。
     *
     * @param c 管理入口已校验租户的命令
     * @param result 仅供当前管理员接收的一次性回执
     * @param icons 本次操作的图标变更
     * @return 可用于审计的业务标识，不包含配置内容和扩展信息
     */
    String execute(Command c, Map<String, Object> result, ApplicationIcons icons) {
        if ("batchOrganizations".equals(c.getAction())) {
            var rows = c.getOrganizations();
            checkTrue(rows == null || rows.isEmpty() || rows.size() > 100, "每批需要 1 至 100 个机构");
            var seen = new HashSet<String>();
            for (Command row : rows) {
                checkTrue(row == null || !seen.add(row.getCode())
                        || (row.getTenantId() != null && !tenant.equals(row.getTenantId())), "同批机构重复或租户不符");
                row.setExtraJson(json(row.getExtraJson()));
                validate(row);
                saveOrganization(row);
            }
            return "机构批量维护 " + rows.size();
        }
        if ("linkApps".equals(c.getAction()) || "linkTargets".equals(c.getAction())) {
            links(c);
            return c.getCode();
        }
        if ("linkExtra".equals(c.getAction())) {
            linkExtra(c);
            return c.getCode();
        }
        if (c.getAction().startsWith("save")) validate(c);
        else code(c.getCode());
        switch (c.getAction()) {
            case "saveOrganization" -> saveOrganization(c);
            case "saveDepartment" -> saveDepartment(c);
            case "saveApplication", "rotateAppSecret", "uploadIcon", "removeIcon" -> saveApplication(c, result, icons);
            case "saveDictionary" -> saveDictionary(c);
            case "saveDictItem" -> saveDictItem(c);
            case "saveSetting" -> saveSetting(c);
            case "deleteOrganization" -> {
                checkTrue(orm.queryOne(scope().eq("org_code", c.getCode()), Department.class) != null
                        || orm.queryOne(scope().eq("org_code", c.getCode()), Member.class) != null, "请先迁移部门和成员");
                unlink("organization", c.getCode());
                orm.delete(scope().eq("org_code", c.getCode()), Organization.class);
            }
            case "deleteDepartment" -> {
                checkTrue(orm.queryOne(scope().eq("parent_code", c.getCode()), Department.class) != null
                        || orm.queryOne(scope().eq("dept_code", c.getCode()), Member.class) != null, "请先迁移下级部门和成员");
                unlink("department", c.getCode());
                orm.delete(scope().eq("dept_code", c.getCode()), Department.class);
            }
            case "deleteApplication" -> {
                var app = orm.queryOne(scope().eq("app_code", c.getCode()), Application.class);
                if (app != null) icons.replace(app, false);
                orm.delete(scope().eq("app_code", c.getCode()), AppLink.class);
                orm.delete(scope().eq("app_code", c.getCode()), Application.class);
            }
            case "deleteDictionary" -> {
                checkTrue(orm.queryOne(scope().eq("dict_code", c.getCode()), DictItem.class) != null, "请先移除字典项");
                orm.delete(scope().eq("dict_code", c.getCode()), Dictionary.class);
            }
            case "deleteDictItem" -> {
                code(c.getDictCode());
                orm.delete(scope().eq("dict_code", c.getDictCode()).eq("item_code", c.getCode()), DictItem.class);
            }
            case "deleteSetting" -> orm.delete(scope().eq("setting_code", c.getCode()), Setting.class);
            default -> throw new IllegalArgumentException("未知操作");
        }
        return c.getCode();
    }

    /**
     * 校验业务标识，限制路径片段和复合索引的长度。
     *
     * @param value 必填的业务编码
     */
    private void code(String value) {
        checkTrue(value == null || !value.matches("[a-zA-Z0-9_.:-]{1,128}"), "请检查编码格式");
    }

    /**
     * 校验目录必填字段和可选状态，批量导入与单项维护复用相同约束。
     *
     * @param c 当前目录项
     */
    private void validate(Command c) {
        code(c.getCode());
        checkTrue(StrUtil.isBlank(c.getDisplayName()) || c.getDisplayName().length() > 256, "请检查名称");
        checkTrue(c.getActive() != null && c.getActive() != 1 && c.getActive() != 0, "请选择启停状态");
    }

    /**
     * 维护成员在本租户的任职信息，部门必须属于所选机构。
     *
     * @param c 包含完整归属信息的表单
     * @param member 即将持久化的当前租户成员
     */
    void placeMember(Command c, Member member) {
        if (StrUtil.isNotBlank(c.getOrgCode())) target("organization", c.getOrgCode());
        if (StrUtil.isNotBlank(c.getDeptCode())) {
            checkTrue(StrUtil.isBlank(c.getOrgCode()) || orm.queryOne(scope().eq("org_code", c.getOrgCode())
                    .eq("dept_code", c.getDeptCode()), Department.class) == null, "部门不属于所选机构");
        }
        checkTrue(c.getStaffNo() != null && c.getStaffNo().length() > 64
                || c.getJobTitle() != null && c.getJobTitle().length() > 128, "工号或职务过长");
        member.setOrgCode(StrUtil.isBlank(c.getOrgCode()) ? null : c.getOrgCode());
        member.setDeptCode(StrUtil.isBlank(c.getDeptCode()) ? null : c.getDeptCode());
        member.setStaffNo(c.getStaffNo());
        member.setJobTitle(c.getJobTitle());
        if (c.getExtraJson() != null) member.setExtraJson(c.getExtraJson());
    }

    /**
     * 按租户内业务编码保存机构，新增模式拒绝覆盖已有记录。
     *
     * @param c 当前机构的完整表单，省略排序、状态或扩展时保留原值
     */
    private void saveOrganization(Command c) {
        var key = scope().eq("org_code", c.getCode());
        var entity = orm.queryOne(key, Organization.class);
        checkTrue(c.isCreateOnly() && entity != null, "机构编码已存在");
        if (entity == null) entity = new Organization();
        String credit = c.getCreditCode() == null ? "" : c.getCreditCode().trim().toUpperCase(Locale.ROOT);
        checkTrue(!credit.matches("[0-9A-HJ-NPQRTUWXY]{18}"), "请输入 18 位统一社会信用代码");
        checkTrue(c.getShortName() != null && c.getShortName().length() > 128, "机构简称过长");
        checkTrue(c.getOrgType() != null && c.getOrgType().length() > 64, "机构类型过长");
        checkTrue(c.getLegalPerson() != null && c.getLegalPerson().length() > 100, "法定代表人过长");
        checkTrue(c.getContactName() != null && c.getContactName().length() > 100, "业务联系人过长");
        checkTrue(c.getPhone() != null && c.getPhone().length() > 48, "联系电话过长");
        checkTrue(c.getEmail() != null && c.getEmail().length() > 254, "联系邮箱过长");
        checkTrue(c.getAddress() != null && c.getAddress().length() > 512, "注册地址过长");
        entity.setTenantId(tenant);
        entity.setOrgCode(c.getCode());
        entity.setDisplayName(c.getDisplayName());
        entity.setCreditCode(credit);
        entity.setShortName(c.getShortName());
        entity.setOrgType(c.getOrgType());
        entity.setLegalPerson(c.getLegalPerson());
        entity.setContactName(c.getContactName());
        entity.setPhone(c.getPhone());
        entity.setEmail(c.getEmail());
        entity.setAddress(c.getAddress());
        if (c.getActive() != null) entity.setActive(c.getActive());
        if (c.getSortOrder() != null) entity.setSortOrder(c.getSortOrder());
        if (c.getExtraJson() != null) entity.setExtraJson(c.getExtraJson());
        /*
         * 全局唯一索引同时约束不同租户的并发写入。冲突时不透露已登记该代码的机构或租户。
         */
        if (entity.getOrgId() == null) orm.save(entity, Organization.class);
        else orm.update(entity, false, key, Organization.class);
    }

    /**
     * 按租户内业务编码保存部门，新增模式拒绝覆盖已有记录。
     *
     * @param c 当前部门的完整表单，省略排序、状态或扩展时保留原值
     */
    private void saveDepartment(Command c) {
        var key = scope().eq("dept_code", c.getCode());
        var entity = orm.queryOne(key, Department.class);
        checkTrue(c.isCreateOnly() && entity != null, "部门编码已存在");
        if (entity == null) entity = new Department();
        target("organization", c.getOrgCode());
        checkTrue(entity.getOrgCode() != null && !entity.getOrgCode().equals(c.getOrgCode()), "部门不能直接跨机构迁移");
        if (c.getLeaderId() != null) target("member", c.getLeaderId().toString());
        /*
         * 沿父链逐层验证机构并排除自身和环路，整条链在同一租户锁内读取。
         */
        String parent = c.getParentCode();
        var visited = new HashSet<String>();
        visited.add(c.getCode());
        while (StrUtil.isNotBlank(parent)) {
            checkTrue(!visited.add(parent), "上级部门不能是自身或下级");
            var node = orm.queryOne(scope().eq("dept_code", parent), Department.class);
            checkTrue(node == null || !c.getOrgCode().equals(node.getOrgCode()), "上级部门不属于当前机构");
            parent = node.getParentCode();
        }
        checkTrue(c.getOrgCode() != null && c.getOrgCode().length() > 128, "所属机构编码过长");
        checkTrue(c.getParentCode() != null && c.getParentCode().length() > 128, "上级部门编码过长");
        checkTrue(c.getPhone() != null && c.getPhone().length() > 48, "部门电话过长");
        entity.setTenantId(tenant);
        entity.setDeptCode(c.getCode());
        entity.setDisplayName(c.getDisplayName());
        entity.setOrgCode(c.getOrgCode());
        entity.setParentCode(c.getParentCode());
        entity.setLeaderId(c.getLeaderId());
        entity.setPhone(c.getPhone());
        if (c.getActive() != null) entity.setActive(c.getActive());
        if (c.getSortOrder() != null) entity.setSortOrder(c.getSortOrder());
        if (c.getExtraJson() != null) entity.setExtraJson(c.getExtraJson());
        if (entity.getDeptId() == null) orm.save(entity, Department.class);
        else orm.update(entity, false, key, Department.class);
    }

    /**
     * 按租户内业务编码保存应用，新增模式拒绝覆盖已有记录。
     *
     * @param c 登记表单、轮换请求或图标指令，省略回调及范围时保留原值
     * @param result 密钥或图标的本次回执，不能写入审计
     * @param icons 本次操作变更的文件
     */
    private void saveApplication(Command c, Map<String, Object> result, ApplicationIcons icons) {
        var key = scope().eq("app_code", c.getCode());
        var entity = orm.queryOne(key, Application.class);
        checkTrue(c.isCreateOnly() && entity != null, "应用编码已存在");
        if (!"saveApplication".equals(c.getAction())) {
            checkTrue(entity == null || !c.getCode().equals(entity.getAppCode()), "应用不存在");
            if ("rotateAppSecret".equals(c.getAction())) {
                result.put("clientSecret", OAuthClients.rotate(entity));
                result.put("clientId", entity.getClientId());
            } else {
                entity.setIconUrl(icons.replace(entity, "uploadIcon".equals(c.getAction())));
                result.put("iconUrl", entity.getIconUrl());
            }
            checkTrue(orm.update(entity, false, key, Application.class) != 1, "应用更新失败");
            return;
        }
        if (entity == null) {
            entity = new Application();
            result.put("clientSecret", OAuthClients.rotate(entity));
        }
        result.put("clientId", entity.getClientId());
        if (c.getRedirectUri() != null) {
            String redirect = c.getRedirectUri();
            checkTrue(StrUtil.isNotBlank(redirect) && !OAuthClients.validRedirect(redirect),
                    "回调地址需使用精确的 HTTPS 地址，本机回环调试可用 HTTP");
            entity.setRedirectUri(StrUtil.isBlank(redirect) ? null : redirect);
        }
        if (c.getAllowedScopes() != null || entity.getAllowedScopes() == null) {
            entity.setAllowedScopes(OAuthClients.scopes(StrUtil.blankToDefault(c.getAllowedScopes(), OAuthClients.PROFILE)));
        }
        if (c.getOwnerId() != null) target("member", c.getOwnerId().toString());
        if (StrUtil.isNotBlank(c.getEntryUrl())) {
            var uri = URI.create(c.getEntryUrl());
            checkTrue(uri.getHost() == null || !Set.of("http", "https").contains(uri.getScheme())
                    || uri.getUserInfo() != null, "应用入口需使用 HTTP 或 HTTPS 绝对地址");
        }
        checkTrue(c.getEntryUrl() != null && c.getEntryUrl().length() > 1024, "应用入口地址过长");
        checkTrue(c.getDescription() != null && c.getDescription().length() > 512, "应用简介过长");
        entity.setTenantId(tenant);
        entity.setAppCode(c.getCode());
        entity.setDisplayName(c.getDisplayName());
        entity.setEntryUrl(c.getEntryUrl());
        entity.setDescription(c.getDescription());
        entity.setOwnerId(c.getOwnerId());
        if (c.getActive() != null) entity.setActive(c.getActive());
        if (c.getSortOrder() != null) entity.setSortOrder(c.getSortOrder());
        if (c.getExtraJson() != null) entity.setExtraJson(c.getExtraJson());
        if (entity.getAppId() == null) {
            checkTrue(orm.save(entity, Application.class) == null, "应用创建失败");
        } else {
            checkTrue(orm.update(entity, false, key, Application.class) != 1, "应用更新失败");
        }
    }

    /**
     * 按租户内业务编码保存字典，新增模式拒绝覆盖已有记录。
     *
     * @param c 当前字典的完整表单，省略排序、状态或扩展时保留原值
     */
    private void saveDictionary(Command c) {
        var key = scope().eq("dict_code", c.getCode());
        var entity = orm.queryOne(key, Dictionary.class);
        checkTrue(c.isCreateOnly() && entity != null, "字典编码已存在");
        if (entity == null) entity = new Dictionary();
        checkTrue(c.getDescription() != null && c.getDescription().length() > 512, "字典用途过长");
        entity.setTenantId(tenant);
        entity.setDictCode(c.getCode());
        entity.setDisplayName(c.getDisplayName());
        entity.setDescription(c.getDescription());
        if (c.getActive() != null) entity.setActive(c.getActive());
        if (c.getSortOrder() != null) entity.setSortOrder(c.getSortOrder());
        if (c.getExtraJson() != null) entity.setExtraJson(c.getExtraJson());
        if (entity.getDictId() == null) orm.save(entity, Dictionary.class);
        else orm.update(entity, false, key, Dictionary.class);
    }

    /**
     * 按租户内业务编码保存字典项，新增模式拒绝覆盖已有记录。
     *
     * @param c 当前字典项的完整表单，省略排序、状态或扩展时保留原值
     */
    private void saveDictItem(Command c) {
        code(c.getDictCode());
        var key = scope().eq("item_code", c.getCode()).eq("dict_code", c.getDictCode());
        var entity = orm.queryOne(key, DictItem.class);
        checkTrue(c.isCreateOnly() && entity != null, "字典项编码已存在");
        if (entity == null) entity = new DictItem();
        checkTrue(orm.queryOne(scope().eq("dict_code", c.getDictCode()), Dictionary.class) == null, "字典不存在");
        checkTrue(StrUtil.isBlank(c.getItemValue()), "请填写字典值");
        checkTrue(c.getDictCode() != null && c.getDictCode().length() > 128, "所属字典编码过长");
        checkTrue(c.getItemValue() != null && c.getItemValue().length() > 1024, "字典值过长");
        entity.setTenantId(tenant);
        entity.setItemCode(c.getCode());
        entity.setDisplayName(c.getDisplayName());
        entity.setDictCode(c.getDictCode());
        entity.setItemValue(c.getItemValue());
        if (c.getActive() != null) entity.setActive(c.getActive());
        if (c.getSortOrder() != null) entity.setSortOrder(c.getSortOrder());
        if (c.getExtraJson() != null) entity.setExtraJson(c.getExtraJson());
        if (entity.getItemId() == null) orm.save(entity, DictItem.class);
        else orm.update(entity, false, key, DictItem.class);
    }

    /**
     * 按租户内业务编码保存系统配置，新增模式拒绝覆盖已有记录。
     *
     * @param c 当前系统配置的完整表单，省略排序、状态或扩展时保留原值
     */
    private void saveSetting(Command c) {
        var key = scope().eq("setting_code", c.getCode());
        var entity = orm.queryOne(key, Setting.class);
        checkTrue(c.isCreateOnly() && entity != null, "系统配置编码已存在");
        if (entity == null) entity = new Setting();
        checkTrue(StrUtil.isBlank(c.getConfigValue()) || c.getValueType() == null, "配置值或类型不能为空");
        switch (c.getValueType()) {
            case "boolean" -> checkTrue(!Set.of("true", "false").contains(c.getConfigValue()), "请选择布尔值");
            case "number" -> checkTrue(!c.getConfigValue().matches("-?(0|[1-9][0-9]*)([.][0-9]+)?"), "请填写十进制数");
            case "json" -> c.setConfigValue(json(c.getConfigValue()));
            case "text" -> { }
            default -> throw new IllegalArgumentException("未知配置类型");
        }
        checkTrue(c.getPublished() != null && c.getPublished() != 1
                && c.getPublished() != 0, "请确认配置发布范围");
        checkTrue(c.getConfigValue() != null && c.getConfigValue().length() > 2048, "配置值过长");
        checkTrue(c.getValueType() != null && c.getValueType().length() > 32, "配置类型过长");
        checkTrue(c.getDescription() != null && c.getDescription().length() > 512, "用途说明过长");
        entity.setTenantId(tenant);
        entity.setSettingCode(c.getCode());
        entity.setDisplayName(c.getDisplayName());
        entity.setConfigValue(c.getConfigValue());
        entity.setValueType(c.getValueType());
        if (c.getPublished() != null) entity.setPublished(c.getPublished());
        entity.setDescription(c.getDescription());
        if (c.getActive() != null) entity.setActive(c.getActive());
        if (c.getSortOrder() != null) entity.setSortOrder(c.getSortOrder());
        if (c.getExtraJson() != null) entity.setExtraJson(c.getExtraJson());
        if (entity.getSettingId() == null) orm.save(entity, Setting.class);
        else orm.update(entity, false, key, Setting.class);
    }

    /**
     * 验证关联目标归属，成员编号使用十进制规范形式，防止同一账号出现多种字符串键。
     *
     * @param type 允许的关联类别
     * @param key 本租户的业务编码或用户编号
     */
    private void target(String type, String key) {
        code(key);
        checkTrue(type == null, "请选择关联类别");
        Object row = switch (type) {
            case "organization" -> orm.queryOne(scope().eq("org_code", key), Organization.class);
            case "department" -> orm.queryOne(scope().eq("dept_code", key), Department.class);
            case "application" -> orm.queryOne(scope().eq("app_code", key), Application.class);
            case "member" -> {
                checkTrue(!key.matches("[1-9][0-9]*"), "成员编号无效");
                yield orm.queryOne(scope().eq("user_id", Long.valueOf(key)), Member.class);
            }
            case "permission" -> orm.queryOne(scope().eq("permission_code", key), Permission.class);
            case "role" -> orm.queryOne(scope().eq("role_code", key), Role.class);
            default -> null;
        };
        checkTrue(row == null, "关联对象不属于当前租户");
    }

    /**
     * 正向与逆向操作只替换当前维度的集合。保留未变动的关系及其扩展信息。
     *
     * @param c code 为当前对象，grants 为另一侧的完整选择
     */
    private void links(Command c) {
        boolean reverse = "linkApps".equals(c.getAction());
        String type = c.getTargetType();
        checkTrue(type == null || !Set.of("member", "organization", "department", "role", "permission").contains(type)
                || c.getGrants() == null, "请选择关联类型和目标");
        target(reverse ? type : "application", c.getCode());
        var pending = new HashSet<>(c.getGrants());
        var previous = orm.query(scope().eq("target_type", type)
                .eq(reverse ? "target_code" : "app_code", c.getCode()), AppLink.class);
        for (var old : previous) {
            if (!pending.remove(reverse ? old.getAppCode() : old.getTargetCode())) {
                orm.delete(scope().eq("app_link_id", old.getAppLinkId()), AppLink.class);
            }
        }
        for (String key : pending) {
            target(reverse ? "application" : type, key);
            var link = new AppLink();
            link.setTenantId(tenant);
            link.setAppCode(reverse ? key : c.getCode());
            link.setTargetType(type);
            link.setTargetCode(reverse ? c.getCode() : key);
            orm.save(link, AppLink.class);
        }
    }

    /**
     * 单独修改授权关联的扩展信息，禁止通过扩展操作创建授权。
     *
     * @param c 包含关联类型、两端业务键及扩展信息的命令
     */
    private void linkExtra(Command c) {
        code(c.getCode());
        code(c.getTargetCode());
        checkTrue(c.getExtraJson() == null || c.getTargetType() == null, "请选择关系和扩展信息");
        switch (c.getTargetType()) {
            case "userRole" -> {
                var key = scope().eq("user_id", Long.valueOf(c.getCode())).eq("role_code", c.getTargetCode());
                var link = orm.queryOne(key, UserRole.class);
                checkTrue(link == null, "成员授权不存在");
                link.setExtraJson(c.getExtraJson());
                orm.update(link, true, key, UserRole.class);
            }
            case "rolePermission" -> {
                var key = scope().eq("role_code", c.getCode()).eq("permission_code", c.getTargetCode());
                var link = orm.queryOne(key, RolePermission.class);
                checkTrue(link == null, "角色授权不存在");
                link.setExtraJson(c.getExtraJson());
                orm.update(link, true, key, RolePermission.class);
            }
            default -> {
                var key = scope().eq("app_code", c.getCode()).eq("target_type", c.getTargetType())
                        .eq("target_code", c.getTargetCode());
                var link = orm.queryOne(key, AppLink.class);
                checkTrue(link == null, "应用关联不存在");
                link.setExtraJson(c.getExtraJson());
                orm.update(link, true, key, AppLink.class);
            }
        }
    }

    /**
     * 负责人应先交接再移出当前租户，避免留下失效的直接关联。
     *
     * @param userId 本租户的有效用户编号
     */
    void unlinkMember(Long userId) {
        checkTrue(orm.queryOne(scope().eq("owner_id", userId), Application.class) != null
                || orm.queryOne(scope().eq("leader_id", userId), Department.class) != null, "请先移交应用或部门负责人");
        unlink("member", userId.toString());
    }

    /**
     * 删除业务对象时清理其应用关联，其他类别下的同名对象不受影响。
     *
     * @param type 目标类型
     * @param key 当前租户内的业务标识
     */
    void unlink(String type, String key) {
        orm.delete(scope().eq("target_type", type).eq("target_code", key), AppLink.class);
    }
}
