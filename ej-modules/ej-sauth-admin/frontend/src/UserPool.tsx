import { useEffect, useState } from 'react';
import { Alert, App, Button, Checkbox, Descriptions, Dropdown, Empty, Form, Input, Modal,
  Select, Space, Table, Tag, Tooltip } from 'antd';
import { AuditOutlined, EllipsisOutlined, SearchOutlined, UserAddOutlined } from '@ant-design/icons';
import type { ColumnsType } from 'antd/es/table';
import type { Snapshot } from './main';
import { api, endpoint, formatTime } from './adminApi';

type User = {
  userId:string; username:string; displayName:string; tenantIds:string[];
  enabled:boolean; locked:boolean; email?:string; phone?:string; idCard?:string; mapCode?:string;
  pwdErrorCount?:number; pwdFailureTotal?:number; pwdLockedUntil?:number;
  pwdChangedAt?:number; createTime?:number; lastLoginTime?:number;
};
type Event = {eventId:string; createdAt:number; targetName:string; operatorName:string; actionName:string};
const titles:Record<string,string> = {
  create:'新增账号', edit:'编辑账号', resetPassword:'重置密码', enable:'启用账号',
  disable:'停用账号', unlock:'解除锁定', delete:'删除账号',
};
const identifiers = [
  ['email','邮箱',254],['phone','电话',32],['idCard','身份证号',32],['mapCode','外部映射码',128]
] as const;
const required = [{required:true, whitespace:true, message:'请填写此项'}];
const base = endpoint + '/pool';

