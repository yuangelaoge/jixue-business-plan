import { App as AntdApp, Avatar, Badge, Typography } from 'antd';
import {
  BookOutlined,
  DashboardOutlined,
  LogoutOutlined,
  SettingOutlined,
  TeamOutlined,
} from '@ant-design/icons';
import { NavLink, Outlet, useNavigate } from 'react-router-dom';
import { authApi } from '@/api/auth.api';
import { useAuthStore } from '@/store/auth.store';
import { APP } from '@/constants/copy';

const { Text } = Typography;

const navItems = [
  { to: '/a', label: '总览', icon: <DashboardOutlined /> },
  { to: '/a/users', label: '用户管理', icon: <TeamOutlined /> },
  { to: '/a/courses', label: '课程管理', icon: <BookOutlined /> },
];

export function AdminLayout() {
  const { modal } = AntdApp.useApp();
  const user = useAuthStore((s) => s.user);
  const logout = useAuthStore((s) => s.logout);
  const nav = useNavigate();
  const shellPadding = 'clamp(16px, 2vw, 32px)';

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

  return (
    <div
      style={{
        display: 'grid',
        gridTemplateColumns: 'clamp(216px, 16vw, 240px) minmax(0, 1fr)',
        minHeight: 'var(--app-viewport-height)',
        background: '#F8FAFC',
      }}
    >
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
          <LogoMark /> {APP.name} · 管理端
        </div>

        <div style={{ flex: 1, minHeight: 0, overflowY: 'auto', paddingRight: 2 }}>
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
            工作区
          </div>
          {navItems.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              end={item.to === '/a'}
              style={({ isActive }) => ({
                display: 'flex',
                alignItems: 'center',
                gap: 10,
                padding: '9px 12px',
                fontSize: 13.5,
                borderRadius: 8,
                marginBottom: 2,
                fontWeight: 500,
                color: isActive ? '#0F766E' : 'var(--text-muted)',
                background: isActive ? '#ECFEFF' : 'transparent',
              })}
            >
              {item.icon} {item.label}
            </NavLink>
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
          <Avatar style={{ background: 'linear-gradient(135deg, #14B8A6, #0F766E)' }}>
            {user?.name?.[0] || '管'}
          </Avatar>
          <div style={{ flex: 1, minWidth: 0 }}>
            <div style={{ fontSize: 13, fontWeight: 600, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
              {user?.name || '未登录'}
            </div>
            <Text type="secondary" style={{ fontSize: 11.5 }}>管理员</Text>
          </div>
          <LogoutOutlined style={{ color: 'var(--text-muted)', cursor: 'pointer' }} onClick={confirmLogout} />
        </div>
      </aside>

      <div style={{ display: 'flex', flexDirection: 'column', minWidth: 0 }}>
        <div
          style={{
            height: 48,
            borderBottom: '1px solid var(--border-soft)',
            background: 'white',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'flex-end',
            padding: `0 ${shellPadding}`,
            gap: 14,
          }}
        >
          <Badge dot>
            <Text style={{ color: 'var(--text-muted)' }}>
              <SettingOutlined />
            </Text>
          </Badge>
        </div>
        <main style={{ padding: `24px ${shellPadding} 32px`, width: '100%', maxWidth: 'none', minWidth: 0 }}>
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
        background: 'linear-gradient(135deg, #14B8A6, #0F766E)',
        color: 'white',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        fontWeight: 700,
        fontSize: 14,
      }}
    >
      管
    </div>
  );
}
