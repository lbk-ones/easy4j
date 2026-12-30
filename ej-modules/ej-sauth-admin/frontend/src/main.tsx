/// <reference types="vite/client" />

import { useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { Alert, App, AutoComplete, Button, Checkbox, ConfigProvider, Descriptions, Modal, Dropdown, Empty, Form, Input,
  InputNumber, Radio, Select, Space, Table, Tooltip } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { ApartmentOutlined, AppstoreOutlined, ArrowLeftOutlined, AuditOutlined, BankOutlined,
  CheckCircleOutlined, DesktopOutlined, EllipsisOutlined, IdcardOutlined, FilterOutlined,
  PlusOutlined, ReloadOutlined, SearchOutlined, TeamOutlined,
  UserAddOutlined, UsergroupAddOutlined } from '@ant-design/icons';
import zhCN from 'antd/locale/zh_CN';
import { ApiOutlined, BookOutlined, BranchesOutlined, ClusterOutlined, ControlOutlined,
  GoldOutlined, LinkOutlined, ProfileOutlined } from '@ant-design/icons';
import easy4jLogo from '../../../../img/easy4j.svg?inline';
import { AppBindings, BatchOrganizations, EnterpriseFields, ExtraField, options, pretty,
  relationshipTypes, targetByPage, valueTypes } from './Enterprise';
import type { Target } from './Enterprise';
import { ApiWorkbench } from './ApiWorkbench';
import { api, endpoint, formatTime } from './adminApi';
import { UserPool } from './UserPool';
import { AppMark, CredentialReceipt, uploadIcon } from './ApplicationAccess';
import { MenuOrder, parentMenus } from './MenuOrder';
import './style.css';

const pages = {
  pool: { title: '用户池管理', icon: UsergroupAddOutlined, add: '' },
  members: { title: '成员管理', icon: TeamOutlined, add: 'createUser' },
  roles: { title: '角色管理', icon: IdcardOutlined, add: 'saveRole' },
  permissions: { title: '资源权限', icon: AppstoreOutlined, add: 'savePermission' },
  tenants: { title: '租户管理', icon: BankOutlined, add: 'createTenant' },
  organizations: { title: '机构管理', icon: GoldOutlined, add: 'saveOrganization' },
  departments: { title: '部门管理', icon: BranchesOutlined, add: 'saveDepartment' },
  applications: { title: '应用管理', icon: ClusterOutlined, add: 'saveApplication' },
  links: { title: '授权关系', icon: LinkOutlined, add: '' },
  dictionaries: { title: '字典管理', icon: BookOutlined, add: 'saveDictionary' },
  dictItems: { title: '字典项', icon: ProfileOutlined, add: 'saveDictItem' },
  settings: { title: '系统配置', icon: ControlOutlined, add: 'saveSetting' },
  api: { title: 'API 文档', icon: ApiOutlined, add: '' },
  sessions: { title: '在线会话', icon: DesktopOutlined, add: '' },
  audit: { title: '操作审计', icon: AuditOutlined, add: '' },
};
type Page = keyof typeof pages;
const navigation: {title: string; keys: Page[]}[] = [
  {title:'组织与成员', keys:['members','pool','organizations','departments','tenants']},
  {title:'应用与权限', keys:['applications','roles','permissions','links']},
  {title:'基础数据', keys:['dictionaries','dictItems','settings']},
  {title:'安全与审计', keys:['sessions','audit']},
  {title:'接入调试', keys:['api']},
];
export type Row = {
  children?: Row[];
  code: string; orgCode: string; deptCode: string; staffNo: string; jobTitle: string; parentCode: string;
  leaderId: number; ownerId: number; extraJson?: string; creditCode: string; shortName: string;
  entryUrl?: string; iconUrl?: string; clientId?: string; secretIssuedAt?: number; redirectUri?: string; allowedScopes?: string;
  appCode: string; targetType: Target; targetCode: string; dictCode: string; itemCode: string;
  settingCode: string; published: number; valueType: string; configValue: string; itemId: number;
  linkKey: string; linkType: string; sourceKind: Target | 'application'; destinationKind: Target;
  tenantId: number; username: string; usernameCn: string; userId: number; active: number; sortOrder: number;
  displayName: string; permissionCode: string; roleCode: string; groupCode?: string;
  resourcePath?: string; resourceType: string; operatorName: string; actionName: string; targetName: string;
  deviceId?: string; createTime?: string; lastUpdateTime?: string;
  createdAt: number; eventId: string; sessionId: number; ip?: string; userAgent?: string; expireTimeSeconds: number;
};
export type Snapshot = Record<Page, Row[]> & {
  appLinks: Row[];
  tenantId: number; userRoles: Row[]; rolePermissions: Row[]; databaseSessions: boolean;
  oauth2Enabled: boolean; iconsEnabled: boolean; passwordRule: string; apiPrefix?: string;
};
const actions: Record<string, string> = {
  saveOrganization: '保存机构', deleteOrganization: '删除机构', batchOrganizations: '批量维护机构',
  saveDepartment: '保存部门', deleteDepartment: '删除部门', editMember: '编辑成员',
  rotateAppSecret:'重新签发密钥', uploadIcon:'更新应用图标', removeIcon:'移除应用图标',
  saveApplication: '保存应用', deleteApplication: '删除应用', linkTargets: '关联对象', linkApps: '关联应用',
  saveDictionary: '保存字典', deleteDictionary: '删除字典', saveDictItem: '保存字典项', deleteDictItem: '删除字典项',
  saveSetting: '保存配置', deleteSetting: '删除配置', linkExtra: '编辑关系扩展',
  createTenant: '新增租户', editTenant: '编辑租户', createUser: '新增成员', join: '加入已有账号',
  sortMember: '调整成员排序', resetPassword: '重置密码', memberState: '更改成员状态', removeMember: '移出租户',
  assignRoles: '分配角色', saveRole: '保存角色', deleteRole: '删除角色', savePermission: '保存资源',
  moveMenu: '移动菜单', deletePermission: '删除资源', assignPermissions: '配置权限', revoke: '下线会话',
};
const types: Record<string, string> = { api: '接口', menu: '菜单', button: '按钮' };
const ids: Record<Page, keyof Row> = { pool:'userId', members: 'userId', roles: 'roleCode', permissions: 'permissionCode',
  organizations: 'orgCode', departments: 'deptCode', applications: 'appCode', links: 'linkKey',
  dictionaries: 'dictCode', dictItems: 'itemId', settings: 'settingCode', api:'code',
  sessions: 'sessionId', tenants: 'tenantId', audit: 'eventId' };
const pageKeys = Object.keys(pages) as Page[];
/**
 * 列表显示浏览器与操作系统，详情保留设备上报的完整原文。
 */
function clientName(agent?: string) {
  if (!agent) return '—';
  const browser = agent.match(/(Edg|Firefox|Chrome|Version|curl|PostmanRuntime)\/([\d.]+)/);
  const platform = ['Android', 'iPhone', 'iPad', 'Windows', 'Mac OS', 'Linux'].find(os => agent.includes(os));
  const name = agent.includes('Edg/') ? 'Edge' : browser?.[1] === 'Version' ? 'Safari' : browser?.[1];
  return [name ?? agent.split(' ')[0], platform].filter(Boolean).join(' · ');
}
const currentPage = (): Page => pageKeys.find(key => location.hash.split('?')[0] === '#' + key) ?? 'members';

function Status({ active }: { active: number }) {
  return <span className={'status ' + (Number(active) ? 'on' : '')}>{Number(active) ? '已启用' : '已停用'}</span>;
}

type Option = { value: string; label: string };

const uniqueOptions = (values: (string | undefined)[]): Option[] =>
  [...new Set(values)].filter((value): value is string => !!value).map(value => ({ value, label: value }));

const searchable = { optionFilterProp: 'label' };

const linkFields = [
  ['linkType', '关系类型'], ['source', '来源'], ['code', '来源标识'],
  ['destination', '关联对象'], ['targetCode', '目标标识'],
] as const;
type LinkField = typeof linkFields[number][0];
type LinkFilters = Partial<Record<LinkField, string>>;

/**
 * 每个条件的候选项只受其余条件限制，便于从任意一端反查授权，也允许直接替换当前选择。
 * 名称按对象类型和标识匹配，避免同名角色、成员或相同编码的不同对象串在一起。
 *
 * @param data 当前租户的完整授权快照
 * @param selected 已选择的条件，清空的条件不参与匹配
 * @return 过滤后的关系和每一列的可搜索候选项
 */
function filterLinks(data: Snapshot, selected: LinkFilters) {
  const labels = new Map<string, string>();
  for (const kind of ['application', ...Object.keys(relationshipTypes)] as (Target | 'application')[]) {
    const type = kind === 'application' ? '应用' : relationshipTypes[kind];
    for (const option of options(data, kind)) {
      labels.set(kind + ':' + option.value, type + ' · ' + option.label);
    }
  }
  const choices = new Map<LinkField, Map<string, string>>();
  for (const [field] of linkFields) choices.set(field, new Map());
  const rows = data.links.filter(item => {
    const values = {
      linkType: item.linkType, code: item.code, targetCode: item.targetCode,
      source: item.sourceKind + ':' + item.code,
      destination: item.destinationKind + ':' + item.targetCode,
    };
    const mismatches = linkFields.filter(([key]) => selected[key] && selected[key] !== values[key]);
    for (const [key] of linkFields) {
      if (mismatches.length && (mismatches.length > 1 || mismatches[0][0] !== key)) continue;
      const value = values[key];
      const label = key === 'source' || key === 'destination' ? labels.get(value) : value;
      choices.get(key)!.set(value, label ?? value);
    }
    return !mismatches.length;
  });
  return { rows, fields: linkFields.map(([key, label]) => ({
    key, label, options: Array.from(choices.get(key)!, ([value, label]) => ({ value, label })),
  })) };
}

/**
 * 授权时按名称、编码或权限组筛选。全选和取消只改变可见选项，保留其他分组的勾选。
 */
function Grants({ items, value = [], onChange }: {
  items: Row[]; value?: string[]; onChange?: (values: string[]) => void;
}) {
  const [text, setText] = useState('');
  const [group, setGroup] = useState<string>();
  const groups = uniqueOptions(items.map(item => item.groupCode));
  const matches = items.filter(item => (!group || group === item.groupCode)
    && [item.displayName, item.permissionCode, item.roleCode].join(' ').toLowerCase().includes(text.trim().toLowerCase()));
  const codes = matches.map(item => item.roleCode || item.permissionCode);
  const count = codes.filter(code => value.includes(code)).length;

  function toggle(keys: string[], checked: boolean) {
    const next = new Set(value);
    for (const key of keys) {
      if (checked) next.add(key);
      else next.delete(key);
    }
    onChange?.([...next]);
  }

  return <div className="grants">
    <div className="grant-search">
      <Input allowClear prefix={<SearchOutlined />} placeholder="搜索名称或编码" value={text}
        onChange={event => setText(event.target.value)} />
      {!!groups.length && <Select showSearch={searchable} allowClear placeholder="全部权限组"
        value={group} options={groups} onChange={setGroup} />}
    </div>
    <div className="grant-count">
      <Checkbox disabled={!codes.length} checked={!!codes.length && count === codes.length}
        indeterminate={count > 0 && count < codes.length} onChange={e => toggle(codes, e.target.checked)}>全选当前列表</Checkbox>
      <span>已选 {value.length} / {items.length}</span>
    </div>
    <div className="checks">
      {matches.map((item, index) => <Checkbox key={codes[index]} checked={value.includes(codes[index])}
        onChange={e => toggle([codes[index]], e.target.checked)}>
        {item.displayName}{!Number(item.active) && ' · 停用'}<small>{codes[index]}</small>
      </Checkbox>)}
    </div>
    {!matches.length && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE}
      description={items.length ? '没有匹配的选项' : '暂无可分配的选项'} />}
  </div>;
}

