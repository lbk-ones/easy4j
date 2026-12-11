import { Alert, Button, Card, Descriptions, Empty, Select, Space, Spin, Table, Tabs, Tag } from 'antd';
import { useEffect, useRef, useState } from 'react';
import RedisMetrics from './RedisMetrics';
import { api } from './shared';
import type { Row } from './shared';
import './redis-monitor.less';

type Values = Record<string, number | string | undefined>;
type Point = { sampledAt: number | string; status: string; values: Values };
type Node = { status: string; sampledAt: number | string; latencyMillis?: number; info: Record<string, string> };
type Cache = { id: string; name: string; type: 'standard' | 'fallback'; circuit?: string; counts: Values; metrics: Values };
type Report = {
  available: boolean;
  message?: string;
  intervalMillis: number | string;
  observedAt: number | string;
  node?: Node;
  instanceMetrics: Values;
  cacheMetrics: Values;
  openCircuits: number;
  caches: Cache[];
  instanceTrend: Point[];
  cacheTrend: Point[];
};

const nf = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 2 });
const time = (value: number | string) => new Date(Number(value)).toLocaleTimeString('zh-CN', { hour12: false });
const number = (value: Values[string]) => value == null ? '—' : nf.format(Number(value));
const percent = (value: Values[string]) => value == null ? '—' : `${nf.format(Number(value) * 100)}%`;
const seconds = (value: Values[string], unit: string) => value == null ? '—' : `${number(value)} ${unit}`;
const count = (value: Values[string]) => value == null ? '—'
  : /^\d+$/.test(String(value)) ? nf.format(BigInt(String(value))) : number(value);
const bytes = (value: Values[string]) => {
  if (value == null) return '—';
  let size = Number(value);
  const units = ['B', 'KiB', 'MiB', 'GiB', 'TiB'];
  let index = 0;
  while (size >= 1024 && index < units.length - 1) { size /= 1024; index += 1; }
  return `${nf.format(size)} ${units[index]}`;
};

const nodeStates: Record<string, string> = {
  ready: '已连接', offline: '连接失败', disabled: 'Redis 已关闭', unconfigured: '缺少可用连接',
  infoUnavailable: '已连接 · INFO 不可用', stale: '快照已过期',
};
const circuitStates: Record<string, string> = { closed: '正常', open: '熔断', probing: '探测中' };
const loadReasons = [
  ['LOAD_MISS', '缓存未命中'], ['LOAD_REDIS_ERROR', 'Redis 读取异常'], ['LOAD_CIRCUIT', '熔断旁路'],
  ['LOAD_DISABLED', 'Redis 关闭或无模板'], ['LOAD_NO_KEY', '缺少业务键'], ['LOAD_REFRESH', '强制刷新'],
] as const;

type Series = { key: string; name: string; color: string; render: (value: Values[string]) => string };
const redisHit: Series = { key: 'hitRatio', name: 'Redis 实例', color: '#5134a8', render: percent };
const cacheHit: Series = { key: 'hitRatio', name: '业务缓存', color: '#008579', render: percent };

