import { useState } from 'react';
import { ClientFields } from './ApplicationAccess';
import { Alert, Button, Empty, Form, Input, InputNumber, Radio, Select, Space, TreeSelect } from 'antd';
import { DeleteOutlined, PlusOutlined } from '@ant-design/icons';
import type { Row, Snapshot } from './main';

export const relationshipTypes = {
  member: '成员', organization: '机构', department: '部门', role: '角色', permission: '资源',
};
export type Target = keyof typeof relationshipTypes;
export const targetByPage: Record<string, Target> = {
  members: 'member', organizations: 'organization', departments: 'department', roles: 'role', permissions: 'permission',
};
export const valueTypes: Record<string, string> = { text: '文本', boolean: '布尔值', number: '数字', json: 'JSON 对象' };
const companyTypes = ['有限责任公司', '股份有限公司', '个人独资企业', '合伙企业', '分公司', '事业单位', '社会团体', '其他'];
const required = [{ required: true, message: '请填写或选择此项' }];
const search = { optionFilterProp: 'label' };
const creditRules = [...required, {pattern: /^[0-9A-HJ-NPQRTUWXY]{18}$/i, message: '请输入 18 位统一社会信用代码'}];

export function options(data: Snapshot | undefined, kind: Target | 'application') {
  const objects = {
    member: data?.members, department: data?.departments, role: data?.roles,
    organization: data?.organizations, permission: data?.permissions, application: data?.applications,
  };
  const keys = {
    member: 'userId', department: 'deptCode', organization: 'orgCode',
    role: 'roleCode', permission: 'permissionCode', application: 'appCode',
  } as const;
  return (objects[kind] ?? []).map(item => {
    const value = String(item[keys[kind]]);
    const label = kind === 'member' ? (item.usernameCn || item.username) + ' · @' + item.username
      : item.displayName + ' · ' + value;
    return { label: label + (Number(item.active) ? '' : '（停用）'), value };
  });
}

/** 只在当前机构中选择父部门，同时去掉正在编辑的节点和它的全部后代。 */
function departmentTree(data: Snapshot, org: string, excluded?: string) {
  const nodes = data.departments.filter(item => item.orgCode === org);
  const seen = new Set<string>();
  type Node = { title: string; value: string; children: Node[] };
  function build(parent?: string): Node[] {
    return nodes.filter(node => (node.parentCode || undefined) === parent && node.deptCode !== excluded
      && !seen.has(node.deptCode)).map(node => {
      seen.add(node.deptCode);
      return { title: node.displayName + ' · ' + node.deptCode, value: node.deptCode, children: build(node.deptCode) };
    });
  }
  return build();
}

export function pretty(value?: string) {
  try { return JSON.stringify(JSON.parse(value || '{}'), null, 2); }
  catch { return value || '{}'; }
}

/** 扩展信息在写入前检查结构，后端再次校验完整 JSON 和字节数。 */
export function ExtraField() {
  const form = Form.useFormInstance();
  return <Form.Item name="extraJson" label={<span>扩展信息 <Button size="small" type="link" htmlType="button"
    onClick={() => form.setFieldValue('extraJson', pretty(form.getFieldValue('extraJson')))}>格式化 JSON</Button></span>}
    rules={[{ validator: async (_, value) => {
      if (!value?.trim()) return;
      try {
        const parsed = JSON.parse(value);
        if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) throw Error();
      } catch { throw Error('请输入 JSON 对象，例如 {"region":"华东"}'); }
    }}]}>
    <Input.TextArea className="json-input" autoSize={{ minRows: 2, maxRows: 9 }} placeholder={'{"region":"华东"}'} />
  </Form.Item>;
}

