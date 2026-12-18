import { useEffect, useRef, useState } from 'react';
import { Alert, App, Button, Form, Input, Space, Typography } from 'antd';
import { AppstoreOutlined, UploadOutlined } from '@ant-design/icons';
import type { Row } from './main';

export type Credentials = {clientId: string; clientSecret: string};

export function CredentialReceipt({credentials}: {credentials: Credentials}) {
  return <div className="credential-receipt">
    <Alert type="warning" showIcon title="请立即保存客户端密钥。关闭后无法再次查看。" />
    <p>客户端标识</p>
    <Typography.Paragraph code copyable>{credentials.clientId}</Typography.Paragraph>
    <p>客户端密钥</p>
    <Typography.Paragraph code copyable>{credentials.clientSecret}</Typography.Paragraph>
    <small>仅保存在应用后端，不要写入前端、日志或代码仓库。</small>
  </div>;
}

function iconSource(url?: string) {
  return url && /^\/e4j\/files\/[0-9a-f]{32}$/.test(url) ? '../../../..' + url : undefined;
}

export function AppMark({item}: {item: Row}) {
  const src = iconSource(item.iconUrl);
  const [failed, setFailed] = useState('');
  return <span className="client-icon">
    {src && failed !== src ? <img src={src} onError={()=>setFailed(src)} alt="" /> : <AppstoreOutlined />}
  </span>;
}

function IconPicker({url, value, onChange, id}: {
  url?: string; value?: File | null; onChange?: (file: File | null | undefined) => void; id?: string;
}) {
  const {message} = App.useApp();
  const input = useRef<HTMLInputElement>(null);
  const [preview,setPreview] = useState<string>();
  useEffect(()=>{
    if (!value) { setPreview(value === null ? undefined : iconSource(url)); return; }
    const src = URL.createObjectURL(value);
    setPreview(src);
    return ()=>URL.revokeObjectURL(src);
  }, [value,url]);
  return <Space wrap>
    <span className="client-icon">{preview ? <img src={preview} alt="图标预览"/> : <AppstoreOutlined/>}</span>
    <input id={id} ref={input} type="file" hidden style={{display:'none'}} accept="image/png,image/jpeg" onChange={event=>{
      const file = event.target.files?.[0];
      event.target.value = '';
      if (!file) return;
      if (!['image/png','image/jpeg'].includes(file.type) || file.size > 512 * 1024) {
        message.error('请选择不超过 512 KiB 的 PNG 或 JPEG 图标');
        return;
      }
      onChange?.(file);
    }}/>
    <Button icon={<UploadOutlined/>} onClick={()=>input.current?.click()}>{preview ? '更换图标' : '上传图标'}</Button>
    {value ? <Button type="text" onClick={()=>onChange?.(undefined)}>撤回选择</Button>
      : url && <Button type="text" onClick={()=>onChange?.(value === null ? undefined : null)}>
        {value === null ? '恢复图标' : '移除图标'}</Button>}
  </Space>;
}

export function ClientFields({row,iconsEnabled,oauth2Enabled}: {
  row?: Row; iconsEnabled: boolean; oauth2Enabled: boolean;
}) {
  return <>
    {iconsEnabled ? <Form.Item name="iconFile" label="应用图标" extra="PNG 或 JPEG，宽高不超过 1024 像素，最大 512 KiB。">
      <IconPicker url={row?.iconUrl} />
    </Form.Item> : <Form.Item label="应用图标">
      <small>启用 ej-storage 的托管文件服务后可上传图标。</small>
    </Form.Item>}
    <Form.Item name="entryUrl" label="应用入口" extra="工作台跳转到应用后端的登录起点。单点登录使用 HTTPS，本机调试允许 HTTP。">
      <Input maxLength={1024} placeholder="https://app.example.org/start"/>
    </Form.Item>
    <div className="client-settings">
      <strong>OAuth2 接入</strong>
      {!oauth2Enabled && <Alert type="info" title="单点登录尚未启用。可先登记应用，启用 easy4j.sauth.oauth2.server-enabled 后接入。"/>}
      {row?.clientId ? <>
        <Typography.Paragraph copyable={{text:row.clientId}}>客户端标识 <code>{row.clientId}</code></Typography.Paragraph>
        <small>最近签发于 {new Date(Number(row.secretIssuedAt)).toLocaleString('zh-CN')}，遗失密钥时请重新签发。</small>
      </> : <p>{row ? '请在应用列表中签发客户端密钥。' : '保存后将显示一次客户端标识和密钥。'}</p>}
      <Form.Item name="redirectUri" label="授权回调地址" extra="精确匹配，留空关闭授权码模式。">
        <Input maxLength={1024} placeholder="https://app.example.org/callback"/>
      </Form.Item>
      <Form.Item name="allowedScopes" label="允许的授权范围" extra="使用空格分隔。profile 返回账号资料，permissions 返回本应用有效权限。">
        <Input maxLength={512} placeholder="profile"/>
      </Form.Item>
    </div>
  </>;
}

export async function uploadIcon(endpoint: string, tenant: number, code: string, file: File) {
  const url = new URL(endpoint + '/applications/icon',location.href);
  url.searchParams.set('tenantId', String(tenant));
  url.searchParams.set('code',code);
  const response = await fetch(url, {method:'POST',credentials:'same-origin',redirect:'error',
    headers:{'X-Sauth-Admin':'1','Content-Type':file.type},body:file});
  const result = await response.json();
  if (!response.ok || !result.iconUrl) throw new Error(result.message || '图标上传失败');
  return result.iconUrl;
}
