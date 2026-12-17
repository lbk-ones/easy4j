/// <reference types="vite/client" />

import { ArrowLeftOutlined, BarChartOutlined, CloudServerOutlined, DashboardOutlined, MenuOutlined,
  ReloadOutlined } from '@ant-design/icons';
import { Breadcrumb, Button, ConfigProvider, Drawer, Layout, Menu, Skeleton } from 'antd';
import type { MenuProps } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import 'dayjs/locale/zh-cn';
import { lazy, Suspense, useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { HashRouter, Link, Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom';
import 'uno.css';
import easy4jLogo from '../../../../img/easy4j.svg?inline';
import { clock, decodeSnapshot, DEFAULT_POLL, display, useMonitorQuery, type MonitorContext, type Snapshot } from './data';
import './style.less';

const Overview = lazy(() => import('./Overview'));
const Trends = lazy(() => import('./Trends'));
const Instances = lazy(() => import('./Instances'));

const pages = {
  '/overview': { group: '监控分析', label: '监控总览' },
  '/trends': { group: '监控分析', label: '调用趋势' },
  '/instances': { group: '服务资源', label: '实例列表' },
} as const;
const consoleHome = '../index.html';
const standalone = window.location.pathname.endsWith('/e4j/rpc-monitor/tools/rpc-monitor.html');
const menu: MenuProps['items'] = [
  { type: 'group', label: '监控分析', key: 'analytics', children: [
    { key: '/overview', icon: <DashboardOutlined />, label: <Link to="/overview">监控总览</Link> },
    { key: '/trends', icon: <BarChartOutlined />, label: <Link to="/trends">调用趋势</Link> },
  ] },
  { type: 'group', label: '服务资源', key: 'resources', children: [
    { key: '/instances', icon: <CloudServerOutlined />, label: <Link to="/instances">实例列表</Link> },
  ] },
];

/**
 * 从服务端采集间隔推导页面刷新节奏，首次读取或配置缺失时使用默认值。
 *
 * @param snapshot 最近成功读取的快照，可为空
 * @returns 查询轮询间隔，单位毫秒
 */
function pollingInterval(snapshot?: Snapshot) {
  return snapshot?.intervalMillis && snapshot.intervalMillis >= 1000 ? snapshot.intervalMillis : DEFAULT_POLL;
}

/**
 * 展示桌面侧栏和移动抽屉共用的监控导航。
 *
 * @param props 当前路由和移动端可选的收起回调
 * @returns 含分组菜单及控制台返回入口的导航
 */
function Navigation({ path, onNavigate }: { path: string; onNavigate?: () => void }) {
  return <nav className="monitor-nav" aria-label="RPC 监控导航">
    <Link to="/overview" className="monitor-brand" onClick={onNavigate}>
      <img className="brand-icon" src={easy4jLogo} alt="" />
      <span><strong>微服务 RPC 监控</strong><small>Easy4j</small></span>
    </Link>
    <Menu mode="inline" items={menu} selectedKeys={[path]} onClick={onNavigate} />
    {!standalone && <a className="console-link" href={consoleHome}><ArrowLeftOutlined /> 返回运维工作台</a>}
  </nav>;
}

/**
 * 为各页面提供统一的认证同源数据、自动刷新和响应式后台框架。
 *
 * @returns 包含导航、页头和当前路由内容的监控后台
 */
function MonitorLayout() {
  const [mobileOpen, setMobileOpen] = useState(false);
  const [revision, setRevision] = useState(0);
  const { pathname } = useLocation();
  const page = pages[pathname as keyof typeof pages] ?? pages['/overview'];
  const snapshot = useMonitorQuery('instances', decodeSnapshot, pollingInterval, revision);
  const interval = pollingInterval(snapshot.data);
  const context: MonitorContext = { snapshot, interval, revision };

  useEffect(() => { window.scrollTo(0, 0); }, [pathname]);

  return <Layout className="monitor-layout">
    <Layout.Sider width={228} className="monitor-sider">
      <Navigation path={pathname} />
    </Layout.Sider>
    <Drawer open={mobileOpen} onClose={() => setMobileOpen(false)} className="mobile-navigation"
      placement="left" size={250} title="监控导航" styles={{ body: { padding: 0 } }}>
      <Navigation path={pathname} onNavigate={() => setMobileOpen(false)} />
    </Drawer>
    <Layout className="monitor-workspace">
      <Layout.Header className="monitor-header">
        <div className="header-location">
          <Button className="mobile-menu" aria-label="打开监控导航" type="text" icon={<MenuOutlined />}
            onClick={() => setMobileOpen(true)} />
          <Breadcrumb items={[{ title: page.group }, { title: page.label }]} />
        </div>
        <div className="header-actions">
          <span className="collection-state" aria-live="polite" title={snapshot.error || undefined}>
            <span className={`status-dot ${snapshot.error ? 'stale' : snapshot.data ? 'normal' : 'unknown'}`} />
            <span>{snapshot.error ? '快照读取失败' : snapshot.data
              ? `${display(interval / 1000)} 秒采集 · ${clock.format(snapshot.data.observedAt)} 更新` : '读取采集状态'}</span>
          </span>
          <Button icon={<ReloadOutlined />} onClick={() => setRevision(value => value + 1)}>刷新</Button>
        </div>
      </Layout.Header>
      <Layout.Content className="monitor-content">
        <Suspense fallback={<div className="monitor-page"><Skeleton active /></div>}>
          <Outlet context={context} />
        </Suspense>
      </Layout.Content>
    </Layout>
  </Layout>;
}

/**
 * 装配组件主题与哈希路由，兼容独立标签页、嵌入式部署和 Servlet 上下文路径。
 *
 * @returns 监控前端根组件
 */
function App() {
  return <ConfigProvider locale={zhCN} theme={{
    token: {
      colorPrimary: '#722ed1', colorText: '#25222b', colorTextSecondary: '#61576d',
      colorBgLayout: '#f7f4fb', colorBorder: '#e2dbea', borderRadius: 9,
      fontFamily: '"Microsoft YaHei UI", "PingFang SC", system-ui, sans-serif',
    },
    components: {
      Layout: { siderBg: '#fff', headerBg: '#fff' },
      Menu: { itemSelectedBg: '#f3e8fd', itemSelectedColor: '#6825be', itemHoverBg: '#f8f2fc',
        itemColor: '#4e445a', groupTitleColor: '#6f627c', itemBorderRadius: 8, itemHeight: 42 },
      Table: { headerBg: '#faf7fd' },
      Segmented: { trackBg: '#f3edf8', itemSelectedColor: '#6825be' },
    },
  }}>
    <link rel="icon" type="image/svg+xml" href={easy4jLogo} />
    <HashRouter>
      <Routes>
        <Route element={<MonitorLayout />}>
          <Route index element={<Navigate replace to="/overview" />} />
          <Route path="overview" element={<Overview />} />
          <Route path="trends" element={<Trends />} />
          <Route path="instances" element={<Instances />} />
          <Route path="*" element={<Navigate replace to="/overview" />} />
        </Route>
      </Routes>
    </HashRouter>
  </ConfigProvider>;
}

createRoot(document.getElementById('root')!).render(<App />);
