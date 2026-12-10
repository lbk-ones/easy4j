import { ApiOutlined, CloudServerOutlined, CheckCircleOutlined, SwapOutlined, ArrowRightOutlined } from '@ant-design/icons';
import { Card, Empty, Skeleton, Tag } from 'antd';
import { Link, useOutletContext } from 'react-router-dom';
import { PageHeading, QueryError, StatCard } from './components';
import { decodeTrend, display, metricValue, nodeStates, totalsFor, useMonitorQuery, type MonitorContext, type NodeState } from './data';
import TrendChart from './TrendChart';

const order: NodeState[] = ['NORMAL', 'BUSY', 'STALE', 'DISABLED'];

/**
 * 汇集最近十五分钟的服务端调用趋势和当前实例快照，提供分析入口。
 *
 * @returns RPC 监控概览
 */
export default function Overview() {
  const { snapshot, interval, revision } = useOutletContext<MonitorContext>();
  const trend = useMonitorQuery('trend?minutes=15&kind=SERVER', decodeTrend, interval, revision);
  const instances = snapshot.data?.instances ?? [];
  const distribution = {
    NORMAL: 0, BUSY: 0, STALE: 0, DISABLED: 0, UNKNOWN: 0,
  };
  const byService = new Map<string, { total: number; available: number }>();
  for (const instance of instances) {
    const state = Object.hasOwn(distribution, instance.nodeStatus) ? instance.nodeStatus : 'UNKNOWN';
    distribution[state]++;
    const counts = byService.get(instance.serviceName) ?? { total: 0, available: 0 };
    counts.total++;
    if (state === 'NORMAL' || state === 'BUSY') counts.available++;
    byService.set(instance.serviceName, counts);
  }
  const recent = trend.data?.points ?? [];
  const totals = totalsFor(recent);
  const available = distribution.NORMAL + distribution.BUSY;
  const attention = distribution.STALE + distribution.DISABLED + distribution.UNKNOWN;
  const statuses = distribution.UNKNOWN ? [...order, 'UNKNOWN' as const] : order;

  return <div className="monitor-page">
    <PageHeading title="监控总览" description="查看服务可用性和最近 15 分钟的服务端调用情况。"
      action={<Link className="heading-link" to="/trends">查看调用趋势 <ArrowRightOutlined /></Link>} />
    <QueryError label="实例快照读取失败" error={snapshot.error} />
    <QueryError label="调用趋势读取失败" error={trend.error && trend.error !== snapshot.error ? trend.error : undefined} />
    <section className="stat-grid" aria-label="监控指标">
      <StatCard icon={<ApiOutlined />} label="已上报服务" value={display(snapshot.data && byService.size)}
        loading={snapshot.loading} hint="按实例快照中的服务名称统计" />
      <StatCard icon={<CloudServerOutlined />} label="可用服务实例" value={display(snapshot.data && available)}
        loading={snapshot.loading} hint={snapshot.data ? `${instances.length} 条服务实例记录 · ${attention} 条不可用` : '包含在线与繁忙实例'} />
      <StatCard icon={<SwapOutlined />} label="完成调用" value={display(recent.length ? totals.callCount : null)}
        loading={trend.loading} hint="最近 15 分钟的服务端调用" />
      <StatCard icon={<CheckCircleOutlined />} label="调用成功率" value={display(metricValue(totals, 'success', 1), '%')}
        loading={trend.loading} hint="按最近 15 分钟的调用量计算" />
    </section>
    <div className="overview-panels">
      <Card title="服务端 QPS" extra={<Tag className="period-tag">近 15 分钟</Tag>} className="monitor-card">
        {trend.loading ? <Skeleton paragraph={{ rows: 5 }} active /> : <TrendChart trend={trend.data} metric="qps" compact />}
      </Card>
      <Card title="实例状态" extra={<Link to="/instances">查看实例 <ArrowRightOutlined /></Link>} className="monitor-card">
        {snapshot.loading ? <Skeleton active /> : instances.length ? <div className="status-distribution">
          <div className="status-meter" aria-hidden="true">
            {statuses.filter(status => distribution[status]).map(status => <span
              className={`meter-part ${status.toLowerCase()}`} key={status} style={{ flexGrow: distribution[status] }} />)}
          </div>
          {statuses.map(status => <div className="status-line" key={status}>
            <span className={`status-dot ${status.toLowerCase()}`} />
            <span>{status === 'UNKNOWN' ? '未知' : nodeStates[status]}</span>
            <strong>{display(distribution[status])}</strong>
          </div>)}
        </div> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="等待实例上报" />}
      </Card>
    </div>
    <Card title="已上报服务" extra={<Link to="/instances">打开实例列表 <ArrowRightOutlined /></Link>} className="monitor-card">
      {snapshot.loading ? <Skeleton active /> : byService.size ? <ul className="overview-services">
        {[...byService].map(([name, counts]) => {
          const filter = new URLSearchParams({ service: name });
          return <li key={name}>
            <div><Link to={`/instances?${filter}`}>{name}</Link>
              <span className="quiet">{counts.available} / {counts.total} 个实例可用</span></div>
            <Link to={`/trends?${filter}`}>查看趋势 <ArrowRightOutlined /></Link>
          </li>;
        })}
      </ul> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无服务快照" />}
    </Card>
  </div>;
}
