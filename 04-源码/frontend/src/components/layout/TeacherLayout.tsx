import { useState, type ReactNode } from 'react';
import { App as AntdApp, Avatar, Button, Drawer, Grid, Typography } from 'antd';
import {
  BookOutlined,
  DashboardOutlined,
  InboxOutlined,
  LineChartOutlined,
  LogoutOutlined,
  MenuOutlined,
  WarningOutlined,
} from '@ant-design/icons';
import { NavLink, Outlet, useNavigate } from 'react-router-dom';
import { authApi } from '@/api/auth.api';
import { useAuthStore } from '@/store/auth.store';
import { APP } from '@/constants/copy';

const { Text } = Typography;

interface NavItem {
  to: string;
  label: string;
  icon: ReactNode;
  badge?: number;
}

interface NavGroup {
  title: string;
  items: NavItem[];
}

const groups: NavGroup[] = [
  {
    title: '教学',
    items: [
      { to: '/t', label: '工作台', icon: <DashboardOutlined /> },
      { to: '/t/courses', label: '课程空间', icon: <BookOutlined /> },
    ],
  },
  {
    title: '复核',
    items: [
      { to: '/t/review-inbox', label: '待复核', icon: <InboxOutlined /> },
      { to: '/t/risks', label: '相似度看板', icon: <WarningOutlined /> },
    ],
  },
  {
    title: '分析',
    items: [{ to: '/t/analytics', label: '学情报表', icon: <LineChartOutlined /> }],
  },
];

