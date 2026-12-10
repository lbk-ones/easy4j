import { ClockCircleOutlined, DashboardOutlined, SwapOutlined, CheckCircleOutlined } from '@ant-design/icons';
import { Button, Card, Empty, Form, Segmented, Select, Skeleton } from 'antd';
import { useState } from 'react';
import { useOutletContext, useSearchParams } from 'react-router-dom';
import { PageHeading, QueryError, StatCard } from './components';
import {
  address, dayClock, decodeTrend, display, kinds, metrics, metricValue, reasons, totalsFor, useMonitorQuery,
  type CallKind, type Metric, type MonitorContext,
} from './data';
import TrendChart from './TrendChart';

const ranges = [
  { value: '15', label: '最近 15 分钟' }, { value: '60', label: '最近 1 小时' },
  { value: '360', label: '最近 6 小时' }, { value: '1440', label: '最近 24 小时' },
  { value: '10080', label: '最近 7 天' }, { value: '43200', label: '最近 30 天' },
  { value: '129600', label: '最近 90 天' },
];
const byProvider = new Set<CallKind>(['SERVER', 'LOCAL_SERVER', 'TRANSPORT']);
const kindOptions = Object.entries(kinds).map(([value, label]) => ({ value, label }));
const metricOptions = (Object.keys(metrics) as Metric[]).map(value => ({ value, label: metrics[value].label }));

/**
 * 按服务、实例、调用口径和时间范围查询趋势。筛选条件存入 URL，供实例列表跳转。
 *
 * @returns 调用分析工作区
 */
