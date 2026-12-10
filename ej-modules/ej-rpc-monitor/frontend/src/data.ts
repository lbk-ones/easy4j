import { useEffect, useState } from 'react';

export const DEFAULT_POLL = 15_000;

export const kinds = {
  SERVER: '服务端调用',
  CLIENT: '客户端调用',
  ATTEMPT: '首次发送尝试',
  RETRY: '同地址重试',
  FAILOVER: '跨实例切换',
  SEND: '异步发送',
  TRANSPORT: '协议层异常',
  LOCAL_SERVER: '进程内服务端',
  LOCAL_CLIENT: '进程内客户端',
} as const;

export type CallKind = keyof typeof kinds;

export const nodeStates = {
  NORMAL: '在线',
  BUSY: '繁忙',
  STALE: '失联',
  DISABLED: '禁用',
} as const;

export type NodeState = keyof typeof nodeStates;

export interface Instance {
  serviceName: string;
  instanceId: string;
  hostName: string;
  rpcPort: number;
  startupAt: number;
  sampledAt: number;
  nodeStatus: NodeState | 'UNKNOWN';
  nodeWeight: number;
  connectionCount: number;
  cpuPercent: number;
  jvmCpuPercent: number;
  memoryPercent: number;
  jvmMemoryPercent: number;
  diskPercent: number;
  protocols: string;
  serviceVersions: string;
}

export interface Snapshot {
  intervalMillis: number;
  observedAt: number;
  services: string[];
  instances: Instance[];
}

export const metrics = {
  qps: { label: 'QPS', unit: ' 次/s', color: '#722ed1' },
  latency: { label: '平均耗时', unit: ' ms', color: '#2767ad' },
  success: { label: '成功率', unit: '%', color: '#178061' },
  failure: { label: '错误率', unit: '%', color: '#bc476c' },
} as const;

export type Metric = keyof typeof metrics;

export const reasons = {
  timeoutCount: '响应超时',
  notSentCount: '确认未发送',
  unknownCount: '结果未知',
  noProviderCount: '无可用节点',
  rejectedCount: '执行拒绝',
  decodeCount: '解码失败',
  writeErrorCount: '响应写失败',
} as const;

const emptyCounters = {
  callCount: 0, okCount: 0, durationCount: 0, durationNanos: 0, timeoutCount: 0,
  notSentCount: 0, unknownCount: 0, noProviderCount: 0, rejectedCount: 0, decodeCount: 0, writeErrorCount: 0,
};

export type Counters = typeof emptyCounters;
export type Point = Counters & { slotAt: number; reportedInstances: number };

export interface Trend {
  kind: CallKind;
  from: number;
  to: number;
  stepMillis: number;
  points: Point[];
}

type WireNumbers<T> = {
  [K in keyof T]: T[K] extends number ? number | string : T[K];
};

type WireSnapshot = Omit<WireNumbers<Snapshot>, 'instances'> & { instances: WireNumbers<Instance>[] };
type WireTrend = Omit<WireNumbers<Trend>, 'points'> & { points: WireNumbers<Point>[] };
type Reply = { available: boolean; message?: string };

/**
 * 获取实例快照，将 Java 长整型序列化文本转换为界面用于计算的数字。
 *
 * @param payload 控制台返回的快照载荷
 * @returns 可用于筛选和展示的快照
 */
export function decodeSnapshot(payload: unknown): Snapshot {
  const raw = payload as WireSnapshot;
  return {
    intervalMillis: Number(raw.intervalMillis),
    observedAt: Number(raw.observedAt),
    services: raw.services ?? [],
    instances: raw.instances.map(instance => ({
      ...instance,
      rpcPort: Number(instance.rpcPort),
      startupAt: Number(instance.startupAt),
      sampledAt: Number(instance.sampledAt),
      nodeWeight: Number(instance.nodeWeight),
      connectionCount: Number(instance.connectionCount),
      cpuPercent: Number(instance.cpuPercent),
      jvmCpuPercent: Number(instance.jvmCpuPercent),
      memoryPercent: Number(instance.memoryPercent),
      jvmMemoryPercent: Number(instance.jvmMemoryPercent),
      diskPercent: Number(instance.diskPercent),
    })),
  };
}

/**
 * 归一化趋势时间和计数，图表按数值对齐窗口，汇总按原始事件数加权。
 *
 * @param payload 控制台返回的趋势载荷
 * @returns 数值化的趋势窗口
 */
