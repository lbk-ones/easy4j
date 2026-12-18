/// <reference types="vite/client" />

import React, { Suspense, lazy, useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { HashRouter, Link, Route, Routes } from 'react-router-dom';
import { Alert, ConfigProvider, Empty, Spin } from 'antd';
import { api } from './shared';
const Logs = lazy(() => import('./Logs'));
const Snapshot = lazy(() => import('./Snapshot'));
const Management = lazy(() => import('./Management'));
const RedisMonitor = lazy(() => import('./RedisMonitor'));
const ScheduleMonitor = lazy(() => import('./ScheduleMonitor'));
const Storage = lazy(() => import('./Storage'));
import { ApiOutlined, AppstoreOutlined, ClockCircleOutlined, CodeOutlined, DatabaseOutlined, FileTextOutlined, FolderOpenOutlined, LockOutlined, SafetyCertificateOutlined, ToolOutlined } from '@ant-design/icons';
import zhCN from 'antd/locale/zh_CN';
import 'dayjs/locale/zh-cn';
import easy4jLogo from '../../../../img/easy4j.svg?inline';
import 'uno.css';
import './style.less';

type Module = { id: string; label: string; installed: boolean; reason?: string };
type Tool = { id: string; label: string; url: string; available: boolean };
type ConsoleAppearance = {
  brandName: string;
  brandSubtitle: string;
  homeEyebrow: string;
  homeTitle: string;
  homeDescription: string;
  footerText: string;
};

/*
 * 外观接口加载前或无法访问时，使用与 ConsoleProperties 一致的默认文案。
 */
const defaultAppearance: ConsoleAppearance = {
  brandName: 'Easy4j',
  brandSubtitle: '运维工作台',
  homeEyebrow: 'EASY4J CONSOLE',
  homeTitle: '运维工作台',
  homeDescription: '应用运行状态与开发工具，一处掌握。',
  footerText: '',
};

/*
 * 控制台负责页面内路由。静态文件使用相对地址，保留应用上下文路径和 Servlet 认证。
 */
const toolkitRoute = '/tools/intranet-toolkit';
const toolkitUrl = './tools/intranet-toolkit.html';
const rpcMonitorUrl = './tools/rpc-monitor.html';

const info: Record<string, { icon: React.ReactNode; description: string }> = {
  logs: { icon: <FileTextOutlined />, description: '查询请求日志与操作记录' },
  idempotency: { icon: <SafetyCertificateOutlined />, description: '查看数据库幂等记录' },
  locks: { icon: <LockOutlined />, description: '查看数据库锁及到期时间' },
  schedule: { icon: <ClockCircleOutlined />, description: '管理任务分发、工作节点与执行历史' },
  rpc: { icon: <ApiOutlined />, description: '查看 JDBC 注册中心节点' },
  redis: { icon: <DatabaseOutlined />, description: '查看实例趋势、业务缓存和降级回源' },
  storage: { icon: <FolderOpenOutlined />, description: '切换存储、管理文件与固定访问地址' },
  datasources: { icon: <DatabaseOutlined />, description: '查看已注册的多数据源' },
  metrics: { icon: <AppstoreOutlined />, description: '查询应用指标及当前测量值' },
  sauth: { icon: <SafetyCertificateOutlined />, description: '管理租户、成员、角色与资源权限' },
  security: { icon: <SafetyCertificateOutlined />, description: '查看用户和会话' },
  flyway: { icon: <CodeOutlined />, description: '查看数据库迁移脚本与状态' },
  codegen: { icon: <CodeOutlined />, description: '生成数据库业务代码' },
  initializr: { icon: <AppstoreOutlined />, description: '选择 Starter 和模板，下载项目 ZIP' },
  druid: { icon: <DatabaseOutlined />, description: '查看数据源运行状态' },
  knife4j: { icon: <ToolOutlined />, description: '查看与调试接口文档' },
};
/**
 * 展示运维模块和开发工具。内网工具集的卡片在新标签页打开独立工具文档。
 *
 * @param props 包含当前应用的首页文案，空文字不占用对应位置
 * @returns 控制台首页
 */
function Home({ appearance }: { appearance: ConsoleAppearance }) {
  const [data, setData] = useState<{records: Module[]; tools: Tool[]} | null>(null);
  const [error, setError] = useState('');
  useEffect(() => { api('modules').then(setData).catch(e => setError(e.message)); }, []);
  const { homeEyebrow, homeTitle, homeDescription, footerText } = appearance;
  const access = data?.tools?.find(item => item.id === 'sauth' && item.available);
  return <div className="home mx-auto">
    {(homeEyebrow || homeTitle || homeDescription) && <div className="intro">
      {homeEyebrow && <div className="eyebrow">{homeEyebrow}</div>}
      {homeTitle && <h1>{homeTitle}</h1>}
      {homeDescription && <p>{homeDescription}</p>}
    </div>}
    {error && <Alert type="error" showIcon message={error} />}
    {!data && !error && <Spin />}
    <h2>运维管理</h2>
    <div className="card-grid">
      <a className="portal-card" href={rpcMonitorUrl} target="_blank" rel="noopener noreferrer">
        <div className="icon"><ApiOutlined /></div>
        <div><strong>微服务 RPC 监控</strong><p>查看调用趋势和实例状态</p></div>
        <span className="arrow" aria-hidden="true">↗</span>
      </a>
      {access && <a className="portal-card" href={access.url} target="_blank" rel="noopener noreferrer">
        <div className="icon">{info.sauth.icon}</div>
        <div><strong>{access.label}</strong><p>{info.sauth.description}</p></div>
        <span className="arrow" aria-hidden="true">↗</span>
      </a>}
      {data?.records.filter(item => !access || item.id !== 'security').map(item => <Link className={'portal-card' + (!item.installed ? ' unavailable' : '')} to={item.installed ? '/' + item.id : '#'} key={item.id} onClick={e => { if (!item.installed) e.preventDefault(); }}><div className="icon">{info[item.id]?.icon}</div><div><strong>{item.label}</strong><p>{info[item.id]?.description}</p>{!item.installed && <small>{item.reason || '模块未安装'}</small>}</div><span className="arrow">→</span></Link>)}
    </div>
    <h2>开发工具</h2>
    <div className="card-grid">
      <a className="portal-card" href={toolkitUrl} target="_blank" rel="noopener noreferrer">
        <div className="icon"><ToolOutlined /></div>
        <div><strong>内网工具集</strong><p>SQL、JSON、日志与文件处理</p></div>
        <span className="arrow" aria-hidden="true">↗</span>
      </a>
      {data?.tools?.filter(item => item.id !== 'sauth').map(item => <a className={'portal-card' + (!item.available ? ' unavailable' : '')} href={item.available ? item.url : undefined} target="_blank" rel="noopener noreferrer" key={item.id}><div className="icon">{info[item.id]?.icon}</div><div><strong>{item.label}</strong><p>{info[item.id]?.description}</p>{!item.available && <small>功能未启用</small>}</div><span className="arrow">↗</span></a>)}
    </div>
    {footerText && <footer className="home-footer">{footerText}</footer>}
  </div>;
}
/**
 * 在独立文档中展示原始工具页面，使工具和控制台的样式与脚本各自生效。
 * 工具页面沿用浏览器的剪贴板、本地文件选择和下载功能。
 *
 * @returns 带返回入口和独立打开入口的工具页面
 */
function IntranetToolkit() {
  return <div className="page toolkit-page">
    <div className="toolkit-nav">
      <Link className="back" to="/">← 返回工作台</Link>
      <a href={toolkitUrl} target="_blank" rel="noopener noreferrer">在新标签页打开 ↗</a>
    </div>
    <iframe className="toolkit-frame" title="内网工具集" src={toolkitUrl} allow="clipboard-write" />
  </div>;
}

/**
 * 加载当前应用的控制台文案，并按页面内路由装载首页、开发工具或运维模块。
 *
 * @returns 控制台应用根组件
 */
function App() {
  const [appearance, setAppearance] = useState(defaultAppearance);
  useEffect(() => {
    const controller = new AbortController();
    api('appearance', controller.signal)
      .then((data: ConsoleAppearance) => {
        if (!controller.signal.aborted) setAppearance(data);
      })
      .catch(() => {
        /*
         * 外观接口失败时继续展示默认文案和模块入口。
         */
      });
    return () => controller.abort();
  }, []);
  const { brandName, brandSubtitle } = appearance;
  return <ConfigProvider locale={zhCN} theme={{token: {colorPrimary:'#722ed1', borderRadius: 10, fontFamily:'Microsoft YaHei, sans-serif'}}}>
    <link rel="icon" type="image/svg+xml" href={easy4jLogo} />
    <HashRouter>
      <header className="header">
        <Link to="/" className="brand" aria-label={!brandName && !brandSubtitle ? '返回控制台首页' : undefined}>
          <img className="brand-icon" src={easy4jLogo} alt="" width="34" height="34" />
          {brandName && <strong>{brandName}</strong>}
          {brandSubtitle && <small>{brandSubtitle}</small>}
        </Link>
      </header>
      <main>
        <Suspense fallback={<Spin />}>
          <Routes>
            <Route path="/" element={<Home appearance={appearance} />} />
            <Route path={toolkitRoute} element={<IntranetToolkit />} />
            <Route path="/logs/*" element={<div className="page"><Link className="back" to="/">← 返回工作台</Link><Logs /></div>} />
            <Route path="/redis" element={<div className="page"><Link className="back" to="/">← 返回工作台</Link><RedisMonitor /></div>} />
            <Route path="/storage" element={<div className="page"><Link className="back" to="/">← 返回工作台</Link><Storage /></div>} />
            <Route path="/schedule" element={<div className="page schedule-page"><Link className="back" to="/">← 返回工作台</Link><ScheduleMonitor /></div>} />
            {['datasources', 'metrics', 'security', 'flyway'].map(section => <Route key={section} path={'/' + section} element={<div className="page"><Link className="back" to="/">← 返回工作台</Link><Management section={section} /></div>} />)}
            <Route path="/:section" element={<div className="page"><Link className="back" to="/">← 返回工作台</Link><Snapshot /></div>} />
            <Route path="*" element={<Empty description="页面不存在" />} />
          </Routes>
        </Suspense>
      </main>
    </HashRouter>
  </ConfigProvider>;
}
createRoot(document.getElementById('root')!).render(<App />);