export function TeacherLayout() {
  const { modal } = AntdApp.useApp();
  const user = useAuthStore((s) => s.user);
  const logout = useAuthStore((s) => s.logout);
  const nav = useNavigate();
  const screens = Grid.useBreakpoint();
  const isCompact = !screens.lg;
  const [drawerOpen, setDrawerOpen] = useState(false);
  const shellPadding = isCompact ? '16px' : 'clamp(16px, 2vw, 32px)';

  const confirmLogout = () => {
    modal.confirm({
      centered: true,
      title: '确认退出登录？',
      content: '退出后将返回登录页。',
      okText: '确认退出',
      cancelText: '继续使用',
      okButtonProps: { danger: true },
      onOk: async () => {
        try {
          await authApi.logout();
        } catch {
          // Local cleanup still proceeds if the network request fails.
        }
        logout();
        nav('/login', { replace: true });
      },
    });
  };

  const sidebarSections = (closeAfterNav: boolean) => (
    <div style={{ display: 'flex', flexDirection: 'column', minHeight: 0, height: '100%' }}>
      <div style={{ flex: 1, minHeight: 0, overflowY: 'auto', paddingRight: 2 }}>
        {groups.map((group) => (
          <div key={group.title} style={{ marginBottom: 16 }}>
            <div
              style={{
                fontSize: 11,
                color: 'var(--text-mute2)',
                textTransform: 'uppercase',
                letterSpacing: '0.5px',
                padding: '0 10px',
                marginBottom: 8,
                fontWeight: 600,
              }}
            >
              {group.title}
            </div>
            {group.items.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.to === '/t'}
                onClick={() => {
                  if (closeAfterNav) {
                    setDrawerOpen(false);
                  }
                }}
                style={({ isActive }) => ({
                  display: 'flex',
                  alignItems: 'center',
                  gap: 10,
                  padding: '9px 12px',
                  fontSize: 13.5,
                  borderRadius: 8,
                  marginBottom: 2,
                  fontWeight: 500,
                  color: isActive ? 'var(--primary)' : 'var(--text-muted)',
                  background: isActive ? 'var(--primary-soft)' : 'transparent',
                })}
              >
                {item.icon} {item.label}
                {item.badge ? (
                  <span
                    style={{
                      marginLeft: 'auto',
                      fontSize: 10.5,
                      background: '#DC2626',
                      color: 'white',
                      padding: '1px 7px',
                      borderRadius: 10,
                      fontWeight: 600,
                    }}
                  >
                    {item.badge}
                  </span>
                ) : null}
              </NavLink>
            ))}
          </div>
        ))}
      </div>

      <div
        style={{
          marginTop: 12,
          background: 'var(--bg)',
          borderRadius: 10,
          padding: 12,
          display: 'flex',
          gap: 10,
          alignItems: 'center',
          flexShrink: 0,
        }}
      >
        <Avatar style={{ background: 'linear-gradient(135deg, #60A5FA, #2563EB)' }}>
          {user?.name?.[0] || '师'}
        </Avatar>
        <div style={{ flex: 1, minWidth: 0 }}>
          <div style={{ fontSize: 13, fontWeight: 600, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
            {user?.name || '未登录'}
          </div>
          <Text type="secondary" style={{ fontSize: 11.5 }}>
            教师
          </Text>
        </div>
        <LogoutOutlined style={{ color: 'var(--text-muted)', cursor: 'pointer' }} onClick={confirmLogout} />
      </div>
    </div>
  );

  const brand = (
    <div
      style={{
        display: 'flex',
        alignItems: 'center',
        gap: 10,
        fontWeight: 600,
        minWidth: 0,
      }}
    >
      <LogoMark />
      <span style={{ whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>{APP.name} · 教师端</span>
    </div>
  );

  return (
    <div
      style={{
        display: 'grid',
        gridTemplateColumns: isCompact ? '1fr' : 'clamp(208px, 16vw, 232px) minmax(0, 1fr)',
        minHeight: 'var(--app-viewport-height)',
        background: 'var(--bg)',
      }}
    >
      {isCompact ? (
        <Drawer
          placement="left"
          width={304}
          open={drawerOpen}
          onClose={() => setDrawerOpen(false)}
          title={brand}
          styles={{
            header: {
              padding: '14px 16px',
              borderBottom: '1px solid var(--border-soft)',
            },
            body: {
              padding: 12,
            },
            content: {
              background: 'white',
            },
          }}
        >
          {sidebarSections(true)}
        </Drawer>
      ) : (
        <aside
          style={{
            background: 'white',
            borderRight: '1px solid var(--border-soft)',
            padding: '16px 12px',
            display: 'flex',
            flexDirection: 'column',
            position: 'sticky',
            top: 0,
            height: 'var(--app-viewport-height)',
            overflow: 'hidden',
          }}
        >
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: 10,
              padding: '0 10px',
              marginBottom: 20,
              fontWeight: 600,
              fontSize: 16,
              flexShrink: 0,
            }}
          >
            <LogoMark /> {APP.name} · 教师端
          </div>

          {sidebarSections(false)}
        </aside>
      )}

      <div style={{ display: 'flex', flexDirection: 'column', minWidth: 0 }}>
        <div
          style={{
            height: isCompact ? 56 : 48,
            borderBottom: '1px solid var(--border-soft)',
            background: 'white',
            display: 'flex',
            alignItems: 'center',
            justifyContent: isCompact ? 'space-between' : 'flex-end',
            padding: `0 ${shellPadding}`,
            gap: 14,
          }}
        >
          {isCompact ? brand : null}

          <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            {isCompact ? (
              <Button
                type="text"
                icon={<MenuOutlined />}
                onClick={() => setDrawerOpen(true)}
                aria-label="打开导航"
              />
            ) : null}
          </div>
        </div>

        <main
          style={{
            padding: isCompact ? '16px 16px 28px' : `24px ${shellPadding} 32px`,
            width: '100%',
            maxWidth: 'none',
            minWidth: 0,
          }}
        >
          <Outlet />
        </main>
      </div>
    </div>
  );
}

function LogoMark() {
  return (
    <div
      style={{
        width: 32,
        height: 32,
        borderRadius: 9,
        background: 'linear-gradient(135deg, var(--primary), var(--accent))',
        color: 'white',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        fontWeight: 700,
        fontSize: 14,
        flexShrink: 0,
      }}
    >
      迹
    </div>
  );
}
