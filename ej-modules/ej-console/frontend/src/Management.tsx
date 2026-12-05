import { useEffect, useState } from 'react';
import { Alert, Button, Card, Collapse, Empty, Input, Space, Table, Tabs } from 'antd';
import { api, names, type Row } from './shared';

const columnsBySection: Record<string, Array<[string, string]>> = {
  datasources: [['name', '数据源标识'], ['type', '连接池类型']],
  metrics: [['name', '指标名称'], ['description', '说明'], ['type', '类型'], ['unit', '单位'], ['tags', '标签名称'], ['measurements', '指标值']],
  users: [['user_id', '用户 ID'], ['username', '用户名'], ['username_cn', '姓名'], ['nick_name', '昵称'], ['is_enabled', '启用'], ['is_deleted', '已删除']],
  sessions: [['session_id', '会话 ID'], ['username', '用户名'], ['user_id', '用户 ID'], ['ip', 'IP 地址'], ['is_invalid', '在线状态'], ['create_time', '创建时间'], ['last_update_time', '更新时间']],
  flyway: [['version', '版本'], ['description', '描述'], ['type', '类型'], ['state', '状态'], ['script', '脚本'], ['installedOn', '执行时间'], ['executionTime', '耗时（毫秒）']],
};

/** 管理页只展示服务端明确允许返回的字段。 */
export default function Management({ section }: { section: string }) {
  const [kind, setKind] = useState('users');
  const [name, setName] = useState('');
  const [query, setQuery] = useState('');
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Row | null>(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);
  const [refresh, setRefresh] = useState(0);

  useEffect(() => {
    let active = true;
    const params = new URLSearchParams();
    if (section === 'security') params.set('kind', kind);
    if (section === 'metrics') {
      params.set('page', String(page));
      if (query) params.set('name', query);
    }
    setLoading(true);
    setError('');
    setData(null);
    api(section + (params.size ? '?' + params : ''))
      .then(result => { if (active) setData(result); })
      .catch((reason: Error) => { if (active) setError(reason.message); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [section, kind, query, page, refresh]);

  const fields = columnsBySection[section === 'security' ? kind : section] || [];
  const columns = fields.map(([key, title]) => ({
    title,
    dataIndex: key,
    render: (value: unknown) => {
      if (Array.isArray(value)) {
        return value.map(item => typeof item === 'object' && item !== null
          ? `${item.statistic}：${item.value ?? '—'}` : String(item)).join('、') || '—';
      }
      return value === null || value === undefined || value === '' ? '—' : String(value);
    },
  }));
  const system = data?.systemMetrics;
  const summary = data?.summary || {};
  const percent = (value: unknown) => typeof value === 'number' && Number.isFinite(value) ? `${(value * 100).toFixed(2)}%` : '—';
  const memory = (value: unknown) => typeof value === 'number' && Number.isFinite(value) && value >= 0 ? `${(value / 1024 / 1024).toFixed(2)} MiB` : '—';
  const count = (value: unknown, unit: string) => typeof value === 'number' && Number.isFinite(value) ? `${new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 0 }).format(value)} ${unit}` : '—';
  const duration = (value: unknown) => {
    if (typeof value !== 'number' || !Number.isFinite(value) || value < 0) return '—';
    const seconds = Math.floor(value);
    return `${Math.floor(seconds / 86400)} 天 ${Math.floor(seconds % 86400 / 3600)} 小时 ${Math.floor(seconds % 3600 / 60)} 分钟`;
  };
  return <Card className="surface" title={names[section]} extra={<Button onClick={() => setRefresh(value => value + 1)}>刷新</Button>}>
    {section === 'security' && <Tabs activeKey={kind} onChange={setKind} items={[{ key: 'users', label: '用户' }, { key: 'sessions', label: '会话' }]} />}
    {section === 'metrics' && <Space className="filters"><Input value={name} onChange={event => setName(event.target.value)} placeholder="输入指标名称" allowClear onPressEnter={() => { setPage(1); setQuery(name); }} /><Button type="primary" onClick={() => { setPage(1); setQuery(name); }}>查询</Button></Space>}
    {error && <Alert type="error" message={error} showIcon />}
    {data?.available === false && <Alert type="warning" message={data.message} showIcon />}
    {section === 'metrics' && system && <div className="metrics" style={{ marginBottom: 20 }}>
      <div><span>系统 CPU 使用率</span><strong>{percent(system.systemCpuUsagePercentage)}</strong></div>
      <div><span>进程 CPU 使用率</span><strong>{percent(system.jvmCpuUsagePercentage)}</strong></div>
      <div><span>JVM 已用内存</span><strong>{memory(summary.jvmMemoryUsed)}</strong></div>
      <div><span>系统已用内存</span><strong>{memory(system.systemMemoryUsed)}</strong></div>
    </div>}
    {section === 'metrics' && data?.systemMetricsUnavailable && <Alert type="warning" message="系统指标快照不可用，仍可查询指标注册表" showIcon />}
    {section === 'metrics' && data?.available && <>
      <h3>常用指标</h3>
      <div className="metrics" style={{ marginBottom: 20 }}>
        <div><span>JVM 线程 / GC 次数</span><strong>{count(summary.jvmThreadsLive, '个')} / {count(summary.jvmGcCount, '次')}</strong></div>
        <div><span>HTTP 请求总数</span><strong>{count(summary.httpRequests, '次')}</strong></div>
        <div><span>HTTP 累计耗时</span><strong>{typeof summary.httpTotalTime === 'number' ? `${summary.httpTotalTime.toFixed(2)} 秒` : '—'}</strong></div>
        <div><span>线程池活动 / 排队</span><strong>{count(summary.executorActive, '个')} / {count(summary.executorQueued, '个')}</strong></div>
        <div><span>线程池已完成任务</span><strong>{count(summary.executorCompleted, '次')}</strong></div>
        <div><span>进程运行时长</span><strong>{duration(summary.processUptime)}</strong></div>
        <div><span>定时任务执行次数</span><strong>{count(summary.tasksScheduled, '次')}</strong></div>
        <div><span>Tomcat 当前活跃会话</span><strong>{count(summary.tomcatSessions, '个')}</strong></div>
        <div><span>Tomcat 已创建会话</span><strong>{count(summary.tomcatSessionsCreated, '个')}</strong></div>
      </div>
      <p className="muted">计数与耗时为当前应用启动以来的累计值，线程池和 HTTP 指标按标签维度汇总；“—”表示指标未注册。</p>
    </>}
    {data?.available && <p className="muted">{data.scope}{data.hasMore && section !== 'metrics' && ` · 仅显示前 ${data.limit} 条`}</p>}
    {section === 'metrics' && data?.available && ((data.groups || []).length ? <Collapse items={(data.groups || []).map((group: Row) => ({
      key: group.prefix,
      label: `${group.prefix}（${group.records.length} 项）`,
      children: <div className="metric-list">{group.records.map((metric: Row, index: number) => <article className="metric-record" key={index}>
        <strong>{metric.name}</strong>
        {metric.description && <p>{metric.description}</p>}
        <div className="metric-details"><span>类型：{metric.type || '—'}</span><span>单位：{metric.unit || '—'}</span><span>标签：{metric.tags?.join('、') || '—'}</span></div>
        <div className="metric-values">{(metric.measurements || []).map((item: Row, i: number) => <span key={i}>{item.statistic}：{item.value ?? '—'}</span>)}</div>
      </article>)}</div>,
    }))} /> : <Empty description="没有匹配的指标" />)}
    {section !== 'metrics' && (loading || data?.available) && <Table rowKey={(_, index) => String(index)} loading={loading} columns={columns} dataSource={data?.records || []} pagination={false} scroll={{ x: 'max-content' }} />}
    {section === 'metrics' && data?.available && <Space style={{ marginTop: 16 }}><Button disabled={page === 1} onClick={() => setPage(page - 1)}>上一页</Button><span>第 {page} 页 · 共 {data.totalGroups} 组</span><Button disabled={!data.hasMore} onClick={() => setPage(page + 1)}>下一页</Button></Space>}
  </Card>;
}
