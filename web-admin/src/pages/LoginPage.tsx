import { useState, type FormEvent } from 'react';
import { ApiError } from '../api';
import { useAuth } from '../auth';
import { Button, Field, StatusTag } from '../ui';

export function LoginPage() {
  const { state, loginWithPassword, loginWithToken } = useAuth();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [token, setToken] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<'password' | 'token' | null>(null);
  const notice = state.status === 'signed-out' ? state.notice : null;

  async function run(kind: 'password' | 'token', action: () => Promise<void>, fallback: string) {
    setBusy(kind);
    setError(null);
    try {
      await action();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : fallback);
      if (kind === 'password') setPassword('');
    } finally {
      setBusy(null);
    }
  }

  function submitPassword(event: FormEvent) {
    event.preventDefault();
    run('password', () => loginWithPassword(email, password), 'Không kết nối được máy chủ NoteCraft.');
  }

  function submitToken(event: FormEvent) {
    event.preventDefault();
    run('token', () => loginWithToken(token), 'Token không hợp lệ.');
  }

  return (
    <main className="login">
      <div className="login-card">
        <div className="brand brand-large">
          <span className="brand-mark" aria-hidden="true">
            N
          </span>
          <div>
            <strong>NoteCraft Admin</strong>
            <span className="muted small">Quản trị hệ thống ghi chú & AI</span>
          </div>
        </div>

        {(notice || error) && (
          <div className="error-box" role="alert">
            <StatusTag tone="critical">Không vào được</StatusTag>
            <span>{error ?? notice}</span>
          </div>
        )}

        <form className="login-form" onSubmit={submitPassword}>
          <Field label="Email quản trị viên">
            <input
              type="email"
              autoComplete="username"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              maxLength={320}
              required
              autoFocus
            />
          </Field>
          <Field label="Mật khẩu">
            <input
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              maxLength={200}
              required
            />
          </Field>
          <Button type="submit" variant="primary" busy={busy === 'password'} disabled={busy !== null}>
            Đăng nhập
          </Button>
        </form>

        <p className="muted small">
          Chưa có hoặc quên mật khẩu? Người quản lý máy chủ chạy <code>npm run admin -- password email@cua-ban</code>{' '}
          (hoặc <code>npm run admin -- create email@cua-ban</code> để tạo Admin mới) trong thư mục <code>server/</code>.
        </p>

        <details className="dev-login">
          <summary>Đăng nhập bằng token (dành cho nhà phát triển)</summary>
          <form onSubmit={submitToken}>
            <Field
              label="Refresh token"
              hint={
                <>
                  Tạo trên máy chủ: <code>npm run admin -- token email@cua-ban</code>. Không chia sẻ token này.
                </>
              }
            >
              <input
                type="password"
                autoComplete="off"
                value={token}
                onChange={(e) => setToken(e.target.value)}
                minLength={20}
                required
              />
            </Field>
            <Button type="submit" busy={busy === 'token'} disabled={busy !== null}>
              Đăng nhập bằng token
            </Button>
          </form>
        </details>
      </div>
    </main>
  );
}
