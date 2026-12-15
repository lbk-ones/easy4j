import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, Card, Descriptions, Drawer, Empty, Form, Input, Modal, Select, Space, Spin, Table, Tabs, Tag, message } from 'antd';
import type { TableColumnsType } from 'antd';
import { ClockCircleOutlined, EditOutlined, PlayCircleOutlined, ReloadOutlined, StopOutlined } from '@ant-design/icons';
import ScheduleCharts, { type Sample } from './ScheduleCharts';
import { date, number, request, type LongValue } from './schedule-api';
import { ExecutionDashboard, ExecutionHistory, ShardBatches, WorkerList, type HistoryFilter } from './ScheduleOperations';
import './schedule-monitor.less';

type Key = { name: string; group: string };
type Definition = {
  key: Key; description: string | null; className: string; method: string | null;
  durable: boolean; serial: boolean; recovery: boolean; persistData: boolean;
  dispatch: boolean; handler: string | null; shardCount: number; shardEditable: boolean;
};
type Schedule = {
  key: Key; job: Key; type: string; state: string; description: string | null; cron: string | null; zone: string | null;
  intervalMillis: LongValue | null; delayMillis: LongValue | null; repeatCount: number | null; timesTriggered: number | null;
  startAt: LongValue | null; endAt: LongValue | null; previousAt: LongValue | null; nextAt: LongValue | null;
  calendar: string | null; priority: number; misfire: number;
};
type Execution = {
  id: string; job: Key; trigger: Key; plannedAt: LongValue | null; startedAt: LongValue; elapsedMillis: LongValue;
  refires: number; recovering: boolean; cancellable: boolean;
};
type Dashboard = {
  available: boolean; message: string | null; sampledAt: LongValue; schedulerName: string; instanceId: string;
  clustered: boolean; standby: boolean; shutdown: boolean; workers: number; executed: number;
  jobCount: number; triggerCount: number; runningCount: number; limit: number;
  jobs: Definition[]; triggers: Schedule[]; running: Execution[];
};
type Plan = { available: boolean; message: string | null; state: string | null; times: LongValue[] };
type WireSample = Omit<Sample, 'sampledAt' | 'timed'> & { sampledAt: LongValue; timed: LongValue | null };
type Dialog = { kind: 'trigger'; job: Definition } | { kind: 'cron'; job: Definition }
  | { kind: 'shards'; job: Definition } | { kind: 'cancel'; run: Execution; instanceId: string };
const dialogLabels = {
  trigger: { title: '手动触发任务', ok: '提交触发' },
  cron: { title: '修改 Cron 表达式', ok: '应用 Cron' },
  shards: { title: '设置分片数', ok: '应用分片设置' },
  cancel: { title: '取消本次执行', ok: '发送取消请求' },
};
const maxShardCount = 16_777_216;

const identity = ({ group, name }: Key) => JSON.stringify([group, name]);
const display = ({ group, name }: Key) => group + ' / ' + name;
const yesNo = (value: boolean) => value ? '是' : '否';
const editable = (item: Schedule) => item.type === 'CRON'
  || (item.type === 'SIMPLE' && item.delayMillis == null && item.repeatCount !== 0 && Number(item.intervalMillis) > 0);
const triggerTypes: Record<string, string> = { CRON: 'Cron', SIMPLE: '固定间隔' };
const status: Record<string, { label: string; color?: string }> = {
  NORMAL: { label: '等待触发', color: 'processing' }, PAUSED: { label: '已暂停', color: 'warning' },
  BLOCKED: { label: '等待前次完成', color: 'gold' }, COMPLETE: { label: '已完成', color: 'success' },
  ERROR: { label: '异常', color: 'error' }, NONE: { label: '已移除' },
};

function State({ value }: { value: string }) {
  const entry = status[value];
  return <Tag color={entry?.color}>{entry?.label || value}</Tag>;
}

function ResourceKey({ value, open }: { value: Key; open?: () => void }) {
  return <div className="schedule-key">
    {open ? <Button type="link" size="small" onClick={open}>{value.name}</Button> : <strong>{value.name}</strong>}
    <small>{value.group}</small>
  </div>;
}

