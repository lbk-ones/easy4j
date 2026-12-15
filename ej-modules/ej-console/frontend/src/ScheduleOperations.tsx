import { useEffect, useMemo, useState } from 'react';
import { Alert, Button, DatePicker, Descriptions, Drawer, Empty, Form, Input, Modal, Select, Space, Spin, Table, Tag, message } from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import { date, number, request, type LongValue } from './schedule-api';

const states = {
  SUCCESS: { label: '成功', color: '#16996e', field: 'success' },
  FAILED: { label: '失败', color: '#d94555', field: 'failed' },
  TIMEOUT: { label: '超时', color: '#d47c13', field: 'timeout' },
  REJECTED: { label: '拒绝', color: '#8055bd', field: 'rejected' },
  RUNNING: { label: '执行中', color: '#287bc7', field: 'running' },
} as const;
type Status = keyof typeof states;
const statuses = Object.keys(states) as Status[];
export type HistoryFilter = {
  jobId?: string; handler?: string; workerId?: string; batchId?: string; status?: Status; from?: number; to?: number;
};
type Navigation = { revision: number; openHistory: (filter: HistoryFilter) => void };
type Execution = {
  executionId: string; jobId: string; handler: string | null; workerId: string | null; dispatched: boolean;
  batchId: string | null; shardIndex: number | null; shardCount: number | null;
  status: Status; startedAt: LongValue; receivedAt: LongValue | null; finishedAt: LongValue | null;
  durationMs: LongValue | null; executionLog: string | null; parameters: string | null;
};
type Listing = {
  retentionDays: number; page: { records: Execution[]; total: LongValue; page: number; size: number };
};
type Handler = {
  handler: string | null; total: LongValue; success: LongValue; averageDurationMs: number;
};
type Stats = {
  total: LongValue; success: LongValue; failed: LongValue; timeout: LongValue; rejected: LongValue;
  running: LongValue; maxDurationMs: LongValue; averageDurationMs: number; dropped: LongValue; handlers: Handler[];
};
type Worker = {
  nodeId: string; address: string; handlers: string[]; enabled: boolean; heartbeatTime: LongValue;
  active: number; capacity: number; completed: LongValue; failed: LongValue;
};
const batchStates = {
  RUNNING: states.RUNNING,
  STOPPING: { label: '停止中', color: 'warning' },
  STOPPED: { label: '已停止', color: 'default' },
  SUCCESS: states.SUCCESS,
  FAILED: states.FAILED,
  DEFERRED: { label: '已延后', color: 'purple' },
};
type ShardBatch = {
  batchId: string; jobId: string; handler: string | null; remote: boolean; status: keyof typeof batchStates;
  shardCount: number; total: number; startedAt: LongValue; finishedAt: LongValue | null;
  success: number; failed: number; rejected: number; timeout: number; skipped: number;
  inFlight: number; parallelism: number; workers: number; retries: number; rate: number; lastError: string | null;
};
type Action = { title: string; description: string; path: string; body: object; danger: boolean };
const duration = (value: LongValue | null) => value == null ? '—' : number(value) + ' ms';
const ratio = (count: LongValue, total: LongValue) => Number(total) ? number(Number(count) / Number(total) * 100) + '%' : '—';

/**
 * 查询当前可见面板。切页和关闭详情时取消旧请求，避免已切换到其他流水却显示上一次的日志。
 * 工作节点和分片批次等请求结束后再延时刷新，防止慢查询堆积。
 *
 * @param path 含查询条件的地址，未指定时暂停查询
 * @param revision 页面手动刷新次数
 * @param interval 自动刷新间隔，单位毫秒，不传时只执行单次查询
 * @returns 与当前查询条件对应的数据、错误和主动刷新入口
 */
