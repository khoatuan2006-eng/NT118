/**
 * Gọi API NoteCraft cho Web Admin.
 *
 * - Access token (JWT 15 phút) chỉ nằm trong bộ nhớ của tab.
 * - Refresh token (30 ngày, xoay vòng mỗi lần dùng) nằm trong localStorage để mở lại trang không phải đăng nhập.
 *   Máy chủ thu hồi MỌI phiên nếu một refresh token cũ bị dùng lại, nên việc làm mới được xếp hàng giữa các tab
 *   bằng Web Locks và luôn đọc token mới nhất ngay trong khóa.
 */

const API_BASE = String(import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/+$/, '');
const REFRESH_KEY = 'notecraft-admin.refresh';
const LOCK_NAME = 'notecraft-admin-refresh';

export class ApiError extends Error {
  status: number;
  code: string;
  requestId?: string;
  extra: Record<string, unknown>;

  constructor(status: number, code: string, message: string, extra: Record<string, unknown> = {}) {
    super(message);
    this.status = status;
    this.code = code;
    this.requestId = typeof extra.requestId === 'string' ? extra.requestId : undefined;
    this.extra = extra;
  }
}

type SessionTokens = { accessToken: string; accessExpiresAt: number; refreshToken: string };
type SignOutListener = (reason: ApiError | null) => void;

let accessToken: string | null = null;
let accessExpiresAt = 0;
let refreshing: Promise<void> | null = null;
const listeners = new Set<SignOutListener>();

export const apiUrl = (path: string) => API_BASE + path;
export const hasStoredSession = () => Boolean(localStorage.getItem(REFRESH_KEY));

export function onSignedOut(listener: SignOutListener) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

function signOutLocally(reason: ApiError | null) {
  accessToken = null;
  accessExpiresAt = 0;
  localStorage.removeItem(REFRESH_KEY);
  for (const listener of listeners) listener(reason);
}

export function storeSession(tokens: SessionTokens) {
  accessToken = tokens.accessToken;
  accessExpiresAt = tokens.accessExpiresAt;
  localStorage.setItem(REFRESH_KEY, tokens.refreshToken);
}

async function parseError(res: Response): Promise<ApiError> {
  const body = (await res.json().catch(() => null)) as Record<string, unknown> | null;
  const code = typeof body?.code === 'string' ? body.code : `HTTP_${res.status}`;
  const message =
    (typeof body?.detail === 'string' && body.detail) ||
    (typeof body?.error === 'string' && body.error) ||
    `Máy chủ trả lỗi ${res.status}.`;
  return new ApiError(res.status, code, message, body ?? {});
}

/** Đổi refresh token lấy access token mới (một yêu cầu một lúc cho mọi tab). */
function refreshAccess(): Promise<void> {
  const run = async () => {
    const current = localStorage.getItem(REFRESH_KEY);
    if (!current) throw new ApiError(401, 'AUTH_REQUIRED', 'Vui lòng đăng nhập.');
    const res = await fetch(apiUrl('/api/v1/auth/refresh'), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken: current }),
    });
    if (!res.ok) {
      const err = await parseError(res);
      // Lỗi mạng/máy chủ (5xx, 429) thì giữ phiên để thử lại sau; còn lại là phiên đã hết.
      if (res.status === 401 || res.status === 403) {
        if (localStorage.getItem(REFRESH_KEY) === current) signOutLocally(err);
      }
      throw err;
    }
    const data = (await res.json()) as SessionTokens;
    storeSession(data);
  };
  refreshing ??= (navigator.locks ? navigator.locks.request(LOCK_NAME, run) : run()).finally(() => {
    refreshing = null;
  });
  return refreshing;
}

type Query = Record<string, string | number | boolean | null | undefined>;
type RequestOptions = { method?: string; body?: unknown; query?: Query; signal?: AbortSignal };

function withQuery(path: string, query?: Query) {
  if (!query) return path;
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== null && value !== '') params.set(key, String(value));
  }
  const text = params.toString();
  return text ? `${path}${path.includes('?') ? '&' : '?'}${text}` : path;
}

async function send(path: string, options: RequestOptions, retried = false): Promise<Response> {
  if (!accessToken || Date.now() > accessExpiresAt - 30_000) await refreshAccess();
  const res = await fetch(apiUrl(withQuery(path, options.query)), {
    method: options.method ?? (options.body === undefined ? 'GET' : 'POST'),
    headers: {
      Authorization: `Bearer ${accessToken}`,
      ...(options.body !== undefined && { 'Content-Type': 'application/json' }),
    },
    body: options.body === undefined ? undefined : JSON.stringify(options.body),
    signal: options.signal,
  });
  if (res.ok) return res;
  const err = await parseError(res);
  if (res.status === 401 && !retried) {
    accessToken = null;
    return send(path, options, true);
  }
  if (err.code === 'ACCOUNT_LOCKED' || err.code === 'ADMIN_ONLY' || res.status === 401) signOutLocally(err);
  throw err;
}

/** Gọi API trả JSON (204 trả undefined). */
export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const res = await send(path, options);
  if (res.status === 204) return undefined as T;
  return (await res.json()) as T;
}

/** Tải ảnh cần đăng nhập (thẻ bị báo cáo) thành blob URL để gắn vào <img>. */
export async function apiBlobUrl(path: string, signal?: AbortSignal): Promise<string> {
  const res = await send(path, { signal });
  return URL.createObjectURL(await res.blob());
}

/** Đăng nhập Web Admin bằng email + mật khẩu (đặt bằng "npm run admin -- password <email>"). */
export async function signInWithPassword(email: string, password: string) {
  const res = await fetch(apiUrl('/api/v1/auth/admin-login'), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email: email.trim(), password, deviceName: 'Web Admin' }),
  });
  if (!res.ok) throw await parseError(res);
  storeSession((await res.json()) as SessionTokens);
}

/** Đăng nhập bằng refresh token tạo từ "npm run admin -- token <email>" (chỉ khi phát triển). */
export async function signInWithRefreshToken(refreshToken: string) {
  localStorage.setItem(REFRESH_KEY, refreshToken.trim());
  accessToken = null;
  await refreshAccess();
}

export async function signOut() {
  if (accessToken) {
    await fetch(apiUrl('/api/v1/auth/logout'), {
      method: 'POST',
      headers: { Authorization: `Bearer ${accessToken}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ allDevices: false }),
    }).catch(() => {});
  }
  signOutLocally(null);
}

// Đổi tab khác vừa đăng xuất: tab này cũng đăng xuất.
window.addEventListener('storage', (event) => {
  if (event.key === REFRESH_KEY && event.newValue === null && accessToken) signOutLocally(null);
});