/** 正向和逆向授权共用同一批关联记录，切换类别时按当前维度重新加载已选值。 */
export function AppBindings({ reverse, type, code, data }: {
  reverse: boolean; type: Target; code: string; data: Snapshot;
}) {
  const form = Form.useFormInstance();
  const [kind, setKind] = useState(type);
  const available = options(data, reverse ? 'application' : kind);
  return <>
    {!reverse && <Form.Item name="targetType" label="关联类型">
      <Radio.Group options={Object.entries(relationshipTypes).map(([value, label]) => ({value, label}))}
        optionType="button" buttonStyle="solid" onChange={e => {
          const next = e.target.value;
          setKind(next);
          form.setFieldValue('grants', data.appLinks.filter(l => l.appCode === code && l.targetType === next)
            .map(l => l.targetCode));
        }} />
    </Form.Item>}
    <Form.Item name="grants" label={reverse ? '关联应用' : '关联' + relationshipTypes[kind]}
      extra="每次保存当前类别。成员、角色、机构或上级部门决定应用可见性，关联资源只限定范围，不额外授予权限。">
      <Select mode="multiple" allowClear placement="topLeft" options={available} showSearch={search}
        placeholder="选择一个或多个对象" notFoundContent="暂无可选项" />
    </Form.Item>
    {available.length === 0 && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="请先创建可关联的对象" />}
  </>;
}

export function EnterpriseFields({ action, data, row }: {action: string; data: Snapshot; row?: Row}) {
  const form = Form.useFormInstance();
  const org = Form.useWatch('orgCode', form);
  const valueType = Form.useWatch('valueType', form);
  const dept = action === 'saveDepartment';
  const member = ['editMember','createUser','join'].includes(action);
  const people = options(data, 'member');
  return <>
    {(member || dept) && <div className="form-row">
      <Form.Item name="orgCode" label="所属机构" rules={dept ? required : []}>
        <Select allowClear={!dept} disabled={dept && !!row} showSearch={search} placeholder="选择机构"
          options={options(data,'organization')} onChange={() => form.setFieldValue(dept ? 'parentCode' : 'deptCode', undefined)} />
      </Form.Item>
      <Form.Item name={dept ? 'parentCode' : 'deptCode'} label={dept ? '上级部门' : '所属部门'}>
        <TreeSelect allowClear treeDefaultExpandAll showSearch={{ treeNodeFilterProp: 'title' }} disabled={!org}
          placeholder={dept ? '留空作为根部门' : '选择部门'} treeData={departmentTree(data, org, dept ? row?.deptCode : undefined)} />
      </Form.Item>
    </div>}
    {member && <div className="form-row">
      <Form.Item name="staffNo" label="工号"><Input maxLength={64} /></Form.Item>
      <Form.Item name="jobTitle" label="职务"><Input maxLength={128} /></Form.Item>
    </div>}
    {dept && <div className="form-row">
      <Form.Item name="leaderId" label="部门负责人"><Select allowClear showSearch={search} options={people} /></Form.Item>
      <Form.Item name="phone" label="部门电话"><Input maxLength={48} /></Form.Item>
    </div>}
    {action === 'saveOrganization' && <>
      <Form.Item name="creditCode" label="统一社会信用代码" rules={creditRules}
        normalize={v => v.trim().toUpperCase()}><Input maxLength={18} placeholder="18 位，全局唯一" /></Form.Item>
      <div className="form-row">
        <Form.Item name="shortName" label="机构简称"><Input maxLength={128} /></Form.Item>
        <Form.Item name="orgType" label="机构类型"><Select allowClear options={companyTypes.map(value => ({value}))} /></Form.Item>
        <Form.Item name="legalPerson" label="法定代表人"><Input maxLength={100} /></Form.Item>
        <Form.Item name="contactName" label="业务联系人"><Input maxLength={100} /></Form.Item>
        <Form.Item name="phone" label="联系电话"><Input maxLength={48} /></Form.Item>
        <Form.Item name="email" label="联系邮箱" rules={[{type:'email', message:'邮箱格式有误'}]}><Input maxLength={254} /></Form.Item>
      </div>
      <Form.Item name="address" label="注册地址"><Input maxLength={512} /></Form.Item>
    </>}
    {action === 'saveApplication' && <>
      <ClientFields row={row} iconsEnabled={data.iconsEnabled} oauth2Enabled={data.oauth2Enabled} />
      <Form.Item name="ownerId" label="应用负责人"><Select allowClear showSearch={search} options={people} /></Form.Item>
    </>}
    {action === 'saveDictItem' && <div className="form-row">
      <Form.Item name="dictCode" label="所属字典" rules={required}>
        <Select disabled={!!row} showSearch={search} options={data.dictionaries.map(d => ({
          label: d.displayName + ' · ' + d.dictCode, value: d.dictCode,
        }))} /></Form.Item>
      <Form.Item name="itemValue" label="字典值" rules={required}><Input maxLength={1024} /></Form.Item>
    </div>}
    {action === 'saveSetting' && <>
      <div className="form-row">
        <Form.Item name="valueType" label="配置类型" rules={required}>
          <Select options={Object.entries(valueTypes).map(([value,label]) => ({value,label}))}
            onChange={() => form.setFieldValue('configValue', undefined)} /></Form.Item>
        <Form.Item name="published" label="读取范围" rules={required}>
          <Select options={[{value:0,label:'仅管理员'},{value:1,label:'租户登录用户'}]} /></Form.Item>
      </div>
      <Form.Item name="configValue" label="配置值" rules={required} extra="业务配置请勿存放密码或密钥。">
        {valueType === 'boolean' ? <Radio.Group options={[{value:'true',label:'是'},{value:'false',label:'否'}]} />
          : valueType === 'number' ? <InputNumber stringMode /> :
            <Input.TextArea autoSize={{minRows:2,maxRows:8}} maxLength={2048} />}
      </Form.Item>
    </>}
    {['saveSetting','saveApplication','saveDictionary'].includes(action) &&
      <Form.Item name="description" label="说明"><Input.TextArea maxLength={512} /></Form.Item>}
  </>;
}