function Chart({ title, series, from, until, gap, ratio, inspect }:
  { title: string; series: { metric: Series; points: Point[] }[]; from: number; until: number;
    gap: number; ratio?: boolean; inspect?: () => void }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const [focus, setFocus] = useState<number>();
  const hasValues = series.some(({ metric, points }) => points.some(point => point.values[metric.key] != null));
  useEffect(() => {
    const element = canvas.current;
    if (!element) return;
    const draw = () => {
      const width = element.clientWidth;
      if (width < 5) return;
      const height = 132;
      const scale = window.devicePixelRatio || 1;
      element.width = width * scale;
      element.height = height * scale;
      const context = element.getContext('2d');
      if (!context) return;
      context.scale(scale, scale);
      context.strokeStyle = '#e9e8f1';
      const top = 8;
      const bottom = height - 10;
      const left = 6;
      const right = width - 6;
      for (let row = 0; row <= 4; row += 1) {
        const y = top + row * (bottom - top) / 4;
        context.beginPath(); context.moveTo(left, y); context.lineTo(right, y); context.stroke();
      }
      const maximum = ratio ? 1 : Math.max(0.001, ...series.flatMap(({ metric, points }) =>
        points.map(point => Number(point.values[metric.key] ?? 0))));
      series.forEach(({ metric, points }) => {
        context.strokeStyle = metric.color;
        context.fillStyle = metric.color;
        context.lineWidth = 1.8;
        let previous = 0;
        let connected = false;
        context.beginPath();
        points.forEach(point => {
          const at = Number(point.sampledAt);
          const value = point.values[metric.key];
          if (value == null) { connected = false; return; }
          const x = left + Math.min(1, Math.max(0, (at - from) / Math.max(1, until - from))) * (right - left);
          const y = bottom - Math.min(1, Number(value) / maximum) * (bottom - top);
          if (connected && at - previous <= gap) context.lineTo(x, y);
          else { context.moveTo(x - 1.5, y); context.lineTo(x + 1.5, y); context.moveTo(x, y); }
          connected = true;
          previous = at;
        });
        context.stroke();
      });
    };
    draw();
    const observer = new ResizeObserver(draw);
    observer.observe(element);
    return () => observer.disconnect();
  }, [series, from, until, gap, ratio]);

  const choose = (clientX: number, bounds: DOMRect) => {
    const at = from + (until - from) * (clientX - bounds.left) / bounds.width;
    const nearest = series.flatMap(({ points }) => points).reduce<number | undefined>((candidate, point) => {
      const observed = Number(point.sampledAt);
      return candidate == null || Math.abs(at - observed) < Math.abs(at - candidate) ? observed : candidate;
    }, undefined);
    setFocus(nearest);
  };
  const visibleFocus = focus != null && focus >= from ? focus : undefined;
  return <Card size="small" title={title} className="redis-chart"
    extra={inspect && <Button type="link" size="small" onClick={inspect}>查看业务缓存</Button>}>
    <div className="redis-chart-legend">{series.map(({ metric, points }) =>
      <span key={metric.name}><i style={{ backgroundColor: metric.color }} />{metric.name}
        <strong>{metric.render((visibleFocus == null ? points.at(-1)
          : points.reduce<Point | undefined>((candidate, point) => {
            const distance = Math.abs(Number(point.sampledAt) - visibleFocus);
            return distance <= gap / 3 && (candidate == null
              || distance < Math.abs(Number(candidate.sampledAt) - visibleFocus)) ? point : candidate;
          }, undefined))?.values[metric.key])}</strong></span>)}</div>
    {hasValues ? <><canvas ref={canvas} role="img" aria-label={title + '的时间趋势'}
      onPointerDown={event => choose(event.clientX, event.currentTarget.getBoundingClientRect())} />
      <div className="redis-chart-axis"><span>{time(from)}</span>
        {visibleFocus != null && <button type="button" onClick={() => setFocus(undefined)}>采样 {time(visibleFocus)} · 返回最新</button>}
        <span>{time(until)}</span></div></>
      : <div className="redis-no-series">等待可用样本</div>}
  </Card>;
}

function Summary({ report }: { report: Report }) {
  const info = report.node?.info ?? {};
  const cards = [
    ['Redis 连接', nodeStates[report.node?.status ?? ''] ?? '等待采样'],
    ['Redis 命令 / 秒', number(report.instanceMetrics.qps)],
    ['Redis 已用内存', bytes(info.used_memory)],
    ['Redis 窗口命中率', percent(report.instanceMetrics.hitRatio)],
    ['业务窗口命中率', percent(report.cacheMetrics.hitRatio)],
    ['业务回源 / 秒', number(report.cacheMetrics.loadPerSecond)],
  ];
  return <>
    <div className="redis-kpis">{cards.map(([label, value]) =>
      <div key={label}><span>{label}</span><strong>{value}</strong></div>)}</div>
    <div className="redis-signals">
      {report.node?.status === 'infoUnavailable' && <Tag color="warning">Redis 运行指标暂不可用</Tag>}
      {report.node?.status === 'offline' && <Tag color="error">Redis 连接失败</Tag>}
      {report.node?.status === 'stale' && <Tag color="warning">实例样本已过期</Tag>}
      {report.openCircuits > 0 && <Tag color="error">{report.openCircuits} 个缓存正在熔断或探测</Tag>}
      {Number(report.instanceMetrics.evictedPerSecond ?? 0) > 0 && <Tag color="warning">当前窗口发生内存淘汰</Tag>}
      <span>回源失败率 {percent(report.cacheMetrics.loadErrorRatio)}</span>
    </div>
  </>;
}

