import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { HashRouter, Navigate, Route, Routes } from 'react-router';
import { AuthProvider, useAuth } from './auth';
import { Layout } from './Layout';
import { Loading, ToastProvider } from './ui';
import { LoginPage } from './pages/LoginPage';
import { DashboardPage } from './pages/DashboardPage';
import { UsersPage } from './pages/UsersPage';
import { UserDetailPage } from './pages/UserDetailPage';
import { SpacesPage } from './pages/SpacesPage';
import { SpaceDetailPage } from './pages/SpaceDetailPage';
import { ReportsPage } from './pages/ReportsPage';
import { StoragePage } from './pages/StoragePage';
import { AiPage } from './pages/AiPage';
import { SkillsPage } from './pages/SkillsPage';
import { AuditPage } from './pages/AuditPage';
import './styles.css';

// Áp giao diện đã chọn trước khi vẽ để không nháy màu.
const savedTheme = localStorage.getItem('notecraft-admin.theme');
if (savedTheme === 'light' || savedTheme === 'dark') document.documentElement.dataset.theme = savedTheme;

function Root() {
  const { state } = useAuth();
  if (state.status === 'loading') return <Loading label="Đang kiểm tra phiên đăng nhập…" />;
  if (state.status === 'signed-out') return <LoginPage />;
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<DashboardPage />} />
        <Route path="users" element={<UsersPage />} />
        <Route path="users/:uid" element={<UserDetailPage />} />
        <Route path="spaces" element={<SpacesPage />} />
        <Route path="spaces/:spaceId" element={<SpaceDetailPage />} />
        <Route path="reports" element={<ReportsPage />} />
        <Route path="storage" element={<StoragePage />} />
        <Route path="ai" element={<AiPage />} />
        <Route path="skills" element={<SkillsPage />} />
        <Route path="audit" element={<AuditPage />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Route>
    </Routes>
  );
}

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <HashRouter>
      <ToastProvider>
        <AuthProvider>
          <Root />
        </AuthProvider>
      </ToastProvider>
    </HashRouter>
  </StrictMode>,
);