function useSnapshot<T>(path: string | undefined, revision: number, interval?: number) {
  const [snapshot, setSnapshot] = useState<{ path: string; value?: T; error?: string }>();
  const [reload, setReload] = useState(0);
  const [loading, setLoading] = useState(true);
  useEffect(() => {
    if (!path) {
      setSnapshot(undefined);
      return;
    }
    const controller = new AbortController();
    let timer: number;
    const collect = async () => {
      try {
        const value = await request<T>(path, controller.signal);
        if (!controller.signal.aborted) setSnapshot({ path, value });
      } catch (failure) {
        if (!controller.signal.aborted) setSnapshot({ path, error: (failure as Error).message });
      } finally {
        if (!controller.signal.aborted) {
          setLoading(false);
          if (interval) timer = window.setTimeout(tick, interval);
        }
      }
    };
    const tick = () => {
      if (document.hidden) timer = window.setTimeout(tick, interval);
      else void collect();
    };
    setLoading(true);
    void collect();
    return () => { window.clearTimeout(timer); controller.abort(); };
  }, [path, revision, reload, interval]);
  const current = snapshot?.path === path ? snapshot : undefined;
  return { ...current, loading: loading || !current, refresh: () => setReload(value => value + 1) };
}

/**
 * 在确认框内锁定本次操作的目标与参数，后台刷新不会把操作切换到其他批次、节点或保留策略。
 *
 * @param refresh 操作成功后重新读取当前面板
 * @returns 打开确认框的入口和用于当前面板的消息容器
 */
function useConfirmation(refresh: () => void) {
  const [action, setAction] = useState<Action>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notifications, holder] = message.useMessage();
  const submit = async () => {
    if (!action || busy) return;
    setBusy(true);
    setError('');
    try {
      const result = await request<{ success: boolean; message: string }>(action.path, undefined, action.body);
      if (!result.success) throw new Error(result.message);
      notifications.success(result.message);
      setAction(undefined);
      refresh();
    } catch (failure) {
      setError((failure as Error).message);
    } finally {
      setBusy(false);
    }
  };
  const dialog = <>{holder}
    <Modal title={action?.title} open={!!action} onCancel={() => { if (!busy) setAction(undefined); }}
      okText="确认" okButtonProps={{ danger: action?.danger }} confirmLoading={busy} onOk={() => void submit()}>
      <p className="schedule-confirm">{action?.description}</p>
      {error && <Alert type="error" message={error} showIcon />}
    </Modal>
  </>;
  return { dialog, confirm: (input: Action) => { setError(''); setAction(input); } };
}

/**
 * 汇总中心持久化的执行结果，点击状态或处理器可查看同一时间窗口内的流水。
 *
 * @param props 主页面刷新序号和历史导航回调
 * @returns 全局结果分布、耗时统计和高频处理器列表
 */