export default function Trends() {
  const { snapshot, interval, revision } = useOutletContext<MonitorContext>();
  const [search, setSearch] = useSearchParams();
  const [metric, setMetric] = useState<Metric>('qps');
  const incomingKind = search.get('kind');
  const kind = incomingKind && Object.hasOwn(kinds, incomingKind) ? incomingKind as CallKind : 'SERVER';
  const minutes = ranges.find(range => range.value === search.get('minutes'))?.value ?? '15';
  const service = search.get('service') ?? '';
  const hasProvider = byProvider.has(kind);
  const instance = hasProvider ? search.get('instance') ?? '' : '';
  const params = new URLSearchParams({ minutes, service, instance, kind });
  const trend = useMonitorQuery('trend?' + params, decodeTrend, interval, revision);
  const points = trend.data?.points ?? [];
  const totals = totalsFor(points);
  const last = points.at(-1);
  const current = trend.data && last && last.slotAt + trend.data.stepMillis === trend.data.to
    ? metricValue(last, 'qps', trend.data.stepMillis) : null;
  const nodes = snapshot.data?.instances ?? [];
  const serviceOptions = [...new Set([...nodes.map(node => node.serviceName), ...(snapshot.data?.services ?? []), service])]
    .filter(Boolean).sort((a, b) => a.localeCompare(b, 'zh-CN'));
  const instanceOptions = new Map(
    nodes.filter(node => !service || node.serviceName === service)
      .map(node => [node.instanceId, `${address(node)} · ${dayClock.format(node.startupAt)}`]),
  );
  if (instance && !instanceOptions.has(instance)) instanceOptions.set(instance, instance);
  const failures: { label: string; value: number }[] = (Object.keys(reasons) as (keyof typeof reasons)[])
    .filter(reason => totals[reason] > 0).map(key => ({ label: reasons[key], value: totals[key] }));
  const failureCount = totals.callCount - totals.okCount;
  const otherFailures = failureCount - failures.reduce((sum, failure) => sum + failure.value, 0);
  if (otherFailures > 0) failures.push({ label: '其他失败', value: otherFailures });

  /**
   * 只更改本次操作涉及的筛选项，切换服务或不可按实例查询的口径时清理实例条件。
   *
   * @param values 要写入的筛选项和当前值
   */
  function change(values: Record<string, string>) {
    const next = new URLSearchParams(search);
    for (const [key, value] of Object.entries(values)) {
      if (value) next.set(key, value);
      else next.delete(key);
    }
    setSearch(next, { replace: true });
  }

  return <div className="monitor-page">
    <PageHeading title="调用趋势" description="对比不同统计口径的吞吐、响应耗时和调用结果。" />
    <Card className="monitor-card filter-card">
      <Form layout="vertical" className="trend-filters">
        <Form.Item label="目标服务" htmlFor="trend-service">
          <Select id="trend-service" showSearch={{ optionFilterProp: 'label' }} value={service}
            options={[{ value: '', label: '全部服务' }, ...serviceOptions.map(name => ({ value: name, label: name }))]}
            onChange={value => change({ service: value, instance: '' })} />
        </Form.Item>
        <Form.Item label="提供方实例" htmlFor="trend-instance">
          <Select id="trend-instance" showSearch={{ optionFilterProp: 'label' }} value={instance} disabled={!hasProvider}
            options={[{ value: '', label: '全部实例' }, ...[...instanceOptions].map(([value, label]) => ({ value, label }))]}
            onChange={value => change({ instance: value })} />
        </Form.Item>
        <Form.Item label="统计口径" htmlFor="trend-kind">
          <Select<CallKind> id="trend-kind" value={kind} options={kindOptions} onChange={value => change({
            kind: value, instance: byProvider.has(value) ? instance : '', service: value === 'TRANSPORT' ? '' : service,
          })} />
        </Form.Item>
        <Form.Item label="时间范围" htmlFor="trend-range">
          <Select id="trend-range" value={minutes} options={ranges} onChange={value => change({ minutes: value })} />
        </Form.Item>
        <Button onClick={() => setSearch({}, { replace: true })}>重置</Button>
      </Form>
    </Card>
    <QueryError label="调用趋势读取失败" error={trend.error} />
    <QueryError label="实例筛选数据读取失败" error={snapshot.error && snapshot.error !== trend.error ? snapshot.error : undefined} />
    <section className="stat-grid" aria-label="所选范围内的聚合指标">
      <StatCard icon={<DashboardOutlined />} label="最新完整窗口 QPS" value={display(current)}
        hint={trend.data ? `${display(trend.data.stepMillis / 1000)} 秒粒度` : '每秒完成事件'} loading={trend.loading} />
      <StatCard icon={<SwapOutlined />} label="累计事件" value={display(points.length ? totals.callCount : null)}
        hint={kinds[kind]} loading={trend.loading} />
      <StatCard icon={<ClockCircleOutlined />} label="平均耗时" value={display(metricValue(totals, 'latency', 1), ' ms')}
        hint="按实际耗时样本计算" loading={trend.loading} />
      <StatCard icon={<CheckCircleOutlined />} label={kind === 'SEND' ? '发送成功率' : '成功率'}
        value={display(metricValue(totals, 'success', 1), '%')} hint="按所选范围内的事件量统计" loading={trend.loading} />
    </section>
    <Card className="monitor-card" title="指标曲线"
      extra={<Segmented<Metric> aria-label="曲线指标" options={metricOptions} value={metric} onChange={setMetric} />}>
      {trend.loading ? <Skeleton active paragraph={{ rows: 6 }} /> : <TrendChart trend={trend.data} metric={metric} />}
      {trend.data && <p className="chart-note">
        窗口 {display(trend.data.stepMillis / 1000)} 秒 · 已收到 {display(points.length)} 个时间点，缺报窗口留空
      </p>}
    </Card>
    <Card className="monitor-card" title="失败分布">
      {failures.length ? <div className="failure-list">
        {failures.map(failure => <div className="failure-item" key={failure.label}>
          <span>{failure.label}</span><strong>{display(failure.value)}</strong>
        </div>)}
      </div> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={points.length ? '暂无失败事件' : '暂无统计样本'} />}
    </Card>
  </div>;
}
