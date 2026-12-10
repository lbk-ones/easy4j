import { Alert, Card, Skeleton, Tag } from 'antd';
import type { ReactNode } from 'react';
import { nodeStates, type Instance } from './data';

/**
 * 展示页面标题、统计范围说明及可选的页面操作。
 *
 * @param props 页面标题、说明和页面操作
 * @returns 后台页面标题区域
 */
export function PageHeading({ title, description, action }: { title: string; description: string; action?: ReactNode }) {
  return <header className="page-heading">
    <div><h1>{title}</h1><p>{description}</p></div>
    {action}
  </header>;
}

/**
 * 用相同的统计卡片样式展示实例和调用指标，首次读取时保留布局。
 *
 * @param props 指标名称、值、附注及可选图标
 * @returns 单个指标卡片
 */
export function StatCard({ label, value, hint, icon, loading = false }: {
  label: string; value: string; hint: string; icon: ReactNode; loading?: boolean;
}) {
  return <Card className="stat-card">
    <div className="stat-label">{label}<span className="stat-icon" aria-hidden="true">{icon}</span></div>
    {loading ? <Skeleton.Input active size="small" /> : <strong className="stat-value">{value}</strong>}
    <span className="stat-hint">{hint}</span>
  </Card>;
}

const palette = { NORMAL: 'success', BUSY: 'warning', STALE: 'error', DISABLED: 'default', UNKNOWN: 'default' } as const;

/**
 * 显示单个提供方状态，避免将采集失联和治理禁用合并为一种状态。
 *
 * @param props 实例最近报告的状态
 * @returns 带颜色和文本的状态标记
 */
export function StatusTag({ status }: { status: Instance['nodeStatus'] }) {
  return <Tag color={palette[status] ?? 'default'}>{status === 'UNKNOWN' ? '未知' : nodeStates[status]}</Tag>;
}

/**
 * 提示本次查询失败。页面保留上次成功读取的同条件数据。
 *
 * @param props 查询名称和可选的错误信息
 * @returns 查询失败提示，没有错误时返回空
 */
export function QueryError({ label, error }: { label: string; error?: string }) {
  return error ? <Alert className="query-error" type="warning" showIcon title={label} description={error} /> : null;
}