export function ExecutionDashboard({ revision, openHistory }: Navigation) {
  const [hours, setHours] = useState(24);
  const range = useMemo(() => {
    const to = Date.now();
    return { from: to - hours * 3_600_000, to };
  }, [hours, revision]);
  const { value: data, loading, error } = useSnapshot<Stats>('history-stats?from=' + range.from + '&to=' + range.to, revision);
  const largest = Math.max(1, ...data?.handlers.map(item => Number(item.total)) || []);
  return <div className="schedule-ops">
    <div className="schedule-toolbar">
      <Space wrap>
        <Select value={hours} aria-label="统计周期" onChange={setHours} options={[
          { value: 1, label: '最近 1 小时' }, { value: 24, label: '最近 24 小时' },
          { value: 168, label: '最近 7 天' }, { value: 720, label: '最近 30 天' },
        ]} />
        <span className="schedule-muted">{date(range.from)} 至 {date(range.to)} · 按分发时间</span>
      </Space>
      <Button onClick={() => openHistory(range)}>查看全部流水</Button>
    </div>
    {error && <Alert type="warning" message={error} showIcon />}
    {loading && <Spin />}
    {data && <>
      <div className="schedule-metric-strip">
        <div><span>已入库执行次数（按分片计）</span><strong>{number(data.total)}</strong></div>
        <div><span>成功占比（含执行中）</span><strong>{ratio(data.success, data.total)}</strong></div>
        <div><span>平均执行耗时</span><strong>{Number(data.total) ? duration(data.averageDurationMs) : '—'}</strong></div>
        <div><span>最长执行耗时</span><strong>{Number(data.total) ? duration(data.maxDurationMs) : '—'}</strong></div>
      </div>
      <div className="schedule-distribution">
        <div className="schedule-band" aria-hidden="true">{statuses.map(key =>
          <span key={key} style={{ flexGrow: Number(data[states[key].field]), background: states[key].color }} />)}</div>
        <div className="schedule-outcomes">{statuses.map(key => {
          const state = states[key];
          const count = data[state.field];
          return <button key={key} type="button" onClick={() => openHistory({ ...range, status: key })}>
            <span><i style={{ background: state.color }} />{state.label}</span>
            <strong>{number(count)}</strong> <small>{ratio(count, data.total)}</small>
          </button>;
        })}</div>
      </div>
      {Number(data.dropped) > 0 && <Alert type="warning" showIcon
        message={'当前中心进程启动后累计丢弃 ' + number(data.dropped) + ' 条历史事件，统计可能不完整。'} />}
      <div className="schedule-toolbar"><strong>处理器执行量 · 前 20 名</strong>
        <span className="schedule-muted">仅统计已入库明细，成功分片采样会影响统计。点击处理器查看执行历史。</span></div>
      <Table<Handler> rowKey={item => JSON.stringify(item.handler)} size="small" dataSource={data.handlers}
        pagination={false} scroll={{ x: 620 }} columns={[
          { title: 'Handler', render: (_, item) => item.handler ? <Button type="link" size="small"
            onClick={() => openHistory({ ...range, handler: item.handler! })}>{item.handler}</Button> : '无 Handler' },
          { title: '执行次数', width: '32%', render: (_, item) => <div className="schedule-volume">
            <div className="schedule-band"><span style={{ width: Number(item.total) * 100 / largest + '%' }} /></div>
            <strong>{number(item.total)}</strong></div> },
          { title: '成功次数', dataIndex: 'success', render: number },
          { title: '成功占比', render: (_, item) => ratio(item.success, item.total) },
          { title: '平均耗时', dataIndex: 'averageDurationMs', render: duration },
        ]} />
    </>}
  </div>;
}

/**
 * 展示从 0 开始的实际编号，避免将编号误解成执行进度。旧流水没有分片数据。
 *
 * @param item 中心返回的单条历史记录
 * @returns 分片编号与总数，缺少任意一项时显示占位符
 */
function shardLabel(item: Execution) {
  return item.shardIndex == null || item.shardCount == null ? '—' : '编号 ' + item.shardIndex + ' · 共 ' + item.shardCount + ' 片';
}

/**
 * 展示单条流水的批次、分片编号、生命周期、分发参数和日志，业务内容统一作为纯文本渲染。
 *
 * @param props 被选中的流水号与关闭回调
 * @returns 按需请求详情的侧边栏
 */
function ExecutionDrawer({ id, close }: { id?: string; close: () => void }) {
  const { value, error, loading } = useSnapshot<Execution>(id && 'history-detail?' + new URLSearchParams({ executionId: id }), 0);
  return <Drawer title="执行明细" size="large" open={!!id} onClose={close}>
    {loading && <Spin />}
    {error && <Alert type="warning" message={error} showIcon />}
    {value && <>
      <Descriptions column={1} className="schedule-details" items={[
        { key: 'id', label: '执行流水 ID', children: value.executionId },
        { key: 'job', label: '任务定义 ID', children: value.jobId },
        { key: 'batch', label: '批次 ID', children: value.batchId || '—' },
        { key: 'shard', label: '分片', children: shardLabel(value) },
        { key: 'status', label: '执行状态', children: states[value.status]?.label || value.status },
        { key: 'handler', label: 'Handler', children: value.handler || '—' },
        { key: 'node', label: '执行节点', children: [value.dispatched ? '分发' : '本地', value.workerId].filter(Boolean).join(' · ') },
        { key: 'started', label: '分发时间', children: date(value.startedAt) },
        { key: 'received', label: '接收时间', children: date(value.receivedAt) },
        { key: 'finished', label: '结束时间', children: date(value.finishedAt) },
        { key: 'duration', label: '执行耗时', children: duration(value.durationMs) },
      ]} />
      <h4>分发参数</h4><pre className="schedule-payload">{value.parameters || '无参数'}</pre>
      <h4>执行日志</h4><pre className="schedule-payload">{value.executionLog || '暂无日志'}</pre>
    </>}
  </Drawer>;
}

