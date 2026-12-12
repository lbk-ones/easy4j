import { useState } from 'react';
import { Alert, Button, Input, Select, Space, Tag } from 'antd';
import { CodeOutlined, PlayCircleOutlined } from '@ant-design/icons';
import type { Snapshot } from './main';
import { options } from './Enterprise';

const endpoints = [
  ['login', '密码登录', 'POST', '用当前租户编号、登录账号和密码换取会话。成功后使用 data.token。'],
  ['me', '当前身份', 'GET', '查看用户编号、姓名、租户、任职机构、部门、应用和权限。此接口不会再次下发令牌。'],
  ['profile', '组织与任职', 'GET', '读取工号、职务、机构和从直属部门到根部门的层级。'],
  ['applications', '可见应用', 'GET', '查看应用入口及各应用与当前用户权限的交集。'],
  ['menus', '导航菜单', 'GET', '按父菜单优先返回，使用 parentCode 与 sortOrder 组织导航，可按应用筛选。'],
  ['check', '权限检查', 'GET', '检查一个权限编码。应用不可见或无权访问时返回 false。业务接口仍应独立鉴权。'],
  ['dictionaries', '字典选项', 'GET', '按编码返回当前租户已启用的选项，停用或不存在时返回空数组。'],
  ['settings', '业务配置', 'GET', '按键读取已发布的配置，返回类型和文本值。未发布的配置不可读。'],
  ['logout', '退出登录', 'POST', '撤销当前本地会话，成功后清空调试令牌。'],
] as const;

/** 调试请求固定发送到同一应用，凭据仅保存在组件内存，不发送控制台认证头或 Cookie。 */
export function ApiWorkbench({data}: {data?: Snapshot}) {
  const [index,setIndex] = useState(0);
  const [token,setToken] = useState('');
  const [username,setUsername] = useState<string>();
  const [password,setPassword] = useState('');
  const [app,setApp] = useState<string>();
  const [value,setValue] = useState<string>();
  const [output,setOutput] = useState('');
  const [busy,setBusy] = useState(false);
  const [id,title,method,description] = endpoints[index];
  const login = id === 'login';
  const scoped = id === 'menus' || id === 'check';
  const choices = id === 'dictionaries' ? data?.dictionaries.map(d => ({label:d.displayName + ' · ' + d.dictCode,value:d.dictCode}))
    : id === 'settings' ? data?.settings.filter(s => Number(s.published) && Number(s.active))
        .map(s => ({label:s.displayName + ' · ' + s.settingCode,value:s.settingCode}))
    : id === 'check' ? options(data,'permission') : undefined;
  const url = new URL('../../../../sauth/' + id, location.href);
  if (scoped && app) url.searchParams.set('appCode',app);
  if (choices && value) url.searchParams.set(id === 'check' ? 'permission' : 'code',value);
  const example = login ? JSON.stringify({username:username || 'lin',password:'<登录密码>',tenantId:data?.tenantId},null,2)
    : 'X-Access-Token: <data.token>';
  async function send() {
    setBusy(true);
    setOutput('');
    try {
      if (login) setToken('');
      const response = await fetch(url, {
        method, credentials:'omit', cache:'no-store', redirect:'error',
        headers:login ? {'Content-Type':'application/json'} : {'X-Access-Token':token.trim()},
        body:login ? JSON.stringify({username,password,tenantId:data?.tenantId}) : undefined,
      });
      const result = await response.json();
      if (login && result.data?.token) {
        setToken(result.data.token);
        result.data.token = '•••••• 已自动填入调试令牌';
      }
      if (id === 'logout' && String(result.code) === '0') setToken('');
      setOutput('HTTP ' + response.status + '\n' + JSON.stringify(result,null,2));
    } catch {
      setOutput('请求失败，请检查当前应用是否启用本地认证服务和内置 RBAC。');
    } finally {
      setPassword('');
      setBusy(false);
    }
  }
  return <section className="panel api-lab">
    <div className="api-list">
      <a href="./sauth-openapi.json" download="sauth-openapi.json">下载 OpenAPI 3.0</a>
      {endpoints.map(([key,label,verb],i) =>
      <button key={key} disabled={busy} className={i === index ? 'chosen' : ''} onClick={() => {
        setIndex(i); setValue(undefined); setOutput(''); setPassword('');
      }}><Tag color={verb === 'POST' ? 'purple' : 'cyan'}>{verb}</Tag>{label}</button>)}</div>
    <div className="api-request">
      <h2>{title}</h2><code>{method} {url.pathname}{url.search}</code>
      <p>{description}</p>
      <Space orientation="vertical" className="full">
        {login ? <>
          <Select placeholder="选择登录账号" showSearch={{optionFilterProp:'label'}} value={username} onChange={setUsername}
            options={data?.members.filter(m=>Number(m.active)).map(m=>({label:m.usernameCn+' · '+m.username,value:m.username}))} />
          <Input.Password value={password} onChange={e=>setPassword(e.target.value)} autoComplete="new-password" placeholder="业务账号密码" />
        </> : <Input.Password value={token} onChange={e=>setToken(e.target.value)} autoComplete="off"
          placeholder="登录后自动填入，也可粘贴 X-Access-Token" />}
        {scoped && <Select allowClear showSearch={{optionFilterProp:'label'}} value={app} onChange={setApp}
          options={options(data,'application')} placeholder="全部应用（可选）" />}
        {choices && <Select showSearch={{optionFilterProp:'label'}} value={value} onChange={setValue}
          placeholder={id==='check' ? '选择权限' : id==='settings' ? '选择已发布配置' : '选择字典'} options={choices} />}
        <pre className="json-view">{example}</pre>
        <Space wrap>
          <Button icon={<PlayCircleOutlined />} type="primary" loading={busy}
            disabled={(login ? !username || !password : !token.trim()) || (!!choices && !value)} onClick={send}>发送请求</Button>
          <Button disabled={busy} onClick={()=>{setToken('');setPassword('');setOutput('');}}>清空凭据</Button>
        </Space>
        <small>凭据仅在当前调试页内存中使用，切换租户或离开页面时清空。登录和退出会实际变更会话。</small>
      </Space>
    </div>
    <div className="api-response">
      <h2><CodeOutlined /> 响应</h2>
      <Alert type="info" showIcon title="EasyResult 以 code 为 0 表示成功，读取 data 获取结果，失败时查看 message。" />
      <pre className="json-view" aria-live="polite">{output || '发送请求后，在这里查看响应。'}</pre>
    </div>
  </section>;
}