function Workspace() {
  const { message, modal } = App.useApp();
  const [page, setPage] = useState<Page>(currentPage);
  const [data, setData] = useState<Snapshot>();
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [keyword, setKeyword] = useState('');
  const [state, setState] = useState<number>();
  const [role, setRole] = useState<string>();
  const [extra, setExtra] = useState<string>();
  const [scope, setScope] = useState<string>();
  const [linkFilters, setLinkFilters] = useState<LinkFilters>({});
  const [action, setAction] = useState('');
  const [row, setRow] = useState<Row>();
  const [menuOrder, setMenuOrder] = useState(false);
  const [session, setSession] = useState<Row>();
  const menus = data?.permissions.filter(item => item.resourceType === 'menu') ?? [];
  const [person, setPerson] = useState<string>();
  const [category, setCategory] = useState<string>();
  const [group, setGroup] = useState<string>();
  const [accounts, setAccounts] = useState<Option[]>();
  const [joinName, setJoinName] = useState<string>();
  const [accountError, setAccountError] = useState('');
  const [form] = Form.useForm();
  const serial = useRef(0);
  const tenant = data?.tenantId;
  const selected = data?.tenants.find(t => t.tenantId === tenant);

  async function load(id?: number) {
    const request = ++serial.current;
    setLoading(true);
    setError('');
    try {
      const result = await api(endpoint + (id ? '?tenantId=' + id : ''));
      if (request === serial.current) {
        /*
         * IDE 会立即替换静态资源，旧 JVM 的 Spring 路由却要重启后才会更新。
         * 有租户时新版快照一定包含目录，不能将旧响应当成空目录继续提交或调试。
         */
        if (result.tenantId != null && !result.directory) {
          setData(undefined);
          setAction('');
          throw new Error('管理页面与后端版本不一致。请重新构建并重启当前应用，再点击右上角刷新。');
        }
        const links = [
          ...result.userRoles.map((r: Row) => ({...r, linkType:'成员 → 角色', code:String(r.userId),
            sourceKind:'member', destinationKind:'role', targetType:'userRole', targetCode:r.roleCode, linkKey:'u-' + r.userId + '-' + r.roleCode})),
          ...result.rolePermissions.map((r: Row) => ({...r, linkType:'角色 → 资源', code:r.roleCode,
            sourceKind:'role', destinationKind:'permission', targetType:'rolePermission', targetCode:r.permissionCode, linkKey:'r-' + JSON.stringify([r.roleCode,r.permissionCode])})),
          ...(result.directory?.appLinks ?? []).map((r: Row) => ({...r, linkType:'应用 → ' + relationshipTypes[r.targetType],
            sourceKind:'application', destinationKind:r.targetType, code:r.appCode, linkKey:'a-' + JSON.stringify([r.appCode,r.targetType,r.targetCode])})),
        ];
        setData({organizations:[], departments:[], applications:[], appLinks:[], dictionaries:[], dictItems:[],
          settings:[], ...result, ...result.directory, links});
        if (!result.tenantId && currentPage() !== 'pool') location.hash = 'tenants';
      }
    } catch (problem) {
      if (request === serial.current) setError((problem as Error).message);
    } finally {
      if (request === serial.current) setLoading(false);
    }
  }
  useEffect(() => {
    load();
    const change = () => { setPage(currentPage()); setAction(''); };
    window.addEventListener('hashchange', change);
    return () => window.removeEventListener('hashchange', change);
  }, []);
  function clearFilters() {
    setKeyword('');
    setState(undefined);
    setRole(undefined);
    setCategory(undefined);
    setPerson(undefined);
    setScope(undefined);
    setLinkFilters({});
    setGroup(undefined);
  }

  useEffect(() => {
    clearFilters();
    setMenuOrder(false);
    setSession(undefined);
    if (page === 'dictItems') setScope(new URLSearchParams(location.hash.split('?')[1]).get('dict') || undefined);
  }, [tenant, page]);
  useEffect(() => {
    if (action !== 'join' || !tenant) return;
    /*
     * 只在弹窗内加载候选账号。快速关闭或切换租户时丢弃上次请求的结果。
     */
    let current = true;
    api(endpoint + '?view=joinable&tenantId=' + tenant).then((users: Pick<Row, 'username' | 'usernameCn'>[]) => {
      if (current) setAccounts(users.map(user => ({
        label: user.usernameCn ? user.usernameCn + ' · @' + user.username : user.username,
        value: user.username,
      })));
    }).catch(problem => { if (current) setAccountError(problem.message); });
    return () => { current = false; };
  }, [action, tenant]);

  const memberRoles = (id: number) => {
    const assigned = new Set(data?.userRoles.filter(r => r.userId === id).map(r => r.roleCode));
    return data?.roles.filter(role => assigned.has(role.roleCode)).map(role => role.roleCode) ?? [];
  };
  const roleGrants = (code: string) => data?.rolePermissions.filter(r => r.roleCode === code).map(r => r.permissionCode) ?? [];
  const target = targetByPage[page];
  const objectCode = (record?: Row) => record ? String(page === 'dictItems' ? record.itemCode :
    page === 'links' ? record.code : record[ids[page]]) : undefined;
  function open(name: string, record?: Row, username?: string) {
    setJoinName(username);
    setAction(name);
    setRow(record);
    setAccounts(undefined);
    setAccountError('');
  }
  async function save(name: string, record?: Row, values: Record<string, unknown> = {}) {
    setSaving(true);
    try {
      if (name === 'batchOrganizations') {
        /*
         * Ant Design 只提交已挂载的列。按行取出载入时保存的来源标识，保留批量表格未展示的企业信息。
         */
        values.organizations = (values.organizations as Row[]).map((item, index) => {
          const existing = form.getFieldValue(['organizations', index, 'existing']);
          const original = existing && data?.organizations.find(org => org.orgCode === item.code);
          return { ...original, ...item, createOnly: !original };
        });
      }
      if ('extraJson' in values && !String(values.extraJson ?? '').trim()) values.extraJson = '{}';
      const {iconFile, ...fields} = values;
      const input = {
        tenantId: record?.tenantId ?? tenant, action: name, userId: record?.userId, sessionId: record?.sessionId,
        code: objectCode(record), createOnly: !record && name.startsWith('save'), dictCode: record?.dictCode,
        targetType: name === 'linkExtra' ? record?.targetType : target, targetCode: record?.targetCode, ...fields,
      };
      const receipt = await api(endpoint, input);
      if (receipt.clientSecret) {
        modal.info({title:'应用凭据',width:540,centered:true,mask:{closable:false},keyboard:false,
          content:<CredentialReceipt credentials={receipt} />,okText:'已保存，关闭'});
      }
      /*
       * 上传与应用登记是两个独立操作。登记成功后即使文件服务失败也必须展示一次性凭据。
       */
      try {
        if (name === 'saveApplication' && input.tenantId) {
          const code = String(values.code ?? record?.appCode);
          if (iconFile instanceof File) await uploadIcon(endpoint, input.tenantId, code, iconFile);
          if (iconFile === null && record?.iconUrl) {
            await api(endpoint, {action:'removeIcon',tenantId:input.tenantId,code});
          }
        }
        message.success('操作成功');
      } catch (uploadError) {
        modal.warning({title:'应用已保存，图标未更新',content:(uploadError as Error).message});
      }
      setAction('');
      await load(name === 'createTenant' ? Number(input.tenantId) : tenant);
    } catch (problem) {
      message.error((problem as Error).message);
    } finally {
      setSaving(false);
    }
  }
  function confirm(name: string, record: Row) {
    const toggle = name === 'memberState';
    const title = toggle ? (Number(record.active) ? '停用成员' : '启用成员') : actions[name];
    modal.confirm({ centered: true, title: title + ' · ' + (record.usernameCn || record.displayName || record.username),
      content: name === 'rotateAppSecret' ? '原密钥和原有 OAuth2 凭据将失效。请同步更新业务应用的后端配置。'
        : name.startsWith('delete') ? '相关授权关系将一并移除。' : '确认对当前租户执行此操作？',
      okText: '确认', cancelText: '取消', okButtonProps: { danger: !toggle || !!Number(record.active) },
      onOk: () => save(name, record, toggle ? { active: Number(record.active) ? 0 : 1 } : {}),
    });
  }
  const link = (name: string, record: Row, title = actions[name]) =>
    <Button type="link" onClick={() => open(name, record)}>{title}</Button>;
  const remove = (name: string, record: Row) =>
    <Button type="link" danger onClick={() => confirm(name, record)}>{name === 'revoke' ? '下线' : '删除'}</Button>;
  const status = { title: '状态', render: (_: unknown, item: Row) => <Status active={item.active} /> };
  const sortColumn = { title: '排序号', dataIndex: 'sortOrder', width: 90,
    sorter: (a: Row, b: Row) => a.sortOrder - b.sortOrder };
  const names = new Map<string, Map<string, string>>();
  function find(kind: Target | 'application', code?: string | number) {
    if (code == null) return '—';
    if (!names.has(kind)) {
      names.set(kind, new Map(options(data,kind).map(o => [o.value, o.label.split(' · ')[0]])));
    }
    return names.get(kind)?.get(String(code)) ?? code;
  }
  const appCount = (record: Row) => data?.appLinks.filter(l => page === 'applications'
    ? l.appCode === record.appCode : l.targetType === target && l.targetCode === objectCode(record)).length ?? 0;
  const appButton = (item: Row) => page === 'applications'
    ? link('linkTargets', item, '关联对象 (' + appCount(item) + ')')
    : link('linkApps', item, '应用 (' + appCount(item) + ')');
  const operations = (kind: string, apps = false) => ({
    title: '操作', width: apps ? 232 : 126, render: (_: unknown, item: Row) => <Space>
      {apps && appButton(item)}{link('save' + kind, item, '编辑')}{remove('delete' + kind, item)}
    </Space>,
  });
  const columns: Record<Page, ColumnsType<Row>> = {
    members: [
      { title: '成员', width: 174, render: (_, item, index) => <div className="person">
        <span className={'avatar tone' + (index % 5)}>{(item.usernameCn || item.username).slice(0, 1)}</span>
        <div><strong>{item.usernameCn || item.username}</strong><small>@{item.username}</small></div></div> },
      { title: '工号 / 职务', render: (_,item) => <div>{item.staffNo || '—'}<small className="block">{item.jobTitle}</small></div> },
      { title: '机构 / 部门', render: (_,item) => <div>{find('organization',item.orgCode)}
        <small className="block">{find('department',item.deptCode)}</small></div> },
      { title: '所属角色', render: (_, item) => memberRoles(item.userId).length ?
        memberRoles(item.userId).map(code => {
          const itemRole = data?.roles.find(r => r.roleCode === code);
          return <span className="pill" key={code}>{itemRole?.displayName || code}{!Number(itemRole?.active) && ' · 停用'}</span>;
        }) : <span className="muted">未分配</span> },
      sortColumn, status,
      { title: '操作', width: 186, render: (_, item) => <Space>{link('editMember',item,'编辑')}{link('assignRoles', item)}
        <Dropdown trigger={['click']} menu={{ items: [
          { key: 'linkApps', label: '关联应用 (' + appCount(item) + ')' },
          { key: 'sortMember', label: actions.sortMember },
          { key: 'memberState', label: Number(item.active) ? '停用成员' : '启用成员' },
          { key: 'resetPassword', label: '重置密码' },
          { key: 'removeMember', label: '移出租户', danger: true },
        ], onClick: ({ key }) => ['linkApps', 'resetPassword', 'sortMember'].includes(key) ? open(key, item) : confirm(key, item) }}>
          <Button type="text" aria-label="更多操作" icon={<EllipsisOutlined />} />
        </Dropdown></Space> },
    ],
    roles: [
      { title: '角色名称', dataIndex: 'displayName' }, { title: '角色编码', dataIndex: 'roleCode' },
      { title: '成员数', render: (_, item) => data?.userRoles.filter(r => r.roleCode === item.roleCode).length },
      { title: '权限数', render: (_, item) => roleGrants(item.roleCode).length }, sortColumn, status,
      { title: '操作', width: 262, render: (_, item) => <Space>{link('assignPermissions', item)}{appButton(item)}{link('saveRole', item, '编辑')}{remove('deleteRole', item)}</Space> },
    ],
    permissions: [
      { title: '资源名称', dataIndex: 'displayName' }, { title: '权限编码', dataIndex: 'permissionCode' },
      { title: '类型', render: (_, item) => <span className="pill">{types[item.resourceType]}</span> },
      { title: '上级菜单', render: (_, item) => item.resourceType === 'menu'
        ? menus.find(m => m.permissionCode === item.parentCode)?.displayName ?? '顶级菜单' : '—' },
      { title: '权限组', dataIndex: 'groupCode' }, { title: '资源路径', dataIndex: 'resourcePath', ellipsis: true }, sortColumn, status,
      operations('Permission', true),
    ],
    tenants: [
      { title: '租户名称', dataIndex: 'displayName' }, { title: '租户编号', dataIndex: 'tenantId' }, sortColumn, status,
      { title: '操作', render: (_, item) => <Space>{link('editTenant', item, '编辑')}
        <Button type="link" onClick={() => { load(item.tenantId); location.hash = 'members'; }}>查看成员</Button></Space> },
    ],
    organizations: [
      {title:'机构名称', render:(_,r) => <div>{r.displayName}<small className="block">{[r.orgCode, r.shortName].filter(Boolean).join(" · ")}</small></div>},
      {title:'统一社会信用代码', dataIndex:'creditCode', width:190},
      {title:'机构类型', dataIndex:'orgType'}, {title:'法定代表人', dataIndex:'legalPerson'},
      {title:'联系人', dataIndex:'contactName'}, {title:'联系电话', dataIndex:'phone'},
      sortColumn, status, operations('Organization',true),
    ],
    departments: [
      {title:'部门名称', dataIndex:'displayName', width:205}, {title:'部门编码', dataIndex:'deptCode'},
      {title:'所属机构', render:(_,r) => find('organization',r.orgCode)},
      {title:'上级部门', render:(_,r) => find('department',r.parentCode)},
      {title:'负责人', render:(_,r) => find('member',r.leaderId)},
      {title:'直属成员', render:(_,r) => data?.members.filter(m => m.deptCode === r.deptCode).length},
      sortColumn, status, operations('Department',true),
    ],
    applications: [
      {title:'应用名称',width:210,render:(_,r)=><div className="person"><AppMark item={r}/>
        <div><strong>{r.displayName}</strong><small>{r.appCode}</small></div></div>},
      {title:'入口地址',dataIndex:'entryUrl',ellipsis:true},
      {title:'OAuth2',width:145,render:(_,r)=><div>{r.redirectUri && r.clientId ? '已配置回调' : '未配置'}
        <small className="block">{r.allowedScopes || '—'}</small></div>},
      {title:'负责人',render:(_,r) => find('member',r.ownerId)}, {title:'说明',dataIndex:'description',ellipsis:true},
      sortColumn, status, {title:'操作',width:226,render:(_,r)=><Space>
        {appButton(r)}{link('saveApplication',r,'编辑')}
        <Dropdown trigger={['click']} menu={{items:[
          data?.oauth2Enabled ? {key:'visit',label:<a href={'../../../../oauth2/login?' + new URLSearchParams(
            r.clientId ? {client_id:r.clientId} : {app:r.appCode,tenant_id:String(tenant)}).toString()}
            target="_blank" rel="noreferrer">登录应用</a>,disabled:!Number(r.active) || !r.entryUrl} : null,
          {key:'rotate',label:r.clientId ? '重新签发密钥' : '签发密钥',onClick:()=>confirm('rotateAppSecret',r)},
          {key:'delete',label:'删除应用',danger:true,onClick:()=>confirm('deleteApplication',r)}
        ]}}><Button type="link" icon={<EllipsisOutlined/>} aria-label={'管理 '+r.displayName}/></Dropdown>
      </Space>},

    ],
    dictionaries: [
      {title:'字典名称',dataIndex:'displayName'}, {title:'字典编码',dataIndex:'dictCode'},
      {title:'说明',dataIndex:'description'},
      {title:'字典项',render:(_,r) => <Button type="link" onClick={() => {
        location.hash='dictItems?dict=' + encodeURIComponent(r.dictCode);
      }}>维护 ({data?.dictItems.filter(d => d.dictCode === r.dictCode).length})</Button>},
      sortColumn, status, operations('Dictionary'),
    ],
    dictItems: [
      {title:'字典',render:(_,r) => data?.dictionaries.find(d => d.dictCode === r.dictCode)?.displayName},
      {title:'选项名称',dataIndex:'displayName'}, {title:'选项编码',dataIndex:'itemCode'},
      {title:'字典值',dataIndex:'itemValue'}, sortColumn, status, operations('DictItem'),
    ],
    settings: [
      {title:'配置名称',dataIndex:'displayName'}, {title:'配置键',dataIndex:'settingCode'},
      {title:'值类型',render:(_,r) => valueTypes[r.valueType]}, {title:'配置值',dataIndex:'configValue',ellipsis:true},
      {title:'读取范围',render:(_,r) => Number(r.published) ? '租户登录用户' : '仅管理员'},
      sortColumn, status, operations('Setting'),
    ],
    links: [
      {title:'关系类型',dataIndex:'linkType'},
      {title:'来源',render:(_,r) => find(r.sourceKind, r.code)},
      {title:'来源标识',dataIndex:'code'},
      {title:'关联对象',render:(_,r) => find(r.destinationKind, r.targetCode)},
      {title:'目标标识',dataIndex:'targetCode'},
      {title:'操作',render:(_,r) => link('linkExtra',r,'编辑扩展')},
    ],
    pool: [],
    api: [],
    sessions: [
      { title: '登录账号', render: (_, item) => <div><strong>{item.usernameCn || item.username}</strong>
        <small className="block">@{item.username} · ID {item.userId}</small></div> },
      { title: '来源 IP', dataIndex: 'ip' },
      { title: '设备编号', render: (_, item) => item.deviceId || '—', ellipsis: true },
      { title: '客户端', dataIndex: 'userAgent', ellipsis: true, render: clientName },
      { title: '登录时间', dataIndex: 'createTime', render: formatTime, width: 180 },
      { title: '过期时间', dataIndex: 'expireTimeSeconds', render: formatTime, width: 180 },
      { title: '操作', width: 146, render: (_, item) => <Space>
        <Button type="link" onClick={() => setSession(item)}>详情</Button>{remove('revoke', item)}</Space> },
    ],
    audit: [
      { title: '操作时间', dataIndex: 'createdAt', render: formatTime },
      { title: '操作人', dataIndex: 'operatorName' },
      { title: '操作类型', render: (_, item) => actions[item.actionName] || item.actionName },
      { title: '操作对象', dataIndex: 'targetName' },
    ],
  };
  if (page !== 'api' && page !== 'sessions' && page !== 'pool') {
    columns[page].splice(page === 'audit' ? columns[page].length : columns[page].length - 1, 0, {
      title:'扩展信息', width:96, render: (_,item) => <Button type="link" onClick={() => setExtra(pretty(item.extraJson))}>
        {item.extraJson && item.extraJson !== '{}' ? '查看 JSON' : '{ }'}</Button>,
    });
  }
  const stats = [
    { key: 'members', title: '租户成员', icon: TeamOutlined },
    { key: 'roles', title: '角色', icon: IdcardOutlined },
    { key: 'permissions', title: '资源权限', icon: ApartmentOutlined },
    { key: 'sessions', title: '在线会话', icon: DesktopOutlined },
  ] as const;
  const groups = uniqueOptions((data?.permissions ?? []).map(item => item.groupCode));
  const paths = uniqueOptions((data?.permissions ?? []).map(item => item.resourcePath));
  const resourceTypes = Object.entries(types).map(([value, label]) => ({ value, label }));
  const categories = page === 'audit'
    ? uniqueOptions((data?.audit ?? []).map(item => item.actionName)).map(o => ({ ...o, label: actions[o.value] || o.value }))
    : resourceTypes;
  const people = uniqueOptions((data?.[page] ?? []).map(item => page === 'audit' ? item.operatorName : item.username));
  const relations = page === 'links' && data ? filterLinks(data, linkFilters) : undefined;
  const scopeOptions = page === 'dictItems' ? data?.dictionaries.map(d => ({value:d.dictCode, label:d.displayName}))
    : page === 'members' ? options(data, 'department') : page === 'departments' ? options(data, 'organization') : undefined;
  const rows = relations?.rows ?? (data?.[page] ?? []).filter(item => {
    if (scope && scope !== (page === 'dictItems'
      ? item.dictCode : page === 'members' ? item.deptCode : item.orgCode)) return false;
    if (state !== undefined && Number(item.active) !== state) return false;
    if (role && !memberRoles(item.userId).includes(role)) return false;
    if (category && category !== (page === 'audit' ? item.actionName : item.resourceType)) return false;
    if (group && group !== item.groupCode) return false;
    if (person && person !== (page === 'audit' ? item.operatorName : item.username)) return false;
    const fields = [...Object.values(item), actions[item.actionName], types[item.resourceType]];
    return fields.some(value => String(value ?? '').toLowerCase().includes(keyword.trim().toLowerCase()));
  });
  /*
   * 在完整列表按机构内的父子关系组织部门。搜索结果以平铺形式显示，避免匹配节点因父节点被过滤而消失。
   */
  function departmentRows() {
    const byCode = new Map(rows.map(item => [item.deptCode, {...item}]));
    const roots: Row[] = [];
    for (const dept of byCode.values()) {
      const parent = byCode.get(dept.parentCode);
      if (parent && parent.orgCode === dept.orgCode) (parent.children ??= []).push(dept);
      else roots.push(dept);
    }
    return roots;
  }
  const title = pages[page].title;
  const grants = action === 'assignRoles' ? memberRoles(row!.userId)
    : action === 'assignPermissions' ? roleGrants(row!.roleCode) : [];
  const filtering = !!(keyword || state !== undefined || role || category || group || person || scope || Object.values(linkFilters).some(Boolean));
  const related = (data?.appLinks ?? []).filter(l => action === 'linkTargets'
    ? l.appCode === row?.appCode && l.targetType === 'member'
    : l.targetType === target && l.targetCode === objectCode(row));
  const initial = {
    username: action === 'join' ? joinName : undefined,
    sortOrder: 0, active: 1, allowedScopes:'profile', resourceType: 'api', valueType:'text', published:0,
    dictCode: page === 'dictItems' ? scope : undefined, targetType:'member', organizations:[{active:1}],
    ...row, extraJson: row?.extraJson ? pretty(row.extraJson) : undefined, code: objectCode(row),
    grants: action === 'linkTargets' ? related.map(l => l.targetCode)
      : action === 'linkApps' ? related.map(l => l.appCode) : grants,
  };
  if (action === 'createTenant') {
    const ids = new Set(data?.tenants.map(t => Number(t.tenantId)));
    let next = 1001;
    while (ids.has(next)) next++;
    initial.tenantId = next;
  }
  const add = pages[page].add;
  const editor = action.startsWith('save') || ['createTenant','editTenant'].includes(action);
  const withExtra = editor || ['editMember','createUser','linkExtra'].includes(action) || (action === 'join' && !!accounts?.length);
  const noun = page === 'dictItems' ? '字典项' : page === 'settings' ? '配置' : title.slice(0,2);
  if (editor && row) initial.active = Number(row.active);
  const required = [{ required: true, message: '请填写此项' }];
  const addTitle = add.startsWith('save') ? '新增' + noun : actions[add];
  const choose = action === 'assignRoles' ? data?.roles : data?.permissions;
  const selectedName = row?.displayName || row?.usernameCn || row?.username;
  const dialogTitle = editor ? (row ? '编辑' : '新增') + noun : actions[action];
  const accountUnavailable = action === 'join' && !accounts?.length;
  const assigning = action === 'assignRoles' || action === 'assignPermissions';
  return <div className="layout">
    <header>
      <div className="frame topline">
        <div className="brand"><img src={easy4jLogo} alt="" /><span>身份与访问管理</span><small>Easy4j</small></div>
        <div className="switcher"><BankOutlined />
          <Select variant="borderless" value={tenant} placeholder="选择租户" disabled={loading || saving}
            aria-label="切换租户" showSearch={searchable} popupMatchSelectWidth={260}
            onChange={id => load(id)} options={data?.tenants.map(t => ({
              label: t.displayName + ' · ' + t.tenantId, value: t.tenantId,
            }))} />
        </div>
        <Tooltip title="刷新数据"><Button aria-label="刷新数据" className="top-button" icon={<ReloadOutlined spin={loading} />}
          disabled={loading || saving} onClick={() => load(tenant)} /></Tooltip>
        <a className="back" href="../../index.html" aria-label="返回控制台"><ArrowLeftOutlined /><span>返回控制台</span></a>
      </div>
    </header>
    <main className="frame">
      <nav aria-label="身份与权限">
        {navigation.map(group => {
          const Icon = pages[group.keys[0]].icon;
          return <a key={group.title} aria-current={group.keys.includes(page) ? 'page' : undefined}
            href={'#' + group.keys[0]}><Icon />{group.title}</a>;
        })}
      </nav>
      <div className="subnav">
        {navigation.find(group => group.keys.includes(page))!.keys.map(key => {
          const Icon = pages[key].icon;
          return <a key={key} aria-current={page === key ? 'page' : undefined} href={'#' + key}>
            <Icon />{pages[key].title}</a>;
        })}
      </div>
      {error && <Alert type="error" title={error} showIcon />}
      {page !== 'pool' && selected && !Number(selected.active) && <Alert type="warning" title="当前租户已停用，成员无法登录" showIcon />}
      {!(error && !data) && <>
      {page === 'members' && <div className="metrics">{stats.map(({ key, title: name, icon: Icon }, i) =>
        <a href={'#' + key} key={key}>
          <div className={'metric-icon tone' + i}><Icon /></div>
          <div><small>{name}</small>
            <strong>{key === 'sessions' && !data?.databaseSessions ? '—' : data?.[key].length ?? '—'}</strong>
          </div>
        </a>)}</div>}
      {page === 'pool' ? data && <UserPool data={data} reload={()=>load(tenant)}
        join={name=>open('join',undefined,name)}/> : page === 'api' ? data && <ApiWorkbench key={tenant} data={data} reload={()=>load(tenant)} /> :
      <section className="panel" aria-label={title}>
        <div className={page === 'links' ? 'filters relation-filters' : 'filters'}>
          {page === 'links' ? relations?.fields.map(({key, label, options}) =>
            <div key={key} className="relation-field">
              <label htmlFor={'relation-' + key}>{label}</label>
              <Select id={'relation-' + key} allowClear showSearch={searchable} placeholder={'全部' + label}
                popupMatchSelectWidth={280} options={options} value={linkFilters[key]}
                onChange={value => setLinkFilters(current => ({ ...current, [key]: value }))} />
            </div>) :
            <Input allowClear prefix={<SearchOutlined />} placeholder={page === 'members' ? '搜索姓名、账号、工号或职务' : '搜索当前列表'}
              value={keyword} onChange={e => setKeyword(e.target.value)} />}
          {scopeOptions && <Select allowClear showSearch={searchable} options={scopeOptions}
            placeholder={page === 'members' ? '全部部门' : page === 'departments' ? '全部机构' : '全部字典'}
            value={scope} onChange={setScope} />}
          {page === 'members' && <Select showSearch={searchable} allowClear placeholder="全部角色" value={role} onChange={setRole}
            options={data?.roles.map(r => ({ value: r.roleCode, label: r.displayName }))} />}
          {(page === 'permissions' || page === 'audit') && <Select allowClear showSearch={searchable}
            placeholder={page === 'audit' ? '全部操作' : '全部类型'} options={categories} value={category} onChange={setCategory} />}
          {page === 'permissions' && <Select showSearch={searchable} allowClear placeholder="全部权限组"
            value={group} onChange={setGroup} options={groups} />}
          {(page === 'sessions' || page === 'audit') && <Select allowClear showSearch={searchable}
            placeholder={page === 'audit' ? '全部操作人' : '全部账号'} options={people} value={person} onChange={setPerson} />}
          {add && <Select allowClear placeholder="全部状态" value={state} onChange={setState}
            options={[{ value: 1, label: '已启用' }, { value: 0, label: '已停用' }]} />}
          {filtering && <Button type="text" icon={<FilterOutlined />} onClick={clearFilters}>重置</Button>}
          <div className="actions">
            {page === 'permissions' && tenant && <Button icon={<BranchesOutlined />} disabled={loading}
              onClick={() => setMenuOrder(true)}>菜单排序</Button>}
            {page === 'organizations' && tenant && <Button disabled={loading} onClick={() => open('batchOrganizations')}>批量维护</Button>}
            {page === 'applications' && tenant && data?.oauth2Enabled && <Button href={'../../../../oauth2/workbench?tenant_id='+tenant}
              target="_blank" rel="noreferrer" icon={<AppstoreOutlined />}>应用工作台</Button>}
            {page === 'audit' && <span className="muted">最近 100 条变更</span>}
            {page === 'members' && tenant && <Button disabled={loading} icon={<UsergroupAddOutlined />} onClick={() => open('join')}>加入已有账号</Button>}
            {add && (tenant || page === 'tenants') && <Button disabled={loading || !!error} type="primary"
              icon={page === 'members' ? <UserAddOutlined /> : <PlusOutlined />}
              onClick={() => open(add)}>{addTitle}</Button>}
          </div>
        </div>
        <Table<Row> key={[page, tenant, state, role, category, group, person, scope, keyword, JSON.stringify(linkFilters), page === 'departments' && rows.length].join('/')} loading={loading}
          rowKey={ids[page]} dataSource={page === 'departments' && !keyword && state === undefined ? departmentRows() : rows}
          expandable={page === 'departments' ? {defaultExpandAllRows:true, indentSize:18} : undefined}
          scroll={{ x: page === 'permissions' ? 1460 : ['members','organizations','departments','sessions','applications'].includes(page) ? 1300 : 1050 }}
          columns={columns[page].map(column => ({
            ...column, ...(column.title === '操作' ? { fixed: 'right' as const, width: column.width ?? 160 } : {}),
            onCell: () => ({ className: 'field', 'data-title': String(column.title) }),
          }))}
          locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={
            page === 'sessions' && !data?.databaseSessions ? '当前会话存储不支持列表' :
              filtering ? '没有符合筛选条件的记录' : '暂无记录'} /> }}
          pagination={{ defaultPageSize: 10, showSizeChanger: true, pageSizeOptions: [10, 20, 50, 100],
            showTotal: total => '共 ' + total + ' 条' }} />
      </section>}
      </>}
    </main>
    {menuOrder && <MenuOrder menus={menus} busy={saving || loading} close={() => setMenuOrder(false)}
      move={(code, parentCode, targetCode) => save('moveMenu', undefined, {code, parentCode, targetCode})} />}
    {session && <Modal open centered title="会话详情" footer={null} onCancel={() => setSession(undefined)} width={640}>
      <Descriptions bordered size="small" column={1}
        styles={{ label: { width: 96, whiteSpace: 'nowrap' }, content: { overflowWrap: 'anywhere' } }}
        items={[
        ['会话编号', session.sessionId], ['租户', selected?.displayName + ' · ' + tenant],
        ['用户', (session.usernameCn || session.username) + ' · @' + session.username + ' · ID ' + session.userId],
        ['来源 IP', session.ip], ['设备编号', session.deviceId], ['登录时间', formatTime(session.createTime)],
        ['最近续期', formatTime(session.lastUpdateTime)], ['过期时间', formatTime(session.expireTimeSeconds)],
        ['客户端', session.userAgent],
      ].map(([label, value]) => ({ key: String(label), label, children: value === '' || value == null ? '—' : value }))} />
    </Modal>}
    <Modal open={extra !== undefined} centered title="扩展信息 · JSON" footer={null} onCancel={() => setExtra(undefined)}>
      <pre className="json-view">{extra}</pre>
    </Modal>
    <Modal open={!!action} centered destroyOnHidden className="editor" width={action === 'batchOrganizations' ? 960 : assigning || editor ? 660 : 570}
      title={<div className="dialog-title">{dialogTitle}
        <small>{[selectedName, !['editTenant', 'createTenant'].includes(action) && selected?.displayName]
          .filter(Boolean).join('  /  ')}</small></div>}
      closable={!saving} keyboard={!saving} mask={{ closable: false }}
      onCancel={() => setAction('')} onOk={() => form.submit()} confirmLoading={saving}
      cancelButtonProps={{ disabled: saving }} okButtonProps={{ disabled: accountUnavailable, icon: <CheckCircleOutlined /> }}
      okText={action === 'join' ? '确认加入' : '保存'} cancelText="取消">
      <Form form={form} initialValues={initial} clearOnDestroy layout="vertical" disabled={saving}
        onFinish={values => save(action, row, values)} preserve={false}>
        {action === 'createTenant' && <Form.Item name="tenantId" label="租户编号" rules={required}>
          <InputNumber min={1} max={Number.MAX_SAFE_INTEGER} precision={0} /></Form.Item>}
        {action === 'join' && <>
          {accountError && <Alert type="error" title={accountError} showIcon />}
          {accounts?.length === 0 ? <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="当前没有可加入的账号" /> :
            <Form.Item name="username" label="选择账号" rules={[{ required: true, message: '请选择账号' }]}>
              <Select showSearch={searchable} allowClear options={accounts} loading={!accounts && !accountError}
                placeholder="按姓名或登录账号搜索" notFoundContent="未找到匹配账号" />
            </Form.Item>}
        </>}
        {action === 'createUser' && <Form.Item name="username" label="登录账号" rules={required}>
          <Input maxLength={100} placeholder="字母、数字、下划线、点、@ 或连字符" /></Form.Item>}
        {action.startsWith('save') && <Form.Item name="code" label="编码" rules={required}>
          <Input maxLength={128} disabled={!!row} placeholder={action === 'saveRole' ? '例如 operator' : action === 'savePermission' ? '例如 order:read' : '唯一编码，保存后不可修改'} /></Form.Item>}
        {(editor || action === 'createUser') && <Form.Item name="displayName" label={editor ? '名称' : '姓名'} rules={required}>
          <Input maxLength={editor ? 256 : 100} /></Form.Item>}
        {data && !accountUnavailable && <EnterpriseFields action={action} row={row} data={data} />}
        {data && action === 'batchOrganizations' && <BatchOrganizations data={data} />}
        {data && (action === 'linkTargets' || action === 'linkApps') &&
          <AppBindings reverse={action === 'linkApps'} type={action === 'linkApps' ? target : 'member'}
            data={data} code={objectCode(row)!} />}
        {['createUser', 'resetPassword'].includes(action) && <Form.Item name="password" label="账号密码"
          extra={[data?.passwordRule, action === 'resetPassword' && '此操作影响该账号加入的所有租户。'].filter(Boolean).join('。')}
          rules={required}>
          <Input.Password maxLength={128} autoComplete="new-password" placeholder="请输入符合要求的密码" /></Form.Item>}
        {action === 'savePermission' && <>
          <div className="form-row">
            <Form.Item name="resourceType" label="资源类型" rules={required}>
              <Radio.Group optionType="button" buttonStyle="solid" options={resourceTypes} /></Form.Item>
            <Form.Item name="groupCode" label="权限组" rules={[{max: 128, message: '最多 128 个字符'}]}>
              <AutoComplete allowClear options={groups} placeholder="选择或创建权限组"
                filterOption={(text, item) => !!item?.value.toLowerCase().includes(text.toLowerCase())} /></Form.Item>
          </div>
          <Form.Item noStyle shouldUpdate={(before, after) => before.resourceType !== after.resourceType}>
            {({getFieldValue}) => getFieldValue('resourceType') === 'menu' &&
              <Form.Item name="parentCode" label="上级菜单" preserve={false}>
                <Select allowClear showSearch={searchable} placeholder="顶级菜单"
                  options={parentMenus(menus, row?.permissionCode)} />
              </Form.Item>}
          </Form.Item>
          <Form.Item name="resourcePath" label="资源路径" rules={[{max: 2048, message: '最多 2048 个字符'}]}>
            <AutoComplete allowClear options={paths} placeholder="选择或填写资源路径"
              filterOption={(text, item) => !!item?.value.toLowerCase().includes(text.toLowerCase())} /></Form.Item>
        </>}
        {(editor || action === 'createUser' || (action === 'join' && !accountUnavailable) || ['editMember','sortMember'].includes(action)) &&
          <div className={editor ? 'form-row' : ''}>
            <Form.Item name="sortOrder" label="排序号" rules={required} extra="数字越小越靠前">
              <InputNumber min={-2147483648} max={2147483647} precision={0} step={10} />
            </Form.Item>
            {editor && <Form.Item name="active" label="状态" rules={required}>
              <Radio.Group optionType="button" buttonStyle="solid"
                options={[{ value: 1, label: '启用' }, { value: 0, label: '停用' }]} /></Form.Item>}
          </div>}
        {withExtra && <ExtraField />}
        {assigning && <Form.Item name="grants"><Grants items={choose ?? []} /></Form.Item>}
      </Form>
    </Modal>
  </div>;
}

createRoot(document.getElementById('root')!).render(
  <ConfigProvider locale={zhCN} theme={{ token: {
    colorPrimary: '#722ed1', colorLink: '#722ed1', colorLinkHover: '#5f22b4', colorBorder: '#e0dce8',
    colorText: '#25222b', colorTextSecondary: '#5d5666', colorTextPlaceholder: '#8a8295',
    borderRadius: 7, fontFamily: '"Microsoft YaHei UI", "PingFang SC", system-ui, sans-serif', controlHeight: 36,
  }, components: {
    Button: { primaryShadow: 'none', defaultShadow: 'none' },
    Table: { headerBg: '#f0f2f5', headerColor: '#51475e', rowHoverBg: '#faf6fe', borderColor: '#eeeaf3' },
  } }}>
    <link rel="icon" type="image/svg+xml" href={easy4jLogo} />
    <App><Workspace /></App>
  </ConfigProvider>
);
