/*
 * 控制台 JSON 中的长整型可能序列化为字符串。流水号保持原文，时间与统计值在展示前转换。
 */
export type LongValue = number | string;
export const date = (value?: LongValue | null) => value == null ? '—' : new Date(Number(value)).toLocaleString('zh-CN', { hour12: false });
export const number = (value?: LongValue | null) => value == null ? '—' : Number(value).toLocaleString('zh-CN', { maximumFractionDigits: 2 });

/**
 * 使用控制台相对路径访问当前应用的调度接口，写入统一提交同源 JSON。
 *
 * @param path 调度接口下的相对路径与查询串
 * @param signal 可选的请求取消信号
 * @param body 写入请求数据，未传时执行查询
 * @returns 接口返回的 JSON 数据
 * @throws 请求失败或返回内容无效时抛出页面可展示的错误
 */
export async function request<T>(path: string, signal?: AbortSignal, body?: object): Promise<T> {
  const response = await fetch('api/schedule/' + path, {
    credentials: 'same-origin', cache: 'no-store', signal,
    ...(body == null ? {} : { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }),
  });
  const data = await response.json().catch(() => null);
  if (!response.ok || data == null) {
    throw new Error(data?.message || (response.status === 404 && body == null
      ? '当前应用未提供任务调度接口' : '请求失败（' + response.status + '）'));
  }
  return data as T;
}