/**
 * 按服务端页号读取流水。清理针对整个历史库的过期记录，独立于当前筛选条件。
 *
 * @param props 手动刷新序号与其他页签带入的初始条件
 * @returns 历史查询、清理入口与详情
 */
export function ExecutionHistory({ revision, initial }: { revision: number; initial: HistoryFilter }) {
  const [form] = Form.useForm();
  const [filters, setFilters] = useState<HistoryFilter>(() => initial.batchId ? initial
    : { from: Date.now() - 86_400_000, ...initial });
  const [page, setPage] = useState(1);
  const [id, setId] = useState<string>();
  /*
   * 查看同批分片时只按批次 ID 查询，防止状态、节点或时间条件隐藏其他分片。
   * 独立记录批次页码，返回列表时保留此前查询和所处页。
   */
  const [batch, setBatch] = useState<{ id: string; page: number }>();
  const query = new URLSearchParams({ page: String(batch?.page ?? page) });
  Object.entries(batch ? { batchId: batch.id } : filters).forEach(([key, value]) => {
    if (value != null && String(value).trim()) query.set(key, String(value).trim());
  });
  const { value: listing, error, loading, refresh } = useSnapshot<Listing>('history?' + query, revision);
  const { dialog, confirm } = useConfirmation(refresh);
  const days = listing?.retentionDays || 0;
  const result = listing?.page;
  return <div className="schedule-ops">
    {dialog}
    {batch && <div className="schedule-toolbar">
      <span className="schedule-muted">批次 ID　{batch.id}</span>
      <Button onClick={() => setBatch(undefined)}>返回查询结果</Button>
    </div>}
    <Form form={form} layout="inline" className="schedule-query" style={batch ? { display: 'none' } : undefined}
      initialValues={{ ...initial, range: [filters.from == null ? null : dayjs(filters.from), filters.to == null ? null : dayjs(filters.to)] }}
      onValuesChange={changed => {
        /*
         * 长批次可能跨天。手工输入批次号时清掉默认的最近一天，保留用户指定的时间条件。
         */
        if (changed.batchId?.trim() && initial.from == null && initial.to == null && !form.isFieldTouched('range')) {
          form.setFieldValue('range', null);
        }
      }}
      onFinish={({ range, ...fields }: HistoryFilter & { range?: [Dayjs | null, Dayjs | null] }) => {
        setPage(1);
        setFilters({ ...fields, from: range?.[0]?.valueOf(), to: range?.[1]?.valueOf() });
        refresh();
      }}>
      <Form.Item name="range"><DatePicker.RangePicker allowEmpty={[true, true]} showTime
        placeholder={['分发时间起', '分发时间止（不含）']} /></Form.Item>
      {([['jobId', '任务定义 ID'], ['batchId', '批次 ID'], ['handler', 'Handler'], ['workerId', '节点 ID']]).map(([key, label]) =>
        <Form.Item name={key} key={key}><Input aria-label={label} placeholder={label} allowClear /></Form.Item>)}
      <Form.Item name="status"><Select aria-label="执行状态" placeholder="执行状态" allowClear
        options={statuses.map(value => ({ value, label: states[value].label }))} /></Form.Item>
      <Button type="primary" htmlType="submit">查询</Button>
    </Form>
    {error && <Alert type="warning" message={error} showIcon />}
    {listing && <div className="schedule-toolbar">
      <span className="schedule-muted">已入库 {number(result?.total)} 条 · 按标识精确匹配 · {days > 0 ? '结束后保留 ' + days + ' 天' : '未启用过期清理'}</span>
      <Button danger disabled={days <= 0 || loading} onClick={() => confirm({
        title: '清理过期执行明细', path: 'history-cleanup', body: { retentionDays: days }, danger: true,
        description: '将清理所有已结束超过 ' + days + ' 天的执行明细，包括参数和日志。操作覆盖全部任务，不受当前筛选限制，清理后无法恢复。',
      })}>清理过期明细</Button>
    </div>}
    {!error && <Table<Execution> rowKey="executionId" size="middle" loading={loading} scroll={{ x: 1070 }}
      dataSource={result?.records} pagination={result ? { current: result.page, pageSize: result.size,
        total: Number(result.total), showSizeChanger: false,
        onChange: next => batch ? setBatch({ ...batch, page: next }) : setPage(next) } : false} columns={[
        { title: '任务定义 ID / 流水 ID', render: (_, item) => <div className="schedule-key"><strong>{item.jobId}</strong>
          <small>{item.executionId}</small></div> },
        { title: '分片 / 批次', width: 165, render: (_, item) => <div className="schedule-key">
          <strong>{shardLabel(item)}</strong>
          {item.batchId && !batch && <Button type="link" size="small" title={'查看同批分片 ' + item.batchId}
            onClick={() => setBatch({ id: item.batchId!, page: 1 })}>查看同批 · {item.batchId.slice(0, 8)}</Button>}
        </div> },
        { title: 'Handler / 执行节点', render: (_, item) => <div className="schedule-key"><strong>{item.handler || '—'}</strong>
          <small>{item.dispatched ? '分发' : '本地'} {item.workerId}</small></div> },
        { title: '分发时间', dataIndex: 'startedAt', render: date },
        { title: '执行耗时', dataIndex: 'durationMs', render: duration },
        { title: '状态', render: (_, item) => <Tag color={states[item.status]?.color}>{states[item.status]?.label || item.status}</Tag> },
        { title: '操作', render: (_, item) => <Button type="link" size="small" onClick={() => setId(item.executionId)}>明细与日志</Button> },
      ]} />}
    <ExecutionDrawer id={id} close={() => setId(undefined)} />
  </div>;
}

