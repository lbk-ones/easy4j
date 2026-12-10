import { ArrowRightOutlined, SearchOutlined } from '@ant-design/icons';
import { Button, Card, Descriptions, Drawer, Form, Input, Select, Space, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useState } from 'react';
import { Link, useOutletContext, useSearchParams } from 'react-router-dom';
import { PageHeading, QueryError, StatusTag } from './components';
import { address, dayClock, display, nodeStates, type Instance, type MonitorContext } from './data';

const statusOptions = [{ value: '', label: '全部状态' }, ...Object.entries(nodeStates)
  .map(([value, label]) => ({ value, label })), { value: 'UNKNOWN', label: '未知' }];

/**
 * 返回快照中一条服务实例的标识。同一进程可导出多个服务。
 *
 * @param node 提供方的服务实例快照
 * @returns 适合表格定位的组合键
 */
function instanceKey(node: Instance) {
  return JSON.stringify([node.serviceName, node.instanceId]);
}

/**
 * 生成该服务实例的服务端趋势入口。
 *
 * @param node 当前提供方服务实例
 * @returns 含服务与实例筛选条件的趋势路由
 */
function trendLink(node: Instance) {
  return '/trends?' + new URLSearchParams({ service: node.serviceName, instance: node.instanceId });
}

/**
 * 查询和筛选提供方实例，展开资源明细或跳转到该实例的调用趋势。
 *
 * @returns 实例管理工作区
 */
export default function Instances() {
  const { snapshot } = useOutletContext<MonitorContext>();
  const [search, setSearch] = useSearchParams();
  const [status, setStatus] = useState('');
  const [keyword, setKeyword] = useState('');
  const [opened, setOpened] = useState<Instance>();
  const instances = snapshot.data?.instances ?? [];
  const service = search.get('service') ?? '';
  const services = [...new Set([...instances.map(node => node.serviceName), service])].filter(Boolean)
    .sort((a, b) => a.localeCompare(b, 'zh-CN'));
  const query = keyword.trim().toLowerCase();
  const filtered = instances.filter(node =>
    (!service || node.serviceName === service) && (!status || node.nodeStatus === status)
    && (!query || `${node.serviceName} ${address(node)} ${node.instanceId}`.toLowerCase().includes(query)),
  );
  const detail = opened && (instances.find(node => instanceKey(node) === instanceKey(opened)) ?? opened);
  const columns: ColumnsType<Instance> = [
    {
      title: '服务 / 监听地址', key: 'endpoint', width: 230,
      render: (_, node) => <div className="instance-endpoint">
        <Button type="link" onClick={() => setOpened(node)}>{node.serviceName}</Button>
        <span className="mono">{address(node)}</span>
      </div>,
    },
    { title: '状态', dataIndex: 'nodeStatus', width: 82, render: (state: Instance['nodeStatus']) => <StatusTag status={state} /> },
    {
      title: '协议 / 版本', key: 'protocols', width: 154,
      render: (_, node) => <div className="stack-cell"><span>{node.protocols || '—'}</span>
        <span className="quiet">{node.serviceVersions || '—'}</span></div>,
    },
    {
      title: 'CPU / 内存', key: 'resource', width: 140,
      render: (_, node) => `${display(node.cpuPercent, '%')} / ${display(node.memoryPercent, '%')}`,
    },
    {
      title: '连接 / 权重', key: 'connection', width: 106,
      render: (_, node) => `${display(node.connectionCount)} / ${display(node.nodeWeight)}`,
    },
    {
      title: '最近采样', dataIndex: 'sampledAt', width: 132, sorter: (a, b) => a.sampledAt - b.sampledAt,
      render: (sampledAt: number) => dayClock.format(sampledAt),
    },
    {
      title: '操作', key: 'action', width: 120,
      render: (_, node) => <Link to={trendLink(node)}>查看趋势 <ArrowRightOutlined /></Link>,
    },
  ];
  return <div className="monitor-page">
    <PageHeading title="提供方实例" description="按服务、状态或地址查看实例心跳、连接和资源使用情况。" />
    <QueryError label="实例快照读取失败" error={snapshot.error} />
    <Card className="monitor-card" title="实例列表"
      extra={<Tag className="period-tag">{filtered.length} / {instances.length} 条记录</Tag>}>
      <Form layout="vertical" className="instance-filters">
        <Form.Item label="服务" htmlFor="instance-service">
          <Select id="instance-service" showSearch={{ optionFilterProp: 'label' }} value={service}
            options={[{ value: '', label: '全部服务' }, ...services.map(value => ({ value, label: value }))]}
            onChange={value => setSearch(value ? { service: value } : {}, { replace: true })} />
        </Form.Item>
        <Form.Item label="状态" htmlFor="instance-status">
          <Select id="instance-status" value={status} options={statusOptions} onChange={setStatus} />
        </Form.Item>
        <Form.Item label="关键词" htmlFor="instance-search">
          <Input id="instance-search" prefix={<SearchOutlined />} value={keyword} allowClear
            placeholder="服务名或 IP 地址" onChange={event => setKeyword(event.target.value)} />
        </Form.Item>
      </Form>
      <Table<Instance> className="instance-table" columns={columns} dataSource={filtered} rowKey={instanceKey}
        loading={snapshot.loading} scroll={{ x: 962 }} locale={{ emptyText: '当前筛选下暂无实例记录' }}
        pagination={{ defaultPageSize: 10, pageSizeOptions: [10, 20, 50], showSizeChanger: true, hideOnSinglePage: true }} />
    </Card>
    <Drawer title="实例详情" open={!!detail} onClose={() => setOpened(undefined)}
      size="default" extra={detail && <Link to={trendLink(detail)}>查看趋势 <ArrowRightOutlined /></Link>}>
      {detail && <>
        <Space orientation="vertical" size={3} className="instance-detail-title">
          <strong>{detail.serviceName}</strong>
          <span className="mono">{address(detail)}</span>
        </Space>
        <Descriptions column={1} size="small" items={[
          { key: 'state', label: '状态', children: <StatusTag status={detail.nodeStatus} /> },
          { key: 'protocols', label: '协议', children: detail.protocols || '—' },
          { key: 'versions', label: '服务版本', children: detail.serviceVersions || '—' },
          { key: 'boot', label: '启动时间', children: dayClock.format(detail.startupAt) },
          { key: 'sample', label: '最近采样', children: dayClock.format(detail.sampledAt) },
          { key: 'connections', label: '连接 / 权重', children: `${display(detail.connectionCount)} / ${display(detail.nodeWeight)}` },
          { key: 'host', label: '主机 CPU / 内存', children: `${display(detail.cpuPercent, '%')} / ${display(detail.memoryPercent, '%')}` },
          { key: 'jvm', label: 'JVM CPU / 内存', children: `${display(detail.jvmCpuPercent, '%')} / ${display(detail.jvmMemoryPercent, '%')}` },
          { key: 'disk', label: '主机磁盘', children: display(detail.diskPercent, '%') },
        ]} />
      </>}
    </Drawer>
  </div>;
}