/** 已选机构携带完整记录，只编辑表格中的字段，避免批量修改时清空地址和联系人。 */
export function BatchOrganizations({ data }: { data: Snapshot }) {
  const form = Form.useFormInstance();
  const batch = Form.useWatch('organizations', {form, preserve:true}) as (Row & {existing?: boolean})[] | undefined;
  return <>
    <Alert type="info" showIcon title="选择已有机构进行修改，或添加新行。每批最多 100 条，保存失败时整批回滚。" />
    <Form.Item label="载入已有机构">
      <Select mode="multiple" allowClear showSearch={search} options={options(data, 'organization')}
        value={(batch ?? []).filter(r => r?.existing).map(r => r.code)}
        placeholder="选择待维护机构" onChange={(codes: string[]) => {
          const rows = (form.getFieldValue('organizations') ?? []).filter((r: Row & {existing?: boolean}) =>
            r.existing ? codes.includes(r.code) : !!r.code || !!r.displayName || !!r.creditCode);
          for (const org of data.organizations.filter(o => codes.includes(o.orgCode))) {
            if (!rows.some((r: Row) => r.code === org.orgCode)) rows.push({...org, code: org.orgCode, existing: true});
          }
          form.setFieldValue('organizations', rows);
        }} />
    </Form.Item>
    <Form.List name="organizations" rules={[{validator: async (_, rows) => {
      if (!rows?.length || rows.length > 100) throw Error('每批需要 1 至 100 个机构');
    }}]}>
      {(fields, {add, remove}, {errors}) => <>
        {fields.map(({key,name}) => <div className="batch-row" key={key}>
          <Form.Item name={[name, 'code']} label="机构编码" rules={required}>
            <Input disabled={form.getFieldValue(['organizations',name,'existing'])} maxLength={128} /></Form.Item>
          <Form.Item name={[name, 'displayName']} label="机构名称" rules={required}><Input maxLength={256} /></Form.Item>
          <Form.Item name={[name, 'creditCode']} label="统一社会信用代码" rules={creditRules}><Input maxLength={18} /></Form.Item>
          <Form.Item name={[name, 'active']} label="状态">
            <Select options={[{value:1,label:'启用'},{value:0,label:'停用'}]} /></Form.Item>
          <Button danger type="text" aria-label="移除本行" icon={<DeleteOutlined />} onClick={() => remove(name)} />
        </div>)}
        <Space><Button disabled={fields.length >= 100} icon={<PlusOutlined />} onClick={() => add({active:1})}>添加一行</Button>
          <span>共 {fields.length} 条</span></Space>
        <Form.ErrorList errors={errors} />
      </>}
    </Form.List>
  </>;
}