/**
 * 批次结束后以服务端最终跳过数为准，执行中或停止中按领取数量计算剩余量。
 * 已领取的片仍会等待回传或超时，不能再被管理员停止。
 *
 * @param batch 当前批次统计
 * @returns 尚未派发的分片数
 */
function unissued(batch: ShardBatch) {
  if (batch.finishedAt != null) return batch.skipped;
  const settled = batch.success + batch.failed + batch.rejected + batch.timeout;
  return Math.max(0, batch.total - settled - batch.inFlight);
}

/**
 * 使用本次实际计划数计算进度，单片补跑的分母始终为 1。
 * 已停止的批次会保留未派发数量，未派发的分片不计入已结束数。
 *
 * @param props 单个批次的中心内存快照
 * @returns 已结束与计划分片数、结果分布、待派发或未派发数量
 */
function BatchProgress({ batch }: { batch: ShardBatch }) {
  const errors = batch.failed + batch.rejected + batch.timeout;
  const settled = batch.success + errors;
  const pending = unissued(batch);
  return <div className="schedule-key">
    <strong>{number(settled)} / {number(batch.total)}</strong>
    <div className="schedule-band" aria-hidden="true">
      <span style={{ flexGrow: batch.success, background: states.SUCCESS.color }} />
      <span style={{ flexGrow: errors, background: states.FAILED.color }} />
      <span style={{ flexGrow: batch.inFlight + pending, background: 'transparent' }} />
    </div>
    <small>成功 {number(batch.success)} · {batch.status === 'RUNNING' ? '待派发 ' : '未派发 '}{number(pending)}</small>
  </div>;
}

/**
 * 只查询当前调度中心的批次摘要，无需数据源，也不按分片总数申请浏览器内存。
 * 进入历史时只传批次 ID，查询已入库的明细。停止操作绑定批次，不影响任务定义或其他触发。
 *
 * @param props 手动刷新序号与历史导航回调
 * @returns 批次列表、进度、并发和异常统计、停止确认框
 */
