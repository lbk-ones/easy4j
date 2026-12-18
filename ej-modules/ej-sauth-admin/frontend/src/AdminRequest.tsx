import { useEffect, useState } from 'react';
import { App, Button, Form, Input, InputNumber, Select, Space } from 'antd';
import { PlayCircleOutlined } from '@ant-design/icons';
import { options, relationshipTypes } from './Enterprise';
import type { Target } from './Enterprise';
import type { Snapshot } from './main';

export const adminEndpoints = [
  ['admin/applications','创建应用','POST','新增应用并签发客户端密钥。编码在租户内唯一，密钥只显示一次。'],
  ['admin/users','查询用户列表','POST','按租户和任职条件分页。关键词匹配账号、姓名、工号、手机或邮箱。'],
  ['admin/organizations','创建组织','POST','创建当前租户的机构。编码和统一社会信用代码不可与已有机构重复。'],
  ['admin/grants','授权','POST','替换指定对象的完整授权集合。选择对象后会载入当前配置，清空选择表示全部撤销。'],
  ['admin/users/detail','用户详情','POST','按单个精确标识查询成员、已分配角色、有效权限和可见应用。'],
] as const;

const search = {optionFilterProp:'label'};
const required = [{required:true,message:'请填写此项'}];

function GrantFields({data}: {data: Snapshot}) {
  const form = Form.useFormInstance();
  const action = Form.useWatch('action',form) || 'assignRoles';
  const kind: Target = Form.useWatch('targetType',form) || 'member';
  const source = Form.useWatch('code',form);
  const userId = Form.useWatch('userId',form);
  const roles = action === 'assignRoles';
  const permissions = action === 'assignPermissions';
  const reverse = action === 'linkApps';
  const clear = () => form.setFieldsValue({code:undefined,userId:undefined,grants:[]});
  useEffect(()=>{
    const grants = roles ? data.userRoles.filter(r=>String(r.userId)===userId).map(r=>r.roleCode)
      : permissions ? data.rolePermissions.filter(r=>r.roleCode===source).map(r=>r.permissionCode)
      : data.appLinks.filter(r=>r.targetType===kind && (reverse ? r.targetCode : r.appCode)===source)
          .map(r=>reverse ? r.appCode : r.targetCode);
    form.setFieldValue('grants',grants);
  },[form,action,kind,source,userId,data,roles,permissions,reverse]);
  return <>
    <Form.Item name="action" label="授权关系" rules={required}>
      <Select onChange={clear} options={[
        {value:'assignRoles',label:'分配用户角色'},{value:'assignPermissions',label:'分配角色权限'},
        {value:'linkTargets',label:'应用关联对象'},{value:'linkApps',label:'对象关联应用'}
      ]}/>
    </Form.Item>
    {!roles && !permissions && <Form.Item name="targetType" label="对象类型" rules={required}>
      <Select onChange={clear} options={Object.entries(relationshipTypes).map(([value,label])=>({value,label}))}/>
    </Form.Item>}
    <Form.Item key={action + kind} name={roles ? 'userId' : 'code'} rules={required}
      label={roles ? '用户' : permissions ? '角色' : reverse ? relationshipTypes[kind] : '应用'}>
      <Select showSearch={search} placeholder="选择待授权对象"
        options={options(data,roles ? 'member' : permissions ? 'role' : reverse ? kind : 'application')}/>
    </Form.Item>
    <Form.Item name="grants" label="授权集合">
      <Select mode="multiple" allowClear showSearch={search} placeholder="选择保留的全部授权"
        options={options(data,roles ? 'role' : permissions ? 'permission' : reverse ? 'application' : kind)}/>
    </Form.Item>
  </>;
}

