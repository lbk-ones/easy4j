import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { Alert, Button, Card, Spin, Table } from 'antd';
import { api, names, type Row } from './shared';
import RedisMetrics from './RedisMetrics';

export default function Snapshot() {
  const { section = '' } = useParams();
  const [data, setData] = useState<Row | null>(null); const [error, setError] = useState(''); const [loading, setLoading] = useState(false);
  const load = () => { setLoading(true); setError(''); api(section).then(setData).catch(e => setError(e.message)).finally(() => setLoading(false)); };
  useEffect(() => { setData(null); load(); }, [section]);
  const rows = data?.records || [];
  const columns: Record<string, string[]> = { idempotency: ['key', 'status', 'expireDate', 'remainingSeconds'], locks: ['key', 'status', 'createDate', 'expireDate', 'remark'], schedule: ['group', 'name', 'status', 'cron', 'nextFireTime'], rpc: ['key', 'type', 'lastUpdate'] };
  const labels: Record<string, string> = { key: '键', status: '状态', expireDate: '到期时间', remainingSeconds: '剩余秒数', createDate: '创建时间', remark: '备注', group: '任务组', name: '任务名称', cron: 'Cron', nextFireTime: '下次执行', type: '节点类型', lastUpdate: '更新时间' };
  return <Card className="surface" title={names[section]} extra={<Button onClick={load}>刷新</Button>}><Spin spinning={loading}>{error && <Alert type="error" message={error} showIcon />}{data?.available === false && <Alert type="warning" message={data.message} showIcon />}{data?.available !== false && data && <><p className="muted">{data.scope} {data.hasMore && ` · 仅显示前 ${data.limit} 条`} {section === 'schedule' && ` · 运行中 ${data.runningCount} 个`}</p>{section === 'redis' ? <RedisMetrics data={data} /> : <Table rowKey={(_, i) => String(i)} dataSource={rows} pagination={false} scroll={{x: 'max-content'}} columns={(columns[section] || []).map(key => ({ title: labels[key], dataIndex: key, render: (v: unknown) => String(v ?? '—') }))} />}</>}</Spin></Card>;
}