export function ShardBatches({ revision, openHistory }: Navigation) {
  const { value: batches, error, loading, refresh } = useSnapshot<ShardBatch[]>('shard-batches', revision, 3_000);
  const { dialog, confirm } = useConfirmation(refresh);
  const [search, setSearch] = useState('');
  const [state, setState] = useState<ShardBatch['status']>();
  const query = search.trim().toLowerCase();
  const visible = batches?.filter(batch => (!state || batch.status === state)
    && [batch.jobId, batch.batchId, batch.handler].some(value => value?.toLowerCase().includes(query)));
  return <div className="schedule-ops">
    {dialog}
    <div className="schedule-toolbar">
      <Space wrap>
        <Input className="schedule-search" aria-label="搜索分片批次" placeholder="任务、批次 ID 或 Handler"
          allowClear value={search} onChange={event => setSearch(event.target.value)} />
        <Select aria-label="批次状态" placeholder="全部状态" allowClear value={state} onChange={setState}
          options={Object.entries(batchStates).map(([value, item]) => ({ value, label: item.label }))} />
      </Space>
      <span className="schedule-muted">当前调度中心 · 执行中和最近结束的批次 · 每 3 秒刷新</span>
    </div>
    {error ? <Alert type="warning" message={error} showIcon /> :
      <Table<ShardBatch> rowKey="batchId" size="middle" dataSource={visible} loading={loading} scroll={{ x: 1220 }}
        pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }}
        locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={query || state ? '没有匹配的批次' : '当前调度中心暂无分片批次'} /> }}
        expandable={{ expandedRowRender: batch => <Descriptions className="schedule-details" size="small" column={2} items={[
          { key: 'id', label: '批次 ID', children: batch.batchId },
          { key: 'handler', label: 'Handler', children: batch.handler || '—' },
          { key: 'count', label: '任务分片总数', children: number(batch.shardCount) },
          { key: 'total', label: '本次计划分片数', children: number(batch.total) },
          { key: 'error', label: '最近错误', span: 2, children: batch.lastError || '—' },
        ]} /> }}
        columns={[
          { title: '任务 / 批次 ID', render: (_, batch) => <div className="schedule-key">
            <strong>{batch.jobId}</strong><small>{batch.batchId}</small></div> },
          { title: '状态', width: 95, render: (_, batch) => <div className="schedule-key">
            <div><Tag color={batchStates[batch.status]?.color}>{batchStates[batch.status]?.label || batch.status}</Tag></div>
            <small>{batch.remote ? '远程' : '本地'}{batch.total === 1 && batch.shardCount > 1 && ' · 补跑'}</small></div> },
          { title: '进度（已结束 / 计划）', width: 219, render: (_, batch) => <BatchProgress batch={batch} /> },
          { title: '吞吐 / 重试', width: 142, render: (_, batch) => <div className="schedule-key">
            <strong>{number(batch.rate)} 片/秒</strong><small>重试 {number(batch.retries)} 次</small></div> },
          { title: '在途 / 自适应上限', width: 145, render: (_, batch) => <div className="schedule-key">
            <strong>{number(batch.inFlight)} / {number(batch.parallelism)}</strong>
            <small>{batch.remote ? '可用节点 ' + number(batch.workers) : '中心执行'}</small></div> },
          { title: '异常分片', width: 158, render: (_, batch) => <div className="schedule-key">
            <strong>失败 {number(batch.failed)}</strong>
            <small>拒绝 {number(batch.rejected)} · 超时 {number(batch.timeout)}</small></div> },
          { title: '开始 / 结束', width: 163, render: (_, batch) => <div className="schedule-key">
            <strong>{date(batch.startedAt)}</strong><small>{date(batch.finishedAt)}</small></div> },
          { title: '操作', width: 105, render: (_, batch) => <div className="schedule-key">
            <Button type="link" size="small" onClick={() => openHistory({ batchId: batch.batchId })}>同批历史</Button>
            {batch.status === 'RUNNING' && unissued(batch) > 0 && <Button type="link" size="small" danger onClick={() => confirm({
              title: '停止后续分片', path: 'shard-stop', body: { batchId: batch.batchId }, danger: true,
              description: '将停止任务 ' + batch.jobId + ' 的批次 ' + batch.batchId
                + ' 中尚未派发的分片。已派发的分片继续执行，中心会等待在途结果。后续触发不受影响。',
            })}>停止派发</Button>}
          </div> },
        ]} />}
    <span className="schedule-muted">进度来自当前中心的内存记录。展开行可查看最近错误。同批历史依赖明细存储，成功分片采样时仅显示已入库的记录。</span>
  </div>;
}