function NodeDetails({ report }: { report: Report }) {
  const node = report.node;
  if (!node) return <Empty description="等待 Redis 实例采样" />;
  const i = node.info;
  const ratio = report.instanceMetrics.memoryRatio;
  const fields = [
    ['连接状态', nodeStates[node.status] ?? node.status], ['采样时间', time(node.sampledAt)],
    ['Redis 版本', i.redis_version ?? '—'], ['运行模式 / 角色', [i.redis_mode, i.role].filter(Boolean).join(' / ') || '—'],
    ['运行时间', seconds(i.uptime_in_seconds, '秒')], ['PING 往返', seconds(node.latencyMillis, '毫秒')],
    ['已用 / 峰值内存', `${bytes(i.used_memory)} / ${bytes(i.used_memory_peak)}`], ['RSS 内存', bytes(i.used_memory_rss)],
    ['最大内存 / 使用率', i.maxmemory === '0' ? '未设置上限' : `${bytes(i.maxmemory)} / ${percent(ratio)}`],
    ['内存碎片率', number(i.mem_fragmentation_ratio)], ['已连接 / 阻塞客户端', `${number(i.connected_clients)} / ${number(i.blocked_clients)}`],
    ['淘汰策略', i.maxmemory_policy ?? '—'], ['窗口淘汰 / 过期', `${number(report.instanceMetrics.evictedPerSecond)} / ${number(report.instanceMetrics.expiredPerSecond)} 键/秒`],
    ['网络流入 / 流出', `${bytes(report.instanceMetrics.inputBytesPerSecond)} / ${bytes(report.instanceMetrics.outputBytesPerSecond)} 每秒`],
    ['拒绝连接 / 错误响应', `${number(report.instanceMetrics.rejectedPerSecond)} / ${number(report.instanceMetrics.errorsPerSecond)} 次/秒`],
  ];
  const keyspace = Object.entries(i).filter(([key]) => /^db\d+$/.test(key)).map(([db, text]) => {
    const entries = Object.fromEntries(text.split(',').map(entry => entry.split('=')));
    return { db, keys: count(entries.keys), expires: count(entries.expires), ttl: seconds(entries.avg_ttl, '毫秒') };
  });
  return <Space orientation="vertical" size="large" className="redis-full-width">
    <Descriptions size="small" bordered column={{ xs: 1, sm: 2, lg: 3 }}
      items={fields.map(([label, children]) => ({ key: label, label, children }))} />
    {keyspace.length > 0 && <Table size="small" rowKey="db" pagination={false} dataSource={keyspace} columns={[
      { title: '数据库', dataIndex: 'db' }, { title: 'Key 数', dataIndex: 'keys' },
      { title: '有 TTL 的 Key', dataIndex: 'expires' }, { title: '平均 TTL', dataIndex: 'ttl' },
    ]} />}
  </Space>;
}