export function decodeTrend(payload: unknown): Trend {
  const raw = payload as WireTrend;
  return {
    kind: raw.kind,
    from: Number(raw.from),
    to: Number(raw.to),
    stepMillis: Number(raw.stepMillis),
    points: raw.points.map(point => ({
      callCount: Number(point.callCount),
      okCount: Number(point.okCount),
      durationCount: Number(point.durationCount),
      durationNanos: Number(point.durationNanos),
      timeoutCount: Number(point.timeoutCount),
      notSentCount: Number(point.notSentCount),
      unknownCount: Number(point.unknownCount),
      noProviderCount: Number(point.noProviderCount),
      rejectedCount: Number(point.rejectedCount),
      decodeCount: Number(point.decodeCount),
      writeErrorCount: Number(point.writeErrorCount),
      slotAt: Number(point.slotAt),
      reportedInstances: Number(point.reportedInstances),
    })),
  };
}

export interface QueryState<T> {
  path: string;
  data?: T;
  error?: string;
  loading: boolean;
}

/**
 * 后台布局提供给各路由的快照数据和刷新控制。
 */
export interface MonitorContext {
  snapshot: QueryState<Snapshot>;
  interval: number;
  revision: number;
}

/**
 * 轮询同源监控接口。切换筛选条件时取消旧请求，单次失败保留相同条件下的上次响应。
 *
 * @param path 相对于监控 API 的路径，包含可选筛选参数
 * @param decode 将载荷转换为界面模型的稳定函数
 * @param interval 下一轮查询的延迟或根据最近结果计算延迟的函数，单位毫秒
 * @param revision 手动刷新序号
 * @returns 当前查询的数据、加载状态和错误
 */
export function useMonitorQuery<T>(path: string, decode: (payload: unknown) => T,
                                   interval: number | ((data?: T) => number), revision: number) {
  const [state, setState] = useState<QueryState<T>>({ path, loading: true });
  useEffect(() => {
    const controller = new AbortController();
    let timer: number;
    let latest: T | undefined;

    /**
     * 单次读取完成后再安排下一次，避免慢请求堆积。
     */
    async function read() {
      try {
        const response = await fetch('../api/rpc-monitor/' + path, {
          credentials: 'same-origin', cache: 'no-store', signal: controller.signal,
        });
        if (!response.ok) throw new Error(`监控请求失败（${response.status}）`);
        const payload: Reply = await response.json();
        if (!payload.available) throw new Error(payload.message || '监控数据不可用');
        if (!controller.signal.aborted) {
          latest = decode(payload);
          setState({ path, data: latest, loading: false });
        }
      } catch (error) {
        if (!controller.signal.aborted) {
          const message = error instanceof Error ? error.message : '读取监控数据失败';
          setState(previous => ({ path, error: message, loading: false, data: previous.path === path ? previous.data : undefined }));
        }
      } finally {
        if (!controller.signal.aborted) timer = window.setTimeout(read, typeof interval === 'number' ? interval : interval(latest));
      }
    }

    void read();
    return () => {
      controller.abort();
      window.clearTimeout(timer);
    };
  }, [path, decode, interval, revision]);
  return state.path === path ? state : { path, loading: true } satisfies QueryState<T>;
}

/**
 * 逐列累加原始计数和耗时，供范围内的指标与失败明细使用。
 *
 * @param points 所选时间范围内已到达的窗口
 * @returns 原始统计量合计
 */
export function totalsFor(points: Point[]): Counters {
  const totals = { ...emptyCounters };
  const keys = Object.keys(totals) as (keyof Counters)[];
  for (const point of points) {
    for (const key of keys) totals[key] += point[key];
  }
  return totals;
}

/**
 * 根据一个窗口或多个窗口的合计计算指标，无耗时样本或无分母时返回空值。
 *
 * @param counts 原始统计量
 * @param metric 需要展示的指标
 * @param stepMillis QPS 分母对应的完整窗口长度，单位毫秒
 * @returns 计算值，样本不足时为空
 */
export function metricValue(counts: Counters, metric: Metric, stepMillis: number): number | null {
  switch (metric) {
    case 'qps': return counts.callCount / (stepMillis / 1000);
    case 'latency': return counts.durationCount ? counts.durationNanos / counts.durationCount / 1e6 : null;
    case 'success': return counts.callCount ? counts.okCount / counts.callCount * 100 : null;
    case 'failure': return counts.callCount ? (counts.callCount - counts.okCount) / counts.callCount * 100 : null;
  }
}

const number = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 2 });
export const clock = new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false });
export const dayClock = new Intl.DateTimeFormat('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false });

/**
 * 格式化数值并统一无样本占位。
 *
 * @param value 数值或缺失样本
 * @param unit 需要展示的单位
 * @returns 本地化后的可读字符串
 */
export function display(value: number | null | undefined, unit = '') {
  return value == null || !Number.isFinite(value) ? '—' : number.format(value) + unit;
}

/**
 * 构建实例的地址显示文本，同时兼容 IPv6 地址。
 *
 * @param instance 包含主机地址和端口的实例
 * @returns 适合展示的地址
 */
export function address(instance: Instance) {
  return (instance.hostName.includes(':') ? `[${instance.hostName}]` : instance.hostName) + ':' + instance.rpcPort;
}