function Rule({ value }: { value: Schedule }) {
  if (value.type === 'SIMPLE' && value.repeatCount === 0) return <strong>单次触发</strong>;
  return <div className="schedule-key">
    <strong>{value.cron || (value.intervalMillis == null ? (triggerTypes[value.type] || value.type) : number(value.intervalMillis) + ' ms')}</strong>
    {value.zone && <small>{value.zone}</small>}
    {value.delayMillis != null && <small>首次延时 {number(value.delayMillis)} ms · 不支持转 Cron</small>}
    {value.repeatCount != null && <small>{value.repeatCount < 0 ? '持续重复' : '重复 ' + value.repeatCount + ' 次'}</small>}
  </div>;
}

function matches(query: string, ...values: (string | null)[]) {
  return values.some(value => value?.toLowerCase().includes(query));
}

/**
 * 监控当前中心的调度状态，并在操作弹窗中保留打开时的任务快照。
 *
 * @returns 任务定义、触发计划、执行历史和节点管理界面
 */
export default function ScheduleMonitor() {
  const [data, setData] = useState<Dashboard>();
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [samples, setSamples] = useState<Sample[]>([]);
  const [metricError, setMetricError] = useState('');
  const [tab, setTab] = useState('jobs');
  const [filter, setFilter] = useState<HistoryFilter>({});
  const [revision, setRevision] = useState(0);
  const [search, setSearch] = useState('');
  const [selectedPlan, setSelectedPlan] = useState<string>();
  const [plan, setPlan] = useState<Plan>();
  const [planError, setPlanError] = useState('');
  const [planLoading, setPlanLoading] = useState(false);
  const [detail, setDetail] = useState<Definition | Schedule>();
  const [dialog, setDialog] = useState<Dialog>();
  const [parameters, setParameters] = useState('{}');
  const [shardCount, setShardCount] = useState('');
  const [shardScope, setShardScope] = useState<'all' | 'one'>('all');
  const [shardIndex, setShardIndex] = useState('');
  const [expression, setExpression] = useState('');
  const [triggerChoice, setTriggerChoice] = useState<string>();
  const [actionError, setActionError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [notifications, holder] = message.useMessage();
  const dashboardRequest = useRef<AbortController>(null);

  const refresh = useCallback((background = false) => {
    if (background && dashboardRequest.current) return;
    dashboardRequest.current?.abort();
    const controller = new AbortController();
    dashboardRequest.current = controller;
    if (!background) setLoading(true);
    request<Dashboard>('dashboard', controller.signal).then(result => {
      if (controller.signal.aborted) return;
      setData(result);
      setError('');
    }).catch((failure: Error) => {
      if (!controller.signal.aborted) setError(failure.message);
    }).finally(() => {
      if (dashboardRequest.current === controller) {
        dashboardRequest.current = null;
        setLoading(false);
      }
    });
  }, []);

  useEffect(() => {
    refresh();
    const tick = window.setInterval(() => {
      if (!document.hidden) refresh(true);
    }, 10_000);
    return () => { window.clearInterval(tick); dashboardRequest.current?.abort(); dashboardRequest.current = null; };
  }, [refresh]);

  const available = data?.available === true;
  const instanceId = data?.instanceId;
  useEffect(() => {
    if (!available) return;
    setSamples([]);
    const controller = new AbortController();
    let timer: number;
    const collect = async () => {
      try {
        const sample = await request<WireSample>('metrics', controller.signal);
        if (controller.signal.aborted) return;
        setMetricError('');
        setSamples(previous => [...previous.slice(-119), {
          ...sample, sampledAt: Number(sample.sampledAt), timed: sample.timed == null ? null : Number(sample.timed),
        }]);
      } catch (failure) {
        if (!controller.signal.aborted) setMetricError((failure as Error).message);
      } finally {
        if (!controller.signal.aborted) timer = window.setTimeout(collect, 5_000);
      }
    };
    void collect();
    return () => { controller.abort(); window.clearTimeout(timer); };
  }, [available, instanceId]);

  const selected = data?.triggers.find(item => identity(item.key) === selectedPlan);
  const planName = selected?.key.name;
  const planGroup = selected?.key.group;
  const planNext = selected?.nextAt;
  const planCron = selected?.cron;
  const planState = selected?.state;
  useEffect(() => {
    setPlan(undefined);
    setPlanError('');
    if (tab !== 'plan' || planName == null || planGroup == null) return;
    const controller = new AbortController();
    setPlanLoading(true);
    const query = new URLSearchParams({ name: planName, group: planGroup });
    request<Plan>('plan?' + query, controller.signal).then(result => {
      if (!controller.signal.aborted) setPlan(result);
    }).catch((failure: Error) => {
      if (!controller.signal.aborted) setPlanError(failure.message);
    }).finally(() => {
      if (!controller.signal.aborted) setPlanLoading(false);
    });
    return () => controller.abort();
  }, [tab, planName, planGroup, planNext, planCron, planState]);

  const schedulesByJob = useMemo(() => {
    const grouped = new Map<string, Schedule[]>();
    data?.triggers.forEach(item => {
      const id = identity(item.job);
      const list = grouped.get(id);
      if (list) list.push(item);
      else grouped.set(id, [item]);
    });
    return grouped;
  }, [data?.triggers]);
  const cronChoices = dialog?.kind === 'cron' ? (schedulesByJob.get(identity(dialog.job.key)) || []).filter(editable) : [];

  /**
   * 每次打开弹窗都从当前任务重新初始化表单，避免将上一次的补跑编号带入其他任务。
   *
   * @param action 操作类型及用户选中的任务或执行实例
   */
  function openAction(action: Dialog) {
    setActionError('');
    setParameters('{}');
    setShardCount(action.kind === 'shards' ? String(action.job.shardCount) : '');
    setShardScope('all');
    setShardIndex('');
    const current = action.kind === 'cron' ? schedulesByJob.get(identity(action.job.key))?.find(editable) : undefined;
    setTriggerChoice(current && identity(current.key));
    setExpression(current?.cron || '');
    setDialog(action);
  }

  function openPlan(item: Schedule) {
    setSelectedPlan(identity(item.key));
    setTab('plan');
  }

  /**
   * 将选中的任务、节点或汇总范围带入执行历史，避免用户重复录入完整标识。
   *
   * @param selected 从当前页面带入的精确查询条件
   */
  function openHistory(selected: HistoryFilter) {
    setFilter(selected);
    setTab('history');
  }

  /**
   * 校验本次操作后提交。调整分片数或单片补跑时携带原分片数，供服务端识别过期的操作。
   * 服务端拒绝时保留原始输入并在弹窗内显示错误。
   */
  async function submit() {
    if (!dialog || submitting) return;
    setActionError('');
    setSubmitting(true);
    try {
      let body: object;
      if (dialog.kind === 'trigger') {
        let values: unknown;
        try { values = JSON.parse(parameters.trim() || '{}'); }
        catch { throw new Error('请输入有效的 JSON 对象'); }
        if (values == null || typeof values !== 'object' || Array.isArray(values)) throw new Error('参数必须是 JSON 对象');
        body = { job: dialog.job.key, parameters: values };
        /*
         * 分片数可能达到千万级，仅校验输入的一个编号。空字符串不能当作 0，
         * 也不能在单片编号无效时静默改成全量触发。
         */
        if (shardScope === 'one') {
          const index = Number(shardIndex);
          if (!/^(0|[1-9]\d*)$/.test(shardIndex) || index >= dialog.job.shardCount) {
            throw new Error('请输入 0 至 ' + (dialog.job.shardCount - 1) + ' 之间的整数编号');
          }
          body = { ...body, shardIndex: index, expectedShardCount: dialog.job.shardCount };
        }
      } else if (dialog.kind === 'shards') {
        const count = Number(shardCount);
        if (!/^[1-9]\d*$/.test(shardCount) || count > maxShardCount) {
          throw new Error('请输入 1 至 ' + maxShardCount + ' 之间的整数');
        }
        body = { job: dialog.job.key, shardCount: count, expectedShardCount: dialog.job.shardCount };
      } else if (dialog.kind === 'cron') {
        const trigger = cronChoices.find(item => identity(item.key) === triggerChoice);
        if (!trigger || !expression.trim()) throw new Error('请选择触发器并填写 Cron 表达式');
        body = { job: dialog.job.key, trigger: trigger.key, expression };
      } else {
        body = { fireInstanceId: dialog.run.id, schedulerInstanceId: dialog.instanceId };
      }
      const result = await request<{ success: boolean; message: string }>(dialog.kind, undefined, body);
      if (!result.success) throw new Error(result.message);
      notifications.success(result.message);
      setDialog(undefined);
      refresh();
    } catch (failure) {
      setActionError((failure as Error).message);
    } finally {
      setSubmitting(false);
    }
  }

  const jobColumns: TableColumnsType<Definition> = [
    { title: '任务 / 分组', render: (_, item) => <ResourceKey value={item.key} open={() => setDetail(item)} /> },
    { title: '执行入口', render: (_, item) => <div className="schedule-key">
      <strong>{item.dispatch ? item.handler || '未配置 Handler' : item.className.split('.').at(-1)}</strong>
      <small>{item.dispatch ? '按名称分发' : item.method ? item.method + '(JobExecutionContext)' : '类任务'}</small></div> },
    { title: '并发', render: (_, item) => <Tag color={item.serial ? 'purple' : 'default'}>{item.serial ? '同键串行' : '允许重叠'}</Tag> },
    { title: '分片数', width: 125, render: (_, job) => job.shardEditable
      ? <Button type="link" size="small" icon={<EditOutlined />} disabled={data?.shutdown}
          aria-label={'设置分片数，当前 ' + job.shardCount + ' 片'} title="设置分片数"
          onClick={() => openAction({ kind: 'shards', job })}>{number(job.shardCount)}</Button>
      : <span className="schedule-muted" title="该任务不支持在线调整分片数">{number(job.shardCount)}</span> },
    { title: '描述', dataIndex: 'description', ellipsis: true, render: value => value || '—' },
    { title: '操作', width: 275, render: (_, job) => <Space size={4}>
      <Button type="link" size="small" icon={<PlayCircleOutlined />} disabled={data?.shutdown}
        onClick={() => openAction({ kind: 'trigger', job })}>手动触发</Button>
      <Button type="link" size="small" icon={<EditOutlined />} disabled={data?.shutdown || !schedulesByJob.get(identity(job.key))?.some(editable)}
        onClick={() => openAction({ kind: 'cron', job })}>修改 Cron</Button>
      <Button type="link" size="small" onClick={() => openHistory({ jobId: job.key.group + '.' + job.key.name })}>历史</Button>
    </Space> },
  ];
  const triggerColumns: TableColumnsType<Schedule> = [
    { title: '触发器 / 分组', render: (_, item) => <ResourceKey value={item.key} open={() => setDetail(item)} /> },
    { title: '所属任务', render: (_, item) => <ResourceKey value={item.job} /> },
    { title: '触发规则', render: (_, item) => <Rule value={item} /> },
    { title: '状态', dataIndex: 'state', render: value => <State value={value} /> },
    { title: '下次计划', dataIndex: 'nextAt', render: date },
    { title: '操作', render: (_, item) => <Button type="link" size="small" onClick={() => openPlan(item)}>查看计划</Button> },
  ];
  const runColumns: TableColumnsType<Execution> = [
    { title: '任务 / 分组', render: (_, item) => <ResourceKey value={item.job} /> },
    { title: '触发器 / 执行 ID', render: (_, item) => <div className="schedule-key">
      <strong title={display(item.trigger)}>{item.trigger.name}</strong><small>{item.id}</small></div> },
    { title: '开始时间', render: (_, item) => <div className="schedule-key">
      <strong>{date(item.startedAt)}</strong><small>计划 {date(item.plannedAt)}</small></div> },
    { title: '已运行', dataIndex: 'elapsedMillis', render: value => number(value) + ' ms' },
    { title: '重试', render: (_, item) => <Space size={4}>{item.refires}{item.recovering && <Tag color="warning">恢复执行</Tag>}</Space> },
    { title: '操作', render: (_, item) => item.cancellable && data ? <Button danger type="link" size="small" icon={<StopOutlined />}
      onClick={() => openAction({ kind: 'cancel', run: item, instanceId: data.instanceId })}>取消</Button>
      : <span className="schedule-muted">不支持中断</span> },
  ];

  const query = search.trim().toLowerCase();
  const jobs = (data?.jobs || []).filter(item => !query || matches(query, item.key.name, item.key.group, item.className, item.handler, item.description));
  const triggers = (data?.triggers || []).filter(item => !query || matches(query, item.key.name, item.key.group, item.job.name, item.cron));
  const upcoming = [...(data?.triggers || [])].filter(item => item.nextAt != null)
    .sort((a, b) => Number(a.nextAt) - Number(b.nextAt));
  const sample = samples.at(-1);
  const selectedCron = cronChoices.find(item => identity(item.key) === triggerChoice);

  return <section className="schedule-monitor" aria-label="任务调度">
    {holder}
    <div className="schedule-heading">
      <div className="schedule-title"><span><ClockCircleOutlined /></span><div>
        <h1>任务调度</h1>
        {available && <div className="schedule-subtitle">{data?.schedulerName} <Tag>{data?.clustered ? 'JDBC 集群' : '单节点'}</Tag>
          <Tag color={data?.shutdown ? 'default' : data?.standby ? 'warning' : 'success'}>
            {data?.shutdown ? '已关闭' : data?.standby ? '待机' : '调度中'}
          </Tag></div>}
      </div></div>
      <Space wrap><span className="schedule-muted">{available && '更新于 ' + date(data?.sampledAt)}</span>
        <Button icon={<ReloadOutlined />} loading={loading} onClick={() => { setRevision(value => value + 1); refresh(); }}>刷新</Button></Space>
    </div>
    {error && <Alert showIcon type="error" message={error} />}
    {data?.available === false && <Alert showIcon type="warning" message={data.message} />}
    {loading && !data && <div className="schedule-loading"><Spin /></div>}
    {available && data && <>
      <div className="schedule-summary">
        {[
          ['任务定义', data.jobCount, 'jobs'], ['触发器', data.triggerCount, 'triggers'],
          ['本机进行中', data.runningCount, 'running'], ['本机累计执行', data.executed, 'stats'],
        ].map(([label, value, link]) => <button key={link} type="button" onClick={() => { setSearch(''); setTab(String(link)); }}>
          <span>{label}</span><strong>{number(Number(value))}</strong>
        </button>)}
      </div>
      <Card className="surface schedule-surface">
        {['jobs', 'triggers', 'plan', 'running'].includes(tab) &&
          (data.jobCount > data.limit || data.triggerCount > data.limit || data.runningCount > data.limit) &&
          <Alert showIcon type="info" message={'每张表展示前 ' + data.limit + ' 条记录，总数显示在上方。'} />}
        <Tabs activeKey={tab} onChange={value => { setSearch(''); setFilter({}); setTab(value); }}
          tabBarExtraContent={tab === 'jobs' || tab === 'triggers'
            ? <Input.Search allowClear placeholder="搜索任务或分组" aria-label="搜索任务或分组" value={search}
              onChange={event => setSearch(event.target.value)} className="schedule-search" /> : null}
          items={[
            { key: 'jobs', label: '任务定义', children: <Table size="middle" columns={jobColumns} rowKey={item => identity(item.key)}
              dataSource={jobs} pagination={{ pageSize: 10, hideOnSinglePage: true }} scroll={{ x: 910 }} /> },
            { key: 'triggers', label: '触发器定义', children: <Table size="middle" columns={triggerColumns} rowKey={item => identity(item.key)}
              dataSource={triggers} pagination={{ pageSize: 10, hideOnSinglePage: true }} scroll={{ x: 910 }} /> },
            { key: 'plan', label: '触发计划', children: <>
              <div className="schedule-plan-select">
                <Select showSearch allowClear optionFilterProp="label" placeholder="选择触发器，展开后续计划"
                  aria-label="计划触发器" value={selectedPlan} onChange={setSelectedPlan}
                  options={data.triggers.map(item => ({ value: identity(item.key), label: display(item.key) }))} />
                <span className="schedule-muted">按 Quartz 规则预览，暂停和错过触发会影响实际执行。</span>
              </div>
              {selected ? <Spin spinning={planLoading}>
                {(planError || plan?.available === false) && <Alert showIcon type="warning" message={planError || plan?.message} />}
                <div className="schedule-plan-rule"><Rule value={selected} /><State value={plan?.state || selected.state} /></div>
                <Table size="small" rowKey="index" pagination={false} dataSource={plan?.times.map((at, index) => ({ at, index: index + 1 }))}
                  columns={[{ title: '顺序', dataIndex: 'index', width: 100 }, { title: '计划时间', dataIndex: 'at', render: date }]} />
              </Spin> : <Table size="small" rowKey={item => identity(item.key)} dataSource={upcoming} pagination={{ pageSize: 10, hideOnSinglePage: true }}
                scroll={{ x: 640 }} columns={[
                  { title: '任务', render: (_, item) => <ResourceKey value={item.job} /> },
                  { title: '触发器', render: (_, item) => <ResourceKey value={item.key} open={() => openPlan(item)} /> },
                  { title: '当前状态', dataIndex: 'state', render: value => <State value={value} /> },
                  { title: '最近计划', dataIndex: 'nextAt', render: date },
                ]} />}
            </> },
            { key: 'running', label: '进行中任务', children: <>
              <p className="schedule-muted">仅显示当前调度器实例 · {data.instanceId}</p>
              <Table size="middle" columns={runColumns} rowKey="id" dataSource={data.running} scroll={{ x: 780 }}
                pagination={{ pageSize: 10, hideOnSinglePage: true }} locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="当前实例没有运行中的任务" /> }} />
            </> },
            { key: 'batches', label: '分片批次', children: tab === 'batches' &&
              <ShardBatches revision={revision} openHistory={openHistory} /> },
            { key: 'analytics', label: '执行仪表盘', children: tab === 'analytics' &&
              <ExecutionDashboard revision={revision} openHistory={openHistory} /> },
            { key: 'history', label: '执行历史', children: tab === 'history' &&
              <ExecutionHistory revision={revision} initial={filter} /> },
            { key: 'workers', label: '工作节点', children: tab === 'workers' &&
              <WorkerList revision={revision} openHistory={openHistory} /> },
            { key: 'stats', label: '本机指标', children: <>
              {metricError && <Alert showIcon type="warning" message={metricError} />}
              <div className="schedule-metric-strip">
                <div><span>开始次数</span><strong>{number(sample?.attempts)}</strong></div>
                <div><span>异常次数</span><strong>{number(sample?.errors)}</strong></div>
                <div><span>平均耗时</span><strong>{number(sample?.timed && sample.totalMillis != null ? sample.totalMillis / sample.timed : null)} ms</strong></div>
                <div><span>工作线程</span><strong>{number(data.workers)}</strong></div>
              </div>
              <ScheduleCharts samples={samples} />
              <div className="schedule-stat-note">本进程 Micrometer 指标。趋势每 5 秒采样，保留页面打开后的最近 120 个样本。</div>
            </> },
          ]} />
      </Card>
    </>}

    <Drawer title={detail && ('className' in detail ? '任务定义' : '触发器定义')} open={detail != null} onClose={() => setDetail(undefined)}>
      {detail && <><ResourceKey value={detail.key} /><Descriptions column={1} size="small" className="schedule-details" items={
        'className' in detail ? [
          { key: 'class', label: '业务执行类', children: detail.className },
          { key: 'method', label: '目标方法', children: detail.method || '—' },
          { key: 'dispatch', label: '启用分发', children: yesNo(detail.dispatch) },
          { key: 'handler', label: 'Handler', children: detail.handler || '—' },
          { key: 'shards', label: '分片数', children: detail.shardCount > 1
            ? detail.shardCount + ' 片，编号 0 至 ' + (detail.shardCount - 1) : '不分片' },
          { key: 'description', label: '任务描述', children: detail.description || '—' },
          { key: 'serial', label: '同键串行', children: yesNo(detail.serial) },
          { key: 'durable', label: '无触发器时保留', children: yesNo(detail.durable) },
          { key: 'recover', label: '支持失败恢复', children: yesNo(detail.recovery) },
          { key: 'persist', label: '保存执行后的任务数据', children: yesNo(detail.persistData) },
        ] : [
          { key: 'job', label: '所属任务', children: display(detail.job) },
          { key: 'rule', label: '触发规则', children: <Rule value={detail} /> },
          { key: 'description', label: '触发器说明', children: detail.description || '—' },
          { key: 'state', label: '当前状态', children: <State value={detail.state} /> },
          { key: 'start', label: '生效时间', children: date(detail.startAt) },
          { key: 'end', label: '结束时间', children: date(detail.endAt) },
          { key: 'previous', label: '上次触发', children: date(detail.previousAt) },
          { key: 'next', label: '下次计划', children: date(detail.nextAt) },
          { key: 'calendar', label: '调度日历', children: detail.calendar || '—' },
          { key: 'priority', label: '优先级', children: detail.priority },
          { key: 'misfire', label: '错过触发策略编号', children: detail.misfire },
          { key: 'times', label: '已触发次数', children: number(detail.timesTriggered) },
        ]
      } /></>}
    </Drawer>

    <Modal title={dialog && dialogLabels[dialog.kind].title}
      open={dialog != null} confirmLoading={submitting} onCancel={() => { if (!submitting) setDialog(undefined); }}
      okText={dialog && dialogLabels[dialog.kind].ok} cancelText="关闭"
      okButtonProps={{ danger: dialog?.kind === 'cancel',
        disabled: dialog?.kind === 'shards' && shardCount === String(dialog.job.shardCount) }}
      onOk={() => void submit()}>
      {actionError && <Alert showIcon type="error" message={actionError} />}
      {dialog && <div className="schedule-dialog-content">
        <ResourceKey value={dialog.kind === 'cancel' ? dialog.run.job : dialog.job.key} />
        {dialog.kind === 'shards' && <Form layout="vertical">
          <Form.Item label={'分片数（当前 ' + dialog.job.shardCount + '）'} htmlFor="schedule-shard-count"
            extra={'填写 1 至 ' + maxShardCount + ' 的整数。设为 1 关闭分片。'}>
            <Input id="schedule-shard-count" inputMode="numeric" value={shardCount}
              onChange={event => { setShardCount(event.target.value); setActionError(''); }} />
          </Form.Item>
          <Alert showIcon type="warning" message="每个分片都会单独调用业务代码"
            description="请按从 0 开始的分片编号和总数划分数据，避免重复处理。默认逐片记录历史，大批次请评估节点负载和存储空间，可配置成功分片采样。" />
          <p className="schedule-muted">调整对后续触发生效。重启刷新任务时可能覆盖此设置。</p>
        </Form>}
        {dialog.kind === 'trigger' && <Form layout="vertical">
          {dialog.job.shardCount > 1 && <>
            <Form.Item label={'执行范围（共 ' + number(dialog.job.shardCount) + ' 片）'} htmlFor="schedule-shard-choice"
              extra={shardScope === 'all' ? '大批次可能长时间占用执行资源，请先确认节点容量。'
                : '补跑会创建新批次。请核对原分片数和业务参数，确认业务支持幂等后提交。'}>
              <Select<'all' | 'one'> id="schedule-shard-choice" value={shardScope}
                onChange={scope => { setShardScope(scope); setActionError(''); }}
                options={[{ value: 'all', label: '全部分片' }, { value: 'one', label: '仅补跑单片' }]} />
            </Form.Item>
            {shardScope === 'one' && <Form.Item label="分片编号" required htmlFor="schedule-shard-index">
              <Input id="schedule-shard-index" inputMode="numeric" placeholder={'0 至 ' + (dialog.job.shardCount - 1)}
                value={shardIndex} onChange={event => { setShardIndex(event.target.value); setActionError(''); }} />
            </Form.Item>}
          </>}
          <Form.Item label="本次运行参数（JSON 对象）" extra="留空等同于空对象，参数仅传给本次执行。" htmlFor="schedule-parameters">
            <Input.TextArea id="schedule-parameters" className="schedule-json" rows={6} value={parameters}
              onChange={event => setParameters(event.target.value)} spellCheck={false} maxLength={30_000} />
          </Form.Item>
        </Form>}
        {dialog.kind === 'cron' && <Form layout="vertical">
          <Form.Item label="目标触发器" htmlFor="schedule-cron-trigger">
            <Select id="schedule-cron-trigger" value={triggerChoice} options={cronChoices.map(item => ({
              value: identity(item.key), label: display(item.key),
            }))} onChange={value => {
              setTriggerChoice(value);
              setExpression(cronChoices.find(item => identity(item.key) === value)?.cron || '');
            }} />
          </Form.Item>
          <Form.Item label="Quartz Cron 表达式" extra="包含秒字段，例如 0 0/10 * * * ?" htmlFor="schedule-cron">
            <Input id="schedule-cron" value={expression} onChange={event => setExpression(event.target.value)} />
          </Form.Item>
          <Alert showIcon type={selectedCron?.type === 'SIMPLE' ? 'warning' : 'info'}
            message={selectedCron?.type === 'SIMPLE' ? '应用后，选中的固定间隔触发器会改用 Cron。' : '更新立即应用于当前调度器。'}
            description="注解任务在重启刷新时可能以应用配置重新生成触发规则。" />
        </Form>}
        {dialog.kind === 'cancel' && <Alert showIcon type="warning" message="取消会向当前执行发送中断请求"
          description="任务响应中断后才会退出。后续计划和已经发生的业务操作由任务原有逻辑处理。" />}
      </div>}
    </Modal>
  </section>;
}