/**
 * 按节点展示注册中心可见的心跳、并发使用量和执行计数，暂停仅限制后续分发。
 *
 * @param props 主页面刷新序号和节点历史导航回调
 * @returns 工作节点列表及暂停和恢复操作
 */
export function WorkerList({ revision, openHistory }: Navigation) {
  const { value: workers, error, loading, refresh } = useSnapshot<Worker[]>('workers', revision, 10_000);
  const { dialog, confirm } = useConfirmation(refresh);
  const [search, setSearch] = useState('');
  const query = search.trim().toLowerCase();
  const visible = workers?.filter(item => [item.nodeId, item.address, ...item.handlers].some(text => text?.toLowerCase().includes(query)));
  return <div className="schedule-ops">
    {dialog}
    <div className="schedule-toolbar">
      <Space wrap>
        <Input className="schedule-search" allowClear value={search} onChange={event => setSearch(event.target.value)}
          aria-label="搜索工作节点" placeholder="节点 ID、地址或 Handler" />
        {workers && <span>在线 {workers.length} · 可分发 {workers.filter(node => node.enabled).length}</span>}
      </Space>
      <span className="schedule-muted">每 10 秒刷新 · 压力按活动任务数与并发上限计算</span>
    </div>
    {error ? <Alert type="warning" message={error} showIcon /> :
      <Table<Worker> rowKey="nodeId" size="middle" dataSource={visible} loading={loading} scroll={{ x: 1050 }}
        pagination={{ pageSize: 10, hideOnSinglePage: true }} locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={query ? '未找到匹配节点' : '暂未发现已注册的工作节点'} /> }} columns={[
          { title: '节点 ID / 地址', render: (_, item) => <div className="schedule-key">
            <strong>{item.nodeId}</strong><small>{item.address}</small></div> },
          { title: 'Handler', render: (_, item) => <div className="schedule-key">{item.handlers.join('、')}</div> },
          { title: '节点压力', width: 140, render: (_, item) => {
            const rate = item.capacity > 0 ? item.active / item.capacity : 0;
            return <div className="schedule-key"><strong>{item.active} / {item.capacity} · {ratio(item.active, item.capacity)}</strong>
              <div className="schedule-band"><span style={{ width: Math.min(rate * 100, 100) + '%',
                backgroundColor: rate >= 1 ? '#d94555' : rate >= 0.8 ? '#d47c13' : '#16996e' }} /></div></div>;
          } },
          { title: '完成 / 失败', render: (_, item) => number(item.completed) + ' / ' + number(item.failed) },
          { title: '最近心跳', dataIndex: 'heartbeatTime', render: date },
          { title: '分发状态', render: (_, item) => <Tag color={item.enabled ? 'success' : 'warning'}>{item.enabled ? '已启用' : '已暂停'}</Tag> },
          { title: '操作', render: (_, item) => <Space size={2}>
            <Button type="link" size="small" onClick={() => openHistory({ workerId: item.nodeId })}>历史</Button>
            <Button type="link" size="small" danger={item.enabled} onClick={() => confirm({
              title: item.enabled ? '暂停节点分发' : '恢复节点分发', path: 'worker-dispatch', danger: item.enabled,
              body: { nodeId: item.nodeId, enabled: !item.enabled },
              description: item.enabled ? '暂停向 ' + item.nodeId + ' 分发新任务。已接收的任务将继续执行。'
                : '允许向 ' + item.nodeId + ' 分发新任务，适用于此节点的全部 Handler。',
            })}>{item.enabled ? '暂停分发' : '恢复分发'}</Button>
          </Space> },
        ]} />}
  </div>;
}
