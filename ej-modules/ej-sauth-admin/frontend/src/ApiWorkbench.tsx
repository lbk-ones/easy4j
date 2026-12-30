import { LoginRequest } from './LoginRequest';
import { useState } from 'react';
import { Alert, App, Button, Input, Select, Space, Tag } from 'antd';
import { CodeOutlined, PlayCircleOutlined } from '@ant-design/icons';
import type { Snapshot } from './main';
import { options } from './Enterprise';
import { AdminRequest, adminEndpoints } from './AdminRequest';
import { CredentialReceipt } from './ApplicationAccess';
import { prefixedOpenApi, sauthUrl } from './adminApi';

const endpoints = [
  ['login', '用户登录', 'POST', '通过 GET /sauth/login-options 获取登录方式，按需获取 /sauth/challenge。成功后自动填入会话令牌。'],
  ['me', '当前身份', 'GET', '查看用户编号、姓名、租户、任职机构、部门、应用和权限。此接口不会再次下发令牌。'],
  ['profile', '组织与任职', 'GET', '读取工号、职务、机构和从直属部门到根部门的层级。'],
  ['applications', '可见应用', 'GET', '查看应用入口及各应用与当前用户权限的交集。'],
  ['menus', '导航菜单', 'GET', '按父菜单优先返回，使用 parentCode 与 sortOrder 组织导航，可按应用筛选。'],
  ['check', '权限检查', 'GET', '检查一个权限编码。应用不可见或无权访问时返回 false。业务接口仍应独立鉴权。'],
  ['dictionaries', '字典选项', 'GET', '按编码返回当前租户已启用的选项，停用或不存在时返回空数组。'],
  ['settings', '业务配置', 'GET', '按键读取已发布的配置，返回类型和文本值。未发布的配置不可读。'],
  ['logout', '退出登录', 'POST', '撤销当前本地会话，成功后清空调试令牌。'],
  ...adminEndpoints,
  ['introspect', '令牌内省', 'POST', '检查当前应用签发的访问令牌。请使用应用后端持有的客户端密钥。'],
] as const;

