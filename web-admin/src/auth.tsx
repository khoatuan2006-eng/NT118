import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import {
  api,
  ApiError,
  hasStoredSession,
  onSignedOut,
  signInWithPassword,
  signInWithRefreshToken,
  signOut as apiSignOut,
} from './api';
import { setTimeZone } from './format';
import type { AdminMe } from './types';

type AuthState =
  | { status: 'loading' }
  | { status: 'signed-out'; notice: string | null }
  | { status: 'signed-in'; admin: AdminMe };

type AuthContextValue = {
  state: AuthState;
  loginWithPassword: (email: string, password: string) => Promise<void>;
  loginWithToken: (refreshToken: string) => Promise<void>;
  logout: () => Promise<void>;
};

const AuthContext = createContext<AuthContextValue | null>(null);

const NOTICES: Record<string, string> = {
  ADMIN_ONLY: 'Tài khoản này không có quyền quản trị NoteCraft.',
  ACCOUNT_LOCKED: 'Tài khoản đã bị khóa.',
  REFRESH_REUSED: 'Phiên đăng nhập bị dùng lại ở nơi khác nên đã bị thu hồi. Hãy đăng nhập lại.',
};

const noticeOf = (err: unknown) =>
  err instanceof ApiError ? (NOTICES[err.code] ?? err.message) : 'Không kết nối được máy chủ NoteCraft.';

export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>(() =>
    hasStoredSession() ? { status: 'loading' } : { status: 'signed-out', notice: null },
  );

  const loadMe = useCallback(async () => {
    const admin = await api<AdminMe>('/api/v1/admin/me');
    setTimeZone(admin.timezone);
    setState({ status: 'signed-in', admin });
  }, []);

  useEffect(() => {
    const off = onSignedOut((reason) =>
      setState({ status: 'signed-out', notice: reason ? noticeOf(reason) : null }),
    );
    if (hasStoredSession()) {
      loadMe().catch((err) => {
        // Mất mạng/máy chủ lỗi: giữ refresh token, chỉ báo lỗi để người dùng thử lại.
        setState({ status: 'signed-out', notice: noticeOf(err) });
      });
    }
    return () => {
      off();
    };
  }, [loadMe]);

  const value = useMemo<AuthContextValue>(
    () => ({
      state,
      async loginWithPassword(email, password) {
        await signInWithPassword(email, password);
        await loadMe();
      },
      async loginWithToken(refreshToken) {
        await signInWithRefreshToken(refreshToken);
        await loadMe();
      },
      async logout() {
        await apiSignOut();
      },
    }),
    [state, loadMe],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth phải nằm trong AuthProvider');
  return ctx;
}

export function useAdmin(): AdminMe {
  const { state } = useAuth();
  if (state.status !== 'signed-in') throw new Error('Chưa đăng nhập');
  return state.admin;
}
