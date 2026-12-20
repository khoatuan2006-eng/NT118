import { useEffect, useState } from 'react';
import { NavLink, Outlet } from 'react-router';
import { useAdmin, useAuth } from './auth';
import { Avatar, Segmented } from './ui';

const NAV = [
  { to: '/', label: 'Tổng quan', end: true },
  { to: '/users', label: 'Người dùng' },
  { to: '/spaces', label: 'Phòng nhóm' },
  { to: '/reports', label: 'Báo cáo vi phạm' },
  { to: '/storage', label: 'Dung lượng' },
  { to: '/ai', label: 'Giám sát AI' },
  { to: '/skills', label: '@Skill' },
  { to: '/audit', label: 'Nhật ký quản trị' },
];

type Theme = 'system' | 'light' | 'dark';
const THEME_KEY = 'notecraft-admin.theme';

function useTheme() {
  const [theme, setTheme] = useState<Theme>(() => (localStorage.getItem(THEME_KEY) as Theme) || 'system');
  useEffect(() => {
    const root = document.documentElement;
    if (theme === 'system') {
      delete root.dataset.theme;
      localStorage.removeItem(THEME_KEY);
    } else {
      root.dataset.theme = theme;
      localStorage.setItem(THEME_KEY, theme);
    }
  }, [theme]);
  return [theme, setTheme] as const;
}

export function Layout() {
  const admin = useAdmin();
  const { logout } = useAuth();
  const [theme, setTheme] = useTheme();
  const name = admin.displayName || admin.email;

  return (
    <div className="shell">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-mark" aria-hidden="true">
            N
          </span>
          <strong>NoteCraft Admin</strong>
        </div>
        <nav aria-label="Chức năng quản trị">
          {NAV.map((item) => (
            <NavLink key={item.to} to={item.to} end={item.end} className={({ isActive }) => (isActive ? 'active' : '')}>
              {item.label}
            </NavLink>
          ))}
        </nav>
        <div className="sidebar-foot">
          <Segmented<Theme>
            label="Giao diện"
            value={theme}
            onChange={setTheme}
            options={[
              { value: 'system', label: 'Tự động' },
              { value: 'light', label: 'Sáng' },
              { value: 'dark', label: 'Tối' },
            ]}
          />
          <div className="me">
            <Avatar name={name} />
            <div className="me-text">
              <span className="me-name">{name}</span>
              <span className="muted small">{admin.email}</span>
            </div>
          </div>
          <button type="button" className="btn btn-ghost" onClick={() => logout()}>
            Đăng xuất
          </button>
        </div>
      </aside>
      <main className="content">
        <Outlet />
      </main>
    </div>
  );
}
