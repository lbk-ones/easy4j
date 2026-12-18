export const endpoint = '../../api/sauth';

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
