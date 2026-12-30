export const endpoint = '../../api/sauth';

/** 先回到应用上下文，再拼接认证端提供的业务前缀，保留应用部署路径。 */
export const sauthUrl = (name: string, prefix = '') =>
  new URL('../../../..' + prefix + '/sauth/' + name, location.href);

/** 只调整业务身份和租户路径，管理接口和 OAuth2 沿用静态文档的地址。 */
export async function prefixedOpenApi(prefix: string) {
  const spec = await api('./sauth-openapi.json');
  spec.paths = Object.fromEntries(Object.entries(spec.paths).map(([path, operation]) =>
    [path.startsWith('/sauth/') ? prefix + path : path, operation]));
  return new Blob([JSON.stringify(spec, null, 2)], { type: 'application/json' });
}

export const formatTime = (time?: number | string) => !time ? '—' :
  new Date(Number(time) || time).toLocaleString('zh-CN', { hour12: false });

export async function api(url: string, command?: object) {
  const response = await fetch(url, command ? {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Sauth-Admin': '1' },
    body: JSON.stringify(command),
  } : { cache: 'no-store' });
  const result = await response.json();
  if (!response.ok || result.status === 0) throw new Error(result.message || '请求失败');
  return result;
}