export default function RedisMonitor() {
  const [minutes, setMinutes] = useState(15);
  const [revision, refresh] = useState(0);
  const [tab, setTab] = useState('overview');
  const [type, setType] = useState('all');
  const [sort, setSort] = useState('load');
  const [cacheId, selectCache] = useState<string>();
  const [report, setReport] = useState<Report>();
  const [legacy, setLegacy] = useState<Row>();
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    const query = new URLSearchParams({ minutes: String(minutes) });
    if (cacheId) query.set('cacheId', cacheId);
    const load = async () => {
      let wait = 15_000;
      try {
        const next: Report = await api('redis/overview?' + query, controller.signal);
        if (controller.signal.aborted) return;
        setReport(next);
        setError('');
        if (next.available) {
          setLegacy(undefined);
          wait = Math.max(1_000, Math.min(30_000, Number(next.intervalMillis) || wait));
        } else {
          setLegacy(await api('redis', controller.signal));
          wait = 30_000;
        }
      } catch (failure) {
        if (!controller.signal.aborted) setError((failure as Error).message);
      } finally {
        if (!controller.signal.aborted) {
          setLoading(false);
          timer = setTimeout(load, wait);
        }
      }
    };
    load();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [minutes, revision, cacheId]);

  if (loading && !report) return <Card title="Redis 监控"><Spin /></Card>;
  if (!report?.available) return <Card title="Redis 监控" extra={<Button onClick={() => refresh(value => value + 1)}>刷新</Button>}>
    {error && <Alert type="error" showIcon message={error} />}
    {report?.message && <Alert type="info" showIcon message={report.message} />}
    {legacy?.available && <RedisMetrics data={legacy} />}
    {legacy?.available === false && <Alert type="warning" showIcon message={legacy.message} />}
  </Card>;

  const until = Number(report.observedAt);
  const chart = { from: until - minutes * 60_000, until, gap: Number(report.intervalMillis) * 3 };
  const currentCache = report.caches.find(cache => cache.id === cacheId);
  const caches = report.caches.filter(cache => type === 'all' || cache.type === type).sort((a, b) =>
    sort === 'name' ? a.name.localeCompare(b.name, 'zh-CN')
      : Number(b.counts[sort === 'failure' ? 'LOAD_ERROR' : 'LOAD'] ?? 0) - Number(a.counts[sort === 'failure' ? 'LOAD_ERROR' : 'LOAD'] ?? 0));
  const backends = (key: string, name: string, color: string, render: Series['render'] = number) =>
    ({ metric: { key, name, color, render }, points: report.instanceTrend });
  const business = (key: string, name: string, color: string, render: Series['render'] = number) =>
    ({ metric: { key, name, color, render }, points: report.cacheTrend });
  const overview = <div className="redis-charts">
    <Chart {...chart} ratio title="窗口命中率" series={[
      { metric: redisHit, points: report.instanceTrend }, { metric: cacheHit, points: cacheId ? [] : report.cacheTrend },
    ]} />
    <Chart {...chart} title="回源压力" inspect={() => setTab('caches')}
      series={cacheId ? [] : [business('loadPerSecond', '回源 / 秒', '#008579')]} />
    <Chart {...chart} title="Redis 吞吐量" series={[backends('qps', '命令 / 秒', '#5134a8')]} />
    <Chart {...chart} title="Redis 响应延迟" series={[backends('pingMillis', 'PING 毫秒', '#ca6348')]} />
    <Chart {...chart} title="内存使用" series={[backends('memoryBytes', '已用内存', '#5134a8', bytes)]} />
    <Chart {...chart} title="Key 淘汰与过期" series={[
      backends('evictedPerSecond', '淘汰 / 秒', '#ca6348'), backends('expiredPerSecond', '过期 / 秒', '#008579'),
    ]} />
  </div>;
  const details = <Space orientation="vertical" size="middle" className="redis-full-width">
    <Space wrap>
      <Select aria-label="缓存类型" value={type} onChange={setType} options={[
        { value: 'all', label: '全部类型' }, { value: 'standard', label: '普通缓存' }, { value: 'fallback', label: '降级缓存' },
      ]} />
      <Select aria-label="排序方式" value={sort} onChange={setSort} options={[
        { value: 'load', label: '回源量优先' }, { value: 'failure', label: '回源失败优先' }, { value: 'name', label: '缓存名称' },
      ]} />
    </Space>
    <Table<Cache> size="small" rowKey="id" dataSource={caches} pagination={{ pageSize: 10 }} scroll={{ x: 'max-content' }}
      locale={{ emptyText: '等待已登记缓存的采样数据' }} columns={[
        { title: '缓存名称', dataIndex: 'name', render: (name, row) => <Button type="link" onClick={() => selectCache(row.id)}>{name}</Button> },
        { title: '类型', render: (_, row) => row.type === 'fallback' ? '降级' : '普通' },
        { title: '调用', align: 'right', render: (_, row) => count(row.counts.CALLS) },
        { title: '命中率', align: 'right', render: (_, row) => percent(row.metrics.hitRatio) },
        ...[['正常命中', 'HIT'], ['空结果', 'EMPTY_HIT'], ['未命中', 'MISS'], ['读错误', 'READ_ERROR'], ['回源', 'LOAD']].map(([title, key]) =>
          ({ title, align: 'right' as const, render: (_: unknown, row: Cache) => count(row.counts[key]) })),
        { title: '回源失败率', align: 'right', render: (_, row) => percent(row.metrics.loadErrorRatio) },
        { title: '熔断', render: (_, row) => row.circuit ? <Tag color={row.circuit === 'closed' ? 'success' : 'warning'}>{circuitStates[row.circuit]}</Tag> : '—' },
      ]} />
    {currentCache && <Card size="small" title={currentCache.name} extra={<Button type="text" onClick={() => selectCache(undefined)}>关闭详情</Button>}>
      <Descriptions size="small" column={{ xs: 1, sm: 2, lg: 3 }} items={[
        ...loadReasons.map(([key, label]) => ({ key, label, children: count(currentCache.counts[key]) })),
        { key: 'queryMillis', label: '平均查询耗时', children: seconds(currentCache.metrics.queryMillis, '毫秒') },
        { key: 'loadMillis', label: '平均回源耗时', children: seconds(currentCache.metrics.loadMillis, '毫秒') },
        { key: 'readMillis', label: '平均读取耗时', children: seconds(currentCache.metrics.readMillis, '毫秒') },
        { key: 'writeMillis', label: '平均写入耗时', children: seconds(currentCache.metrics.writeMillis, '毫秒') },
        { key: 'backfill', label: '回填尝试', children: count(currentCache.counts.BACKFILL) },
        { key: 'backfillErrors', label: '回填失败', children: count(currentCache.counts.BACKFILL_ERROR) },
        { key: 'writes', label: '主动写入', children: count(currentCache.counts.WRITE) },
        { key: 'writeError', label: '写入失败', children: count(currentCache.counts.WRITE_ERROR) },
        { key: 'evict', label: '主动失效', children: count(currentCache.counts.EVICT) },
        { key: 'circuit', label: '熔断打开次数', children: count(currentCache.counts.CIRCUIT_OPEN) },
        { key: 'probe', label: '探测成功 / 失败', children: `${count(currentCache.counts.PROBE_OK)} / ${count(currentCache.counts.PROBE_ERROR)}` },
      ]} />
      <div className="redis-charts">
        <Chart {...chart} title="缓存命中率" ratio series={[{ metric: cacheHit, points: report.cacheTrend }]} />
        <Chart {...chart} title="回源趋势" series={[business('loadPerSecond', '回源 / 秒', '#008579')]} />
      </div>
    </Card>}
  </Space>;

  return <Card title="Redis 监控" className="redis-monitor" extra={<Space wrap>
    <Select aria-label="监控时间窗口" value={minutes} onChange={setMinutes}
      options={[5, 15, 60].map(value => ({ value, label: `最近 ${value} 分钟` }))} />
    <Button onClick={() => refresh(value => value + 1)}>刷新</Button>
  </Space>}>
    {error && <Alert showIcon type="error" message={error} />}
    <p className="redis-scope">当前应用 · {Number(report.intervalMillis) / 1000} 秒采样
      {report.node?.sampledAt ? ` · 实例快照 ${time(report.node.sampledAt)}` : ''}</p>
    <Summary report={report} />
    <Tabs activeKey={tab} onChange={key => { setTab(key); if (key !== 'caches') selectCache(undefined); }} items={[
      { key: 'overview', label: '总览', children: overview },
      { key: 'caches', label: '业务缓存', children: details },
      { key: 'nodes', label: 'Redis 实例', children: <NodeDetails report={report} /> },
    ]} />
  </Card>;
}
