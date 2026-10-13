import { useEffect, useRef, useState } from 'react';
import { App as AntdApp, Drawer, Input, Modal, type InputRef } from 'antd';
import {
  ArrowRightOutlined,
  BookOutlined,
  HomeOutlined,
  LogoutOutlined,
  MenuOutlined,
  SearchOutlined,
} from '@ant-design/icons';
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { authApi } from '@/api/auth.api';
import { useAuthStore } from '@/store/auth.store';
import { BrandMark } from '@/components/brand/BrandMark';
import './student-layout.css';

export function StudentLayout() {
  const { modal } = AntdApp.useApp();
  const user = useAuthStore((s) => s.user);
  const logout = useAuthStore((s) => s.logout);
  const nav = useNavigate();
  const location = useLocation();
  const [menuOpen, setMenuOpen] = useState(false);
  const [commandOpen, setCommandOpen] = useState(false);
  const [search, setSearch] = useState('');
  const searchRef = useRef<InputRef>(null);
  const home = '/s';
  const name = user?.name || '同学';
  const isWriting = location.pathname.startsWith('/s/writing/');
  const sectionTitle = location.pathname.includes('/courses') ? '课程空间' : isWriting ? '写作空间' : '工作台';
  const navItems = [
    { to: home, label: '工作台', en: 'WORKSPACE', icon: <HomeOutlined /> },
    { to: '/s/courses', label: '课程空间', en: 'COURSES', icon: <BookOutlined /> },
  ];
  const destinations = navItems;
  const matches = destinations.filter((item) => `${item.label} ${item.en}`.toLowerCase().includes(search.trim().toLowerCase()));

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault();
        setSearch('');
        setCommandOpen((value) => !value);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);

  const confirmLogout = () => {
    modal.confirm({
      centered: true,
      title: '确认退出登录？',
      content: '退出后将返回登录页；本地已自动保存的内容不会因为退出而被直接清空。',
      okText: '确认退出', cancelText: '继续使用', okButtonProps: { danger: true },
      onOk: async () => {
        try { await authApi.logout(); } catch { /* Always clear the local session, including when offline. */ }
        logout();
        nav('/login', { replace: true });
      },
    });
  };

  const navigation = (inDrawer = false) => (
    <div className={`jx-student-nav${inDrawer ? ' jx-student-nav--drawer' : ''}`}>
      <Link to={home} className="jx-student-nav__brand" onClick={() => setMenuOpen(false)} aria-label="迹学工作台"><BrandMark inverse /></Link>
      <div className="jx-student-nav__section">我的空间 <span>/ 01</span></div>
      <nav aria-label="学生导航">
        {navItems.map((item) => (
          <NavLink key={item.to} to={item.to} end={item.to === home}
            onClick={() => setMenuOpen(false)} title={item.label} aria-label={item.label}
            className={({ isActive }) => `jx-student-nav__link${isActive ? ' is-active' : ''}`}>
            {item.icon}<span>{item.label}</span><ArrowRightOutlined className="jx-student-nav__arrow" />
          </NavLink>
        ))}
      </nav>
      <div className="jx-student-nav__manifesto" aria-hidden="true">
        <svg viewBox="0 0 148 100" fill="none"><path d="M8 78C18 2 67 5 56 53C43 109 118 92 136 16M8 82H136M102 16H138V52" stroke="currentColor" strokeWidth="1" /><circle cx="56" cy="53" r="4" fill="currentColor" /></svg>
        <p>每一步思考，<br />都有迹可循。</p><span>THINK. WRITE. TRACE.</span>
      </div>
      <div className="jx-student-nav__profile">
        <span className="jx-student-nav__avatar">{name.slice(0, 1)}</span>
        <div className="jx-student-nav__identity"><strong>{name}</strong><span>学生</span></div>
        <button type="button" onClick={confirmLogout} aria-label="退出登录" title="退出登录"><LogoutOutlined /></button>
      </div>
    </div>
  );

  return (
    <div className={`jx-student-shell${isWriting ? ' jx-student-shell--writing' : ''}`}>
      <a href="#student-content" className="jx-skip-link">跳到主要内容</a>
      <aside className="jx-student-sidebar">{navigation()}</aside>
      <div className="jx-student-shell__body">
        <header className="jx-student-header">
          <div className="jx-student-header__location">
            <button type="button" className="jx-student-header__menu" onClick={() => setMenuOpen(true)} aria-label="打开导航"><MenuOutlined /></button>
            <span>我的空间</span><span className="jx-student-header__slash">/</span><strong>{sectionTitle}</strong>
          </div>
          <button type="button" className="jx-command-trigger" onClick={() => { setSearch(''); setCommandOpen(true); }}><SearchOutlined /><span>快速前往</span><kbd>⌘ K</kbd></button>
        </header>
        <main id="student-content" tabIndex={-1} className="jx-student-content"><Outlet /></main>
        {!isWriting && <footer className="jx-student-footer"><span>迹学 · 让成长有迹可循</span><span>THINK. WRITE. TRACE.</span></footer>}
      </div>
      <Drawer title="我的空间" placement="left" width={256} open={menuOpen} onClose={() => setMenuOpen(false)} className="jx-student-drawer" styles={{ body: { padding: 0, background: '#101815' } }}>{navigation(true)}</Drawer>
      <Modal title="快速前往" open={commandOpen} onCancel={() => setCommandOpen(false)} footer={null} centered width={480}
        afterOpenChange={(open) => { if (open) searchRef.current?.focus(); }}>
        <Input ref={searchRef} prefix={<SearchOutlined />} placeholder="搜索页面…" aria-label="搜索页面" value={search} onChange={(e) => setSearch(e.target.value)} onPressEnter={() => { if (matches[0]) { nav(matches[0].to); setCommandOpen(false); } }} />
        <div className="jx-command-results">
          {matches.map((item) => <Link key={item.to} to={item.to} onClick={() => setCommandOpen(false)}>{item.icon}<span>{item.label}</span><ArrowRightOutlined /></Link>)}
          {!matches.length && <p role="status">没有匹配的页面，试试“工作台”。</p>}
        </div>
        <p className="jx-command-hint">Enter 打开首项 · Esc 关闭</p>
      </Modal>
    </div>
  );
}