function Filters({data}: {data: Snapshot}) {
  return <>
    <Form.Item name="keyword" label="关键词"><Input allowClear placeholder="账号、姓名、工号、手机或邮箱"/></Form.Item>
    <div className="api-grid">
      <Form.Item name="orgCode" label="机构"><Select allowClear showSearch={search} options={options(data,'organization')}/></Form.Item>
      <Form.Item name="deptCode" label="部门"><Select allowClear showSearch={search} options={options(data,'department')}/></Form.Item>
      <Form.Item name="roleCode" label="角色"><Select allowClear showSearch={search} options={options(data,'role')}/></Form.Item>
      <Form.Item name="active" label="成员状态"><Select allowClear options={[{label:'启用',value:1},{label:'停用',value:0}]}/></Form.Item>
      <Form.Item name="jobTitle" label="职务"><Input allowClear /></Form.Item>
      <Form.Item name="staffNo" label="工号"><Input allowClear /></Form.Item>
      <Form.Item name="pageNo" label="页码" rules={required}><InputNumber min={1} max={1000000} precision={0}/></Form.Item>
      <Form.Item name="pageSize" label="每页记录" rules={required}><InputNumber min={1} max={100} precision={0}/></Form.Item>
    </div>
  </>;
}

export function AdminRequest({data, id, busy, send}: {
  data: Snapshot; id: string; busy: boolean; send: (body:object)=>Promise<void>;
}) {
  const {modal} = App.useApp();
  const [key,setKey] = useState('userId');
  const [form] = Form.useForm();
  const values = Form.useWatch([],form);
  const application = id === 'admin/applications';
  const create = application || id === 'admin/organizations';
  const grant = id === 'admin/grants';
  function payload(fields:Record<string,unknown>) {
    return {...fields, ...(grant ? {grants:fields.grants || []} : {}), tenantId:data.tenantId};
  }
  function submit(fields:Record<string,unknown>) {
    const body = payload(fields);
    if (!grant) return send(body);
    modal.confirm({title:'确认替换当前授权集合？',centered:true,okText:'确认授权',cancelText:'取消',
      content:<pre className="json-view">{JSON.stringify(body,null,2)}</pre>,onOk:()=>send(body)});
  }
  return <Form form={form} layout="vertical" disabled={busy} preserve={false} className="admin-request"
    initialValues={{pageNo:1,pageSize:20,allowedScopes:'profile',action:'assignRoles',targetType:'member'}} onFinish={submit}>
    <small>当前租户 {data.tenantId} · 使用控制台管理员身份</small>
    {create && <>
      <Form.Item name="code" label={application ? '应用编码' : '机构编码'} rules={required}>
        <Input maxLength={128} placeholder={application ? '例如 reporting' : '例如 branch-01'}/>
      </Form.Item>
      <Form.Item name="displayName" label="名称" rules={required}><Input maxLength={256}/></Form.Item>
      {application ? <>
        <Form.Item name="entryUrl" label="应用入口"><Input maxLength={1024} placeholder="https://app.example.org/start"/></Form.Item>
        <Form.Item name="redirectUri" label="授权回调地址"><Input maxLength={1024} placeholder="https://app.example.org/callback"/></Form.Item>
        <Form.Item name="allowedScopes" label="授权范围"><Input maxLength={512} placeholder="profile permissions"/></Form.Item>
      </> : <>
        <Form.Item name="creditCode" label="统一社会信用代码" rules={[...required,{len:18,message:'请输入 18 位统一社会信用代码'}]}>
          <Input maxLength={18}/></Form.Item>
        <Form.Item name="shortName" label="机构简称"><Input maxLength={128}/></Form.Item>
      </>}
    </>}
    {id === 'admin/users' && <Filters data={data}/>}
    {id === 'admin/users/detail' && <>
      <Form.Item label="标识类型">
        <Select value={key} onChange={setKey} options={[
          {label:'用户编号',value:'userId'},{label:'登录账号',value:'username'},
          {label:'工号',value:'staffNo'},{label:'外部映射码',value:'mapCode'}]}/>
      </Form.Item>
      <Form.Item key={key} name={key} label="用户标识" rules={required}>
        {key === 'userId' ? <Select showSearch={search} placeholder="选择用户" options={options(data,'member')}/>
          : <Input maxLength={256} placeholder="输入精确值"/>}
      </Form.Item>
    </>}
    {grant && <GrantFields data={data}/>}
    <details className="api-payload">
      <summary>请求体</summary>
      <pre className="json-view">{JSON.stringify(payload(values || {}),null,2)}</pre>
    </details>
    <Space>
      <Button type="primary" htmlType="submit" loading={busy} icon={<PlayCircleOutlined/>}>发送请求</Button>
      <Button onClick={()=>form.resetFields()}>重置</Button>
    </Space>
  </Form>;
}