export function UserPool({data, reload, join}:{
  data:Snapshot; reload:()=>Promise<void>; join:(username:string)=>void;
}) {
  const {message,modal} = App.useApp();
  const [keyword, setKeyword] = useState('');
  const [query, setQuery] = useState<{pageNo:number;pageSize:number;keyword?:string;enabled?:boolean}>({pageNo:1,pageSize:10});
  const [page, setPage] = useState<{total:number;records:User[]}>({total:0,records:[]});
  const [error,setError] = useState('');
  const [loading, setLoading] = useState(false);
  const [saving,setSaving] = useState(false);
  const [action,setAction] = useState('');
  const [row,setRow] = useState<User>();
  const [history,setHistory] = useState<Event[]>();
  const [details,setDetails] = useState<User>();
  const [form] = Form.useForm();
  const names = new Map(data.tenants.map(t=>[String(t.tenantId),t.displayName]));
  const tenant = String(data.tenantId);
  const editing = action === 'edit';
  const password = action === 'create' || action === 'resetPassword';

  useEffect(()=>{
    let current = true;
    setLoading(true);
    setError('');
    api(base,query).then(result=>{
      if (!current) return;
      if (query.pageNo > 1 && !result.records.length && result.total <= (query.pageNo-1)*query.pageSize) {
        setQuery({...query,pageNo:Math.max(1,Math.ceil(Number(result.total)/query.pageSize))});
      } else setPage(result);
    }).catch(problem=>{
      if (current) { setError(problem.message); setPage({total:0,records:[]}); }
    }).finally(()=>{ if (current) setLoading(false); });
    return ()=>{ current = false; };
  }, [data,query]);

  function open(name:string, user?:User) {
    setRow(user);
    setAction(name);
  }

  async function save(name:string, user?:User, fields:Record<string,unknown>={}) {
    setSaving(true);
    try {
      await api(base+'/change',{action:name,userId:user?.userId,...fields});
      setAction('');
      message.success(titles[name]+'成功');
      if (name==='create') { setKeyword(''); setQuery({pageNo:1,pageSize:query.pageSize}); }
      await reload();
    } catch (problem) {
      message.error((problem as Error).message);
    } finally {
      setSaving(false);
    }
  }

  function submit(values:Record<string,unknown>) {
    const fields:Record<string,unknown> = {};
    if (action==='create') fields.username=values.username;
    if (password) fields.password=values.password;
    if (action!=='resetPassword') {
      fields.displayName=values.displayName;
      for (const [key] of identifiers) {
        const value=String(values[key]??'').trim();
        if (values[key+'Clear']) fields[key]='';
        else if (value) fields[key]=value;
      }
    }
    if (editing && identifiers.some(([key])=>key in fields)) {
      modal.confirm({title:'确认修改登录标识',centered:true,
        content:'变更将影响该账号在所有租户的身份验证。请先核实新标识归属，尤其是接收登录验证码的邮箱。',
        okText:'确认修改',onOk:()=>save(action,row,fields)});
    } else void save(action,row,fields);
  }

  function confirm(name:string, user:User) {
    const prompts:Record<string,string> = {
      disable:'此账号在全部租户中将无法登录，数据库会话将被撤销。成员与授权关系保留。',
      enable:'此账号在各租户的成员状态和授权保持不变。启用后仍受锁定和密码策略约束。',
      unlock:'清除账号锁定、临时锁定及连续错误次数，保留累计失败次数。账号启停状态不变。',
      delete:'删除无租户归属的账号并撤销其数据库会话。原登录名会保留，不能再次注册。',
    };
    modal.confirm({title:titles[name]+' · '+user.username,centered:true,content:prompts[name],
      okText:titles[name],okButtonProps:{danger:name==='delete'||name==='disable'},onOk:()=>save(name,user)});
  }

  async function audit(user?:User) {
    try {
      const records = await api(base+'/audit',{userId:user?.userId});
      setRow(user);
      setHistory(records);
    } catch (problem) {
      message.error((problem as Error).message);
    }
  }

  const columns:ColumnsType<User> = [
    {title:'全局账号',width:214,render:(_,u)=><div className="person">
      <span className="avatar tone0">{(u.displayName||u.username).slice(0,1)}</span>
      <div><strong>{u.displayName||u.username}</strong><small>@{u.username} · ID {u.userId}</small></div>
    </div>},
    {title:'联系方式',width:145,render:(_,u)=><div>{u.email||'—'}<small className="block">{u.phone||'—'}</small></div>},
    {title:'所属租户',render:(_,u)=>u.tenantIds.length ?
      <div>{u.tenantIds.slice(0,2).map(id=><span key={id} className="pill">{names.get(id)||id}</span>)}
        {u.tenantIds.length>2 && <Button type="link" onClick={()=>setDetails(u)}>共 {u.tenantIds.length} 个</Button>}</div>
      : <small>未加入租户</small>},
    {title:'状态',width:140,render:(_,u)=><Space wrap size="small">
      <span className={'status '+(u.enabled?'on':'')}>{u.enabled?'已启用':'已停用'}</span>
      {u.locked && <Tooltip title={u.pwdLockedUntil?'锁定至 '+formatTime(u.pwdLockedUntil):'需管理员解除锁定'}>
        <Tag color="orange">锁定</Tag></Tooltip>}</Space>},
    {title:'密码错误',width:130,render:(_,u)=><div>连续 {u.pwdErrorCount||0} 次
      <small className="block">累计 {u.pwdFailureTotal||0} 次</small></div>},
    {title:'上次改密',dataIndex:'pwdChangedAt',width:170,render:formatTime},
    {title:'操作',fixed:'right',width:205,render:(_,u)=><Space>
      <Button type="link" onClick={()=>setDetails(u)}>详情</Button>
      <Button type="link" onClick={()=>open('edit',u)}>编辑</Button>
      <Button type="link" onClick={()=>open('resetPassword',u)}>重置密码</Button>
      <Dropdown disabled={saving} trigger={['click']} menu={{items:[
        ...(data.tenantId && !u.tenantIds.includes(tenant) ? [
          {key:'join',label:'加入当前租户',onClick:()=>join(u.username)}] : []),
        {key:'state',label:u.enabled?'停用账号':'启用账号',onClick:()=>confirm(u.enabled?'disable':'enable',u)},
        {key:'unlock',label:'解除锁定',disabled:!u.locked && !Number(u.pwdErrorCount),onClick:()=>confirm('unlock',u)},
        {key:'history',label:'操作记录',onClick:()=>audit(u)},
        {key:'delete',label:u.tenantIds.length?'需先移出全部租户':'删除账号',danger:true,
          disabled:!!u.tenantIds.length,onClick:()=>confirm('delete',u)},
      ]}}><Button type="text" aria-label={'更多操作 '+u.username} icon={<EllipsisOutlined/>}/></Dropdown>
    </Space>},
  ];
  return <>
    <Alert type="info" showIcon title="用户池包含所有租户共享的账号。切换租户不会筛选此列表，成员关系与权限请在对应租户维护。"/>
    {error && <Alert type="error" showIcon title={error}/>}
    <section className="panel" aria-label="用户池管理">
      <div className="filters">
        <Input allowClear prefix={<SearchOutlined/>} maxLength={128} value={keyword} placeholder="搜索账号、姓名、邮箱或电话"
          onChange={e=>{ setKeyword(e.target.value); if(!e.target.value)setQuery({...query,pageNo:1,keyword:''}); }}
          onPressEnter={()=>setQuery({...query,pageNo:1,keyword:keyword.trim()})}/>
        <Select allowClear placeholder="全部状态" options={[{label:'已启用',value:1},{label:'已停用',value:0}]}
          value={query.enabled===undefined?undefined:Number(query.enabled)}
          onChange={v=>setQuery({...query,pageNo:1,enabled:v===undefined?undefined:!!v,keyword:keyword.trim()})}/>
        <Button onClick={()=>setQuery({...query,pageNo:1,keyword:keyword.trim()})}>查询</Button>
        <div className="actions">
          <Button icon={<AuditOutlined/>} onClick={()=>audit()}>用户池审计</Button>
          <Button type="primary" icon={<UserAddOutlined/>} disabled={saving} onClick={()=>open('create')}>新增账号</Button>
        </div>
      </div>
      <Table<User> rowKey="userId" dataSource={page.records} loading={loading||saving}
        columns={columns.map(c=>({...c,onCell:()=>({className:'field','data-title':String(c.title)})}))}
        scroll={{x:1200}} locale={{emptyText:<Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无符合条件的账号"/>}}
        pagination={{current:query.pageNo,pageSize:query.pageSize,total:Number(page.total),showSizeChanger:true,
          pageSizeOptions:[10,20,50,100],showTotal:total=>'共 '+total+' 个账号',
          onChange:(pageNo,pageSize)=>setQuery({...query,pageNo,pageSize})}}/>
    </section>
    <Modal className="editor" centered open={!!action} destroyOnHidden title={titles[action]+(row?' · '+row.username:'')}
      closable={!saving} keyboard={!saving} mask={{closable:false}} confirmLoading={saving} cancelButtonProps={{disabled:saving}}
      onCancel={()=>setAction('')} onOk={()=>form.submit()} okText="保存">
      <Form form={form} layout="vertical" preserve={false} clearOnDestroy disabled={saving}
        initialValues={{displayName:row?.displayName}} onFinish={submit}>
        {action==='create' && <Form.Item name="username" label="登录账号" rules={required}>
          <Input maxLength={100} autoComplete="off" placeholder="字母、数字、下划线、点、@ 或连字符，创建后不可修改"/>
        </Form.Item>}
        {password && <Form.Item name="password" label={row?'新密码':'初始密码'} rules={required} extra={data.passwordRule}>
          <Input.Password maxLength={128} autoComplete="new-password"/>
        </Form.Item>}
        {action==='resetPassword' ? <Alert type="warning" showIcon title="重置会影响该账号加入的所有租户，并撤销其数据库会话。"/> : <>
          <Form.Item name="displayName" label="姓名" rules={required}><Input maxLength={100}/></Form.Item>
          {editing && <small>登录标识仅显示尾号。留空保留原值，输入新值可替换，勾选清除可解绑。</small>}
          <div className="form-row">{identifiers.map(([key,label,max])=><div key={key}>
            <Form.Item noStyle shouldUpdate={(prev,next)=>prev[key+'Clear']!==next[key+'Clear']}>
              {()=> <Form.Item name={key} label={label} rules={key==='email'?[{type:'email',message:'请检查邮箱地址'}]:[]}>
                <Input autoComplete="off" maxLength={max} disabled={saving||form.getFieldValue(key+'Clear')}
                  placeholder={row?.[key]||'选填'}/>
              </Form.Item>}
            </Form.Item>
            {editing && row?.[key] && <Form.Item name={key+'Clear'} valuePropName="checked">
              <Checkbox onChange={e=>{if(e.target.checked)form.setFieldValue(key,undefined);}}>清除{label}</Checkbox>
            </Form.Item>}
          </div>)}</div>
          {!editing && <small>新账号暂不加入租户，可在更多操作中选择“加入当前租户”。</small>}
        </>}
      </Form>
    </Modal>
    <Modal title="账号详情" centered destroyOnHidden open={!!details} footer={null} onCancel={()=>setDetails(undefined)}>
      {details && <Descriptions column={1} bordered size="small" items={[
        ['登录账号',details.username],['姓名',details.displayName],['用户编号',details.userId],
        ...identifiers.map(([key,label])=>[label,details[key]]),
        ['所属租户',details.tenantIds.map(id=>(names.get(id)||'')+' ('+id+')').join('、')],
        ['创建时间',formatTime(details.createTime)],['上次登录',formatTime(details.lastLoginTime)],
        ['上次改密',formatTime(details.pwdChangedAt)],['锁定截止',formatTime(details.pwdLockedUntil)],
      ].map(([label,value])=>({key:label,label,children:value||'—'}))}/>}
    </Modal>
    <Modal title={'用户池审计 · '+(row?.username||'全部账号')} centered width={680} destroyOnHidden open={!!history} footer={null}
      onCancel={()=>setHistory(undefined)}>
      <p>最近 100 条全局操作，租户成员变更请在对应租户的操作审计中查询。</p>
      <Table<Event> rowKey="eventId" size="small" dataSource={history} scroll={{x:540}} columns={[
        {title:'操作时间',dataIndex:'createdAt',render:formatTime},{title:'操作人',dataIndex:'operatorName'},
        {title:'操作',dataIndex:'actionName',render:name=>titles[name]||name},{title:'账号编号',dataIndex:'targetName'},
      ]}/>
    </Modal>
  </>;
}
