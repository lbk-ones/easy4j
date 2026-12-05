import { Descriptions, Empty } from 'antd';
import type { Row } from './shared';

type Props = { data: Row | null; type: string };

/** 对长文本尝试格式化 JSON，普通文本按原样展示。 */
function formatValue(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—';
  if (typeof value !== 'string') return typeof value === 'object' ? JSON.stringify(value, null, 2) : String(value);
  try { return JSON.stringify(JSON.parse(value), null, 2); } catch { return value; }
}

const requestGroups: Array<[string, Array<[string, string]>]> = [
  ['基本信息', [['id','日志 ID'], ['tag','标签'], ['tagDesc','标签描述'], ['traceId','Trace ID'], ['status','状态'], ['processTime','耗时（ms）'], ['createDate','创建时间'], ['targetId','目标 ID'], ['targetId2','目标 ID 2'], ['operateCode','操作人代码'], ['operateName','操作人姓名']]],
  ['请求与响应', [['params','参数'], ['remark','备注']]],
  ['异常信息', [['errorInfo','错误信息']]],
];
const operationGroups: Array<[string, Array<[string, string]>]> = [
  ['基本信息', [['id','日志 ID'], ['module','模块'], ['action','动作'], ['description','描述'], ['success','结果'], ['costTime','耗时（ms）'], ['createdAt','创建时间'], ['updatedAt','更新时间'], ['businessType','业务类型'], ['businessId','业务 ID'], ['businessNo','业务流水号'], ['operatorId','操作人 ID'], ['operatorName','操作人'], ['operatorIp','操作人 IP'], ['operatorUa','User-Agent']]],
  ['请求信息', [['requestMethod','请求方法'], ['requestUrl','请求地址'], ['requestParams','请求参数'], ['requestBody','请求体']]],
  ['响应信息', [['responseCode','响应状态码'], ['responseData','响应数据']]],
  ['异常信息', [['errorMsg','错误信息']]],
];

export default function LogDetail({ data, type }: Props) {
  if (!data || typeof data !== 'object') return <Empty description="未找到记录" />;
  if (data.错误) return <div role="alert">{data.错误}</div>;
  const groups = type === 'requests' ? requestGroups : operationGroups;
  // 保留服务端新增字段，避免详情字段被界面遗漏。
  const known = new Set(groups.flatMap(([, fields]) => fields.map(([key]) => key)));
  const other = Object.keys(data).filter(key => !known.has(key)).map(key => [key, key] as [string, string]);
  return <>{[...groups, ['其他信息', other] as [string, Array<[string, string]>]].map(([title, fields]) => {
    const present = fields.filter(([key]) => data[key] !== undefined && data[key] !== null && data[key] !== '');
    if (!present.length) return null;
    return <section key={title} className="detail-section"><h3>{title}</h3><Descriptions bordered size="small" column={1} items={present.map(([key, label]) => ({ key, label, children: <pre className="detail-value">{formatValue(data[key])}</pre> }))} /></section>;
  })}</>;
}