/** 业务、管理和 OAuth2 凭据分开使用。仅管理端点允许发送浏览器已有的控制台认证。 */
export function ApiWorkbench({data,reload}: {data?: Snapshot;reload:()=>Promise<void>}) {
  const {modal,message} = App.useApp();
  const [client,setClient] = useState<string>();
  const [secret,setSecret] = useState('');
  const [access,setAccess] = useState('');
  const [index,setIndex] = useState(0);
  const [token,setToken] = useState('');
  const [app,setApp] = useState<string>();
  const [value,setValue] = useState<string>();
  const [output,setOutput] = useState('');
  const [busy,setBusy] = useState(false);
  const [id,title,method,description] = endpoints[index];
  const login = id === 'login';
  const admin = id.startsWith('admin/');
  const inspect = id === 'introspect';
  const clients = (data?.applications ?? []).filter(r=>!!r.clientId);
  const selected = clients.find(r=>r.clientId===client);
  const clientProblem = !clients.length ? '当前租户没有已签发密钥的应用，请先在应用管理中创建应用或签发密钥。'
    : selected && !Number(selected.active) ? '该应用已停用。请先在应用管理中启用。'
    : selected && !selected.redirectUri ? '该应用未配置授权回调地址。请先在应用管理中编辑应用，填写精确回调地址。'
    : undefined;
  const scoped = id === 'menus' || id === 'check';
  const choices = id === 'dictionaries' ? data?.dictionaries.map(d => ({label:d.displayName + ' · ' + d.dictCode,value:d.dictCode}))
    : id === 'settings' ? data?.settings.filter(s => Number(s.published) && Number(s.active))
        .map(s => ({label:s.displayName + ' · ' + s.settingCode,value:s.settingCode}))
    : id === 'check' ? options(data,'permission') : undefined;
  const prefix = data?.apiPrefix ?? '';
  const url = admin || inspect
    ? new URL(admin ? '../../api/sauth/' + id.slice(6) : '../../../../oauth2/introspect', location.href)
    : sauthUrl(id, prefix);
  if (scoped && app) url.searchParams.set('appCode',app);
  if (choices && value) url.searchParams.set(id === 'check' ? 'permission' : 'code',value);
  const example = inspect ? 'Authorization: Basic <客户端凭据>\n\ntoken=<access_token>' : 'X-Access-Token: <data.token>';
  async function send(body?:object) {
    setBusy(true);
    setOutput('');
    try {
      const headers:Record<string,string> = admin ? {'X-Sauth-Admin':'1','Content-Type':'application/json'}
        : inspect ? {Authorization:'Basic ' + btoa(client + ':' + secret)}
        : {'X-Access-Token':token.trim()};
      const response = await fetch(url, {
        method, credentials:admin ? 'same-origin' : 'omit', cache:'no-store', redirect:'error', headers,
        body:admin ? JSON.stringify(body) : inspect ? new URLSearchParams({token:access,token_type_hint:'access_token'})
          : undefined,
      });
      const result = await response.json();
      if (admin && result.clientSecret) {
        modal.info({title:'应用凭据',width:540,centered:true,mask:{closable:false},keyboard:false,
          content:<CredentialReceipt credentials={{clientId:result.clientId,clientSecret:result.clientSecret}}/>,
          okText:'已保存，关闭'});
        result.clientSecret = '•••••• 仅在本次凭据窗口显示';
      }
      if (admin && response.ok && !id.startsWith('admin/users')) await reload();
      if (id === 'logout' && String(result.code) === '0') setToken('');
      setOutput('HTTP ' + response.status + '\n' + JSON.stringify(result,null,2));
    } catch {
      setOutput('请求失败，请检查当前应用是否启用本地认证服务和内置 RBAC。');
    } finally {
      setSecret(''); setAccess('');
      setBusy(false);
    }
  }
  return <section className="panel api-lab">
    <div className="api-list">
      <a href="./sauth-openapi.json" download="sauth-openapi.json" onClick={async event => {
        if (!prefix) return;
        event.preventDefault();
        try {
          const link = document.createElement('a');
          link.download = 'sauth-openapi.json';
          link.href = URL.createObjectURL(await prefixedOpenApi(prefix));
          link.click();
          window.setTimeout(() => URL.revokeObjectURL(link.href), 1000);
        } catch {
          message.error('下载接口文档失败，请重试。');
        }
      }}>下载 OpenAPI 3.0</a>
      {endpoints.map(([key,label,verb],i) => <div key={key}>
      {['login','admin/applications','introspect'].includes(key) &&
        <small className="api-category">{key === 'login' ? '业务身份' : key === 'introspect' ? 'OAuth2' : '管理接口'}</small>}
      <button disabled={busy} className={i === index ? 'chosen' : ''} onClick={() => {
        setIndex(i); setValue(undefined); setOutput(''); setSecret(''); setAccess('');
      }}><Tag color={verb === 'POST' ? 'purple' : 'cyan'}>{verb}</Tag>{label}</button></div>)}</div>
    <div className="api-request">
      <h2>{title}</h2><code>{method} {url.pathname}{url.search}</code>
      <p>{login ? description.replaceAll('/sauth/', prefix + '/sauth/') : description}</p>
      {inspect && !data?.oauth2Enabled ? <Alert type="info" title="请先启用 easy4j.sauth.oauth2.server-enabled"/> :
        login ? <LoginRequest key={data?.tenantId + '/' + prefix} data={data} busy={busy} setBusy={setBusy} setToken={setToken} setOutput={setOutput}/> :
        admin ? data?.tenantId ? <AdminRequest key={id} data={data} id={id} busy={busy} send={send}/>
        : <Alert type="info" title="请先创建并选择租户"/> : <Space orientation="vertical" className="full">
        {inspect ? <>
          <Select placeholder="选择客户端" aria-label="选择客户端" allowClear showSearch={{optionFilterProp:'label'}}
            value={selected?.clientId} disabled={busy || !clients.length} onChange={id=>{
              setClient(id); setSecret(''); setAccess(''); setOutput('');
            }}
            options={clients.map(r=>({
              label:r.displayName+' · '+r.appCode+' · '+r.clientId+(!Number(r.active) ? '（停用）' : !r.redirectUri ? '（缺少回调）' : ''),
              value:r.clientId!
            }))}/>
          {clientProblem && <Alert showIcon type="warning" title={clientProblem}
            action={<a href="#applications">应用管理</a>}/>}
          {selected && !clientProblem && <small>已选客户端 <code>{selected.clientId}</code></small>}
          <Input.Password autoComplete="new-password" value={secret} onChange={e=>setSecret(e.target.value)} placeholder="客户端密钥"/>
          <Input.Password autoComplete="off" value={access} onChange={e=>setAccess(e.target.value)} placeholder="访问令牌 access_token"/>
        </> : <Input.Password value={token} onChange={e=>setToken(e.target.value)} autoComplete="off"
          placeholder="登录后自动填入，也可粘贴 X-Access-Token" />}
        {scoped && <Select allowClear showSearch={{optionFilterProp:'label'}} value={app} onChange={setApp}
          options={options(data,'application')} placeholder="全部应用（可选）" />}
        {choices && <Select showSearch={{optionFilterProp:'label'}} value={value} onChange={setValue}
          placeholder={id==='check' ? '选择权限' : id==='settings' ? '选择已发布配置' : '选择字典'} options={choices} />}
        <pre className="json-view">{example}</pre>
        <Space wrap>
          <Button icon={<PlayCircleOutlined />} type="primary" loading={busy}
            disabled={(inspect ? !selected || !!clientProblem || !secret || !access : !token.trim()) || (!!choices && !value)}
            onClick={()=>send()}>发送请求</Button>
          <Button disabled={busy} onClick={()=>{setToken('');setSecret('');setAccess('');setOutput('');}}>清空凭据</Button>
        </Space>
        <small>凭据仅在当前调试页内存中使用，切换租户或离开页面时清空。登录和退出会实际变更会话。</small>
      </Space>}
    </div>
    <div className="api-response">
      <h2><CodeOutlined /> 响应</h2>
      <Alert type="info" showIcon title={admin ? '管理接口使用控制台认证，写入会立即生效并记录审计。'
        : inspect ? 'active 表示令牌是否仍有效。密钥和令牌将在请求后清空。'
        : 'EasyResult 以 code 为 0 表示成功，读取 data 获取结果，失败时查看 message。'}/>
      <pre className="json-view" aria-live="polite">{output || '发送请求后，在这里查看响应。'}</pre>
    </div>
  </section>;
}
