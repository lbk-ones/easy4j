import {useEffect, useRef, useState} from 'react';
import {Alert, Button, Card, DatePicker, Drawer, Form, Input, Select, Spin, Table, Tabs, Tag} from 'antd';
import {api, type Row} from './shared';
import LogDetail from './LogDetail';

export default function Logs() {
    const [type, setType] = useState('requests');
    const [page, setPage] = useState(1);
    const [data, setData] = useState<Row>({records: [], total: 0});
    const [filters, setFilters] = useState<Row>({});
    const [loading, setLoading] = useState(false);
    const [error, setError] = useState('');
    const [detail, setDetail] = useState<any>(null);
    const [open, setOpen] = useState(false);
    const [detailLoading, setDetailLoading] = useState(false);
    const sequence = useRef(0);
    useEffect(() => {
        const query = new URLSearchParams({page: String(page)});
        Object.entries(filters).forEach(([key, value]) => {
            if (value) query.set(key, String(value));
        });
        setLoading(true);
        setError('');
        api('logs/' + type + '?' + query).then(setData).catch(e => setError(e.message)).finally(() => setLoading(false));
    }, [type, page, filters]);
    const show = async (id: string) => {
        const current = ++sequence.current;
        setOpen(true);
        setDetail(null);
        setDetailLoading(true);
        try {
            const result = await api('logs/' + (type === 'requests' ? 'request-detail' : 'operation-detail') + '?' + new URLSearchParams({id: String(id)}));
            if (current === sequence.current) setDetail(result);
        } catch (e) {
            if (current === sequence.current) setDetail({错误: (e as Error).message});
        } finally {
            if (current === sequence.current) setDetailLoading(false);
        }
    };
    const columns = [{
        title: '时间',
        dataIndex: type === 'requests' ? 'createDate' : 'createdAt'
    }, {
        title: type === 'requests' ? '标签' : '模块 / 动作',
        render: (_: unknown, row: Row) => type === 'requests' ? row.tag : [row.module, row.action].filter(Boolean).join(' / ')
    }, {
        title: '结果', render: (_: unknown, row: Row) => {
            const status = String(type === 'requests' ? row.status : row.success);
            return <Tag
                color={status === '1' ? 'success' : status === '0' ? 'error' : 'default'}>{status === '1' ? '成功' : status === '0' ? '失败' : '未结算'}</Tag>;
        }
    }, {
        title: '耗时',
        render: (_: unknown, row: Row) => (type === 'requests' ? row.processTime : row.costTime) ?? '—'
    }, {
        title: '操作',
        render: (_: unknown, row: Row) => <Button type="link" onClick={() => show(String(row.id))}>查看</Button>
    }];
    return <Card className="surface" title="日志中心"><Tabs activeKey={type} onChange={value => {
        sequence.current++;
        setType(value);
        setPage(1);
        setFilters({});
        setOpen(false);
    }} items={[{key: 'requests', label: '请求日志'}, {key: 'operations', label: '操作日志'}]}/>
        <Form key={type} layout="inline" className="filters" onFinish={values => {
            const {range, ...rest} = values;
            if (range?.[0]) rest.from = range[0].toISOString();
            if (range?.[1]) rest.to = range[1].toISOString();
            setPage(1);
            setFilters(rest);
        }}><Form.Item name="range"><DatePicker.RangePicker showTime/></Form.Item><Form.Item name="status"><Select
            allowClear placeholder="结果" style={{width: 100}} options={[{value: '1', label: '成功'}, {
            value: '0',
            label: '失败'
        }]}/></Form.Item>{(type === 'requests' ? [['traceId', 'Trace ID'], ['tag', '标签']] : [['module', '模块'], ['action', '动作'], ['operator', '操作人'], ['businessId', '业务主键']]).map(([key, label]) =>
            <Form.Item name={key} key={key}><Input placeholder={label} allowClear/></Form.Item>)}<Form.Item><Button
            type="primary" htmlType="submit">查询</Button></Form.Item></Form>
        {error && <Alert type="error" message={error} showIcon/>}<Table rowKey="id" loading={loading} columns={columns}
                                                                        dataSource={data.records || []}
                                                                        scroll={{x: 'max-content'}} pagination={{
            current: page,
            pageSize: Number(data.pageSize || 50),
            total: Number(data.total || 0),
            showSizeChanger: false,
            onChange: setPage
        }}/><Drawer title="日志详情" open={open} onClose={() => {
            sequence.current++;
            setOpen(false);
        }} size="large">{detailLoading ? <Spin/> : <LogDetail data={detail} type={type}/>}</Drawer></Card>;
}

