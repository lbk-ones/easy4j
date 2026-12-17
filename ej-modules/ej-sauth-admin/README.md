# ej-sauth-admin 身份与访问管理

管理页面和接口随 JAR 部署，复用 `ej-console` 的入口、认证和静态资源。仅引入 [ej-sauth](../ej-sauth/README.md) 时不含管理界面。

## 接入

配置数据源并引入以下模块。未导入 BOM 时显式指定与 Starter 相同的版本。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-console</artifactId>
</dependency>
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-sauth-admin</artifactId>
</dependency>
```

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.user-impl-type=default
easy4j.sauth.rbac-enabled=true
easy4j.sauth.session-storage-type=db
easy4j.sauth.token-use-cookie=false
easy4j.console.enabled=true
easy4j.console.username=${CONSOLE_USERNAME}
easy4j.console.password=${CONSOLE_PASSWORD}
```

使用内置用户表和 RBAC 时，从 `/e4j/console/index.html` 点「身份与访问管理」打开 `/e4j/console/tools/sauth/index.html`。外部账号或授权由对应系统维护。

**控制台账号拥有跨租户管理权。** 将入口限制在受信任的运维网络，配置独立凭据、HTTPS 并关闭敏感请求体与认证头的日志记录。业务用户的租户角色不会授予控制台登录权。管理接口由控制台认证保护，修改请求还需要同源 JSON 和 `X-Sauth-Admin: 1`。

## 首次使用

1. 新增并选定租户。编号为唯一正整数，系统从 1001 起推荐空闲值。
2. 在「资源权限」创建菜单、按钮或接口。例如编码 `order:read`、路径 `/example/sauth/orders`、权限组 `order`。分组和路径均可选已有值或新建。
3. 创建角色 `operator` 并分配权限。按名称、编码或权限组筛选。「全选当前列表」只影响可见项，保存后生效。
4. 新建成员（密码 12～128 位）或「加入已有账号」，分配角色后在业务应用登录。加入时才请求 `GET /api/sauth?tenantId=1002&view=joinable`，可按姓名或登录名查找，排除已删除账号与本租户成员（含停用）。
5. 「操作审计」显示本租户最近 100 条已提交变更。管理操作与审计同事务，任一授权编码无效均整批回滚。

### 机构、部门与成员

工号、职务、机构和部门按租户保存。

- 机构必填编码、名称、统一社会信用代码。信用代码校验 18 位字符，转大写后全库唯一。
- 批量维护可混合新增和编辑，保留未展示字段。每批最多 100 行、64 KiB，编码重复、信用代码冲突或校验失败均整批回滚。
- 上级部门须在同一机构，排除自身和后代。负责人须是本租户成员。停用机构或上级部门会影响下属成员的后续鉴权。
- 删除组织前先迁移成员和下级。移出负责人前先交接部门或应用。

### 应用及双向关联

在「应用管理」设置名称、编码、入口网址、负责人和说明。「关联对象」按成员、机构、部门、角色或资源分组保存。也可在对象行点「应用」或成员行的「更多操作 → 关联应用」，双向操作同一关系。

例如应用关联运营中心和 `order:read` 后，中心及下属部门成员可见入口，但仍须通过角色取得 `order:read` 才能读订单。负责人不自动获权，取消关联保留原角色。

### 字典和系统配置

- 「基础数据 → 字典管理」新建 `order.status`，点「维护」添加字典项。停用后业务端不再收到对应选项，删除前先清空字典项。
- 系统配置支持文本、数字、布尔和 JSON 对象，如 `orders.pageSize` 取数字 `20`。默认仅管理员可见，改为「租户登录用户」并启用后业务端才能按键读取。禁止录入凭据，审计不保存配置值。

### 扩展信息

RBAC 列表接受单个 JSON 对象，例如 `{"region":"华东"}`，压缩后至多 4096 个 UTF-8 字节，`{}` 清空。审计只读，在线会话由认证存储管理。

在「应用与权限 → 授权关系」按来源、目标和关系类型联动筛选，可从资源反查角色和应用。重置、切换租户或离开页面会清空筛选。可单独编辑关系扩展，重新分配时保留未变关系的扩展。

### 业务接口调试

在「接入调试 → API 文档」登录业务账号，可试调[九个接口](../ej-sauth/API.md)或下载 OpenAPI 3.0。令牌自动填入，凭据只存页面内存。切换租户须重新登录。登录、退出会真实创建、撤销会话，清空凭据不撤销会话。

### 菜单排序与会话详情

- 「资源权限 → 菜单排序」显示全部菜单。拖动立即提交并重排目标同级，向右降级、向左升级。可清空上级，不能选自身或后代。层级不授予权限。
- 「安全与审计 → 在线会话」只列有效数据库会话，可下线或查看身份、租户、IP、设备、客户端、登录、续期和过期时间。未上报设备、未续期对应项留空。
- 租户、成员、角色、资源、机构、部门、应用、字典、字典项和配置按排序号升序，同序按编号或编码。默认 0，允许负数。首次打开选首个租户。成员排序通过「更多操作」调整，仅影响本租户。角色和资源顺序同步到选择列表与身份接口，不改变授权和会话。

### 操作范围

账号为全局对象。停用成员、移出成员只影响当前租户，停用租户会清理其数据库会话。重置密码影响该账号的所有租户并撤销其全部数据库会话。删除角色或资源会清除相应授权关联。Redis、自定义会话以及外部 OAuth2 令牌由各自存储或签发方处理。

列表在浏览器内搜索和分页，管理接口按租户返回成员、角色、资源、关联及在线会话。大规模接入前应按实际租户规模评估快照体积。审计记录管理操作，不包含密码和访问令牌。

## 前端开发

React、TypeScript、Ant Design 和 Vite 源码在 [frontend](frontend/)。打包资源已提交，普通 Maven 构建无需安装 Node.js。修改页面后在仓库根目录执行以下命令并提交源码和生成资源。

```powershell
Set-Location ej-modules/ej-sauth-admin/frontend
npm ci
npm run build
```

入口卡片源码位于 [ej-console](../ej-console/frontend/src/main.tsx)。修改卡片后同样构建该模块的前端。完整启动和验证步骤参阅 [控制台示例](../../ej-texample/ej-console-example/README.md)。
