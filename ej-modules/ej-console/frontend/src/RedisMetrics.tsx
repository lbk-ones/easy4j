import { Alert } from 'antd';
import type { Row } from './shared';

type MetricDefinition = {
  label: string;
  unit: 'bytes' | 'clients' | 'times' | 'keys';
};

const metricDefinitions: Record<string, MetricDefinition> = {
  used_memory: { label: '已用内存', unit: 'bytes' },
  maxmemory: { label: '最大内存', unit: 'bytes' },
  connected_clients: { label: '已连接客户端', unit: 'clients' },
  keyspace_hits: { label: '键命中次数', unit: 'times' },
  keyspace_misses: { label: '键未命中次数', unit: 'times' },
  evicted_keys: { label: '已淘汰键数', unit: 'keys' },
};

/** Redis 的内存指标以字节返回，按 1024 换算为易读单位。 */
function formatBytes(value: number): string {
  const units = ['B', 'KiB', 'MiB', 'GiB', 'TiB', 'PiB'];
  let size = value;
  let unitIndex = 0;
  while (size >= 1024 && unitIndex < units.length - 1) {
    size /= 1024;
    unitIndex++;
  }
  return `${new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 2 }).format(size)} ${units[unitIndex]}`;
}

function formatMetric(key: string, value: unknown, unit: MetricDefinition['unit']): string {
  if (value === null || value === undefined || value === '') return '—';
  const number = Number(value);
  if (!Number.isFinite(number) || number < 0) return String(value);
  // Redis 的 maxmemory 为 0 表示没有设置内存上限。
  if (key === 'maxmemory' && number === 0) return '未设置上限';
  if (unit === 'bytes') return formatBytes(number);
  const suffix = unit === 'clients' ? '个' : unit === 'keys' ? '个键' : '次';
  // 计数可能超过 JavaScript 的安全整数范围，保留服务端返回的整数精度。
  const text = String(value);
  const count = /^\d+$/.test(text) ? BigInt(text) : number;
  return `${new Intl.NumberFormat('zh-CN').format(count)} ${suffix}`;
}

export default function RedisMetrics({ data }: { data: Row }) {
  const metrics = data.metrics || {};
  return <>
    <div className="metrics">
      <div><span>连接状态</span><strong>{data.reply === 'PONG' ? '正常（PONG）' : String(data.reply ?? '—')}</strong></div>
      <div><span>响应延迟</span><strong>{data.elapsedMillis == null ? '—' : `${data.elapsedMillis} 毫秒`}</strong></div>
      {Object.entries(metricDefinitions).map(([key, definition]) =>
        Object.prototype.hasOwnProperty.call(metrics, key) && <div key={key}>
          <span>{definition.label}</span>
          <strong>{formatMetric(key, metrics[key], definition.unit)}</strong>
        </div>
      )}
    </div>
    {data.observedAt && <p className="muted">采集时间：{new Date(data.observedAt).toLocaleString('zh-CN')}</p>}
    {data.metricsUnavailable && <Alert message="Redis 统计信息不可用" type="warning" showIcon />}
  </>;
}
