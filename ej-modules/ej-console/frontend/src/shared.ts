export type Row = Record<string, any>;
export const names: Record<string, string> = { logs: '日志中心', idempotency: '幂等记录', locks: '数据库锁', quartz: 'Quartz 调度', rpc: 'RPC 注册中心', redis: 'Redis 监控', datasources: '数据源管理', metrics: '指标管理', security: '权限管理', flyway: 'Flyway 脚本管理' };

export async function api(path: string, signal?: AbortSignal): Promise<any> {
  // 相对当前页面请求，兼容应用上下文路径和独立 Servlet。
  const response = await fetch('api/' + path, { credentials: 'same-origin', signal });
  if (!response.ok) throw new Error('请求失败（' + response.status + '）');
  const data = await response.json();
  if (data && data.status === 0 && data.message) throw new Error(data.message);
  return data;
}
