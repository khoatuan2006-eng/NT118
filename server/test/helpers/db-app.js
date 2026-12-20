const { randomUUID } = require('node:crypto');
const { createPool } = require('../../src/config/db');
const { runMigrations } = require('../../scripts/migrate');
const { createTokenService } = require('../../src/auth/tokens');
const { ApiError } = require('../../src/errors');
const { startTestServer } = require('./server');

/**
 * App thật trên PostgreSQL thử với các tài khoản giả: đăng nhập bằng idToken = "token-<tên>-<run>".
 * options có thể là hàm nhận people (vd. để đặt adminEmails theo email vừa sinh).
 * Trả { call, login, people, pool, base }. Hết test thì xóa các tài khoản (CASCADE dữ liệu của họ).
 */
async function setupDbApp(t, names, options = {}) {
  const dbUrl = process.env.DATABASE_URL;
  await runMigrations(dbUrl);
  const pool = createPool(dbUrl);
  const run = randomUUID();
  const people = Object.fromEntries(
    names.map((n) => [
      n,
      { uid: `google:${n}-${run}`, email: `${n}-${run}@uit.edu.vn`, displayName: `Người ${n.toUpperCase()}` },
    ]),
  );
  // Xóa từng tài khoản một: xóa nhiều tài khoản liên quan nhau trong MỘT câu lệnh có thể vấp kiểm tra
  // khóa ngoại (vd. báo cáo vừa bị SET NULL người gửi/người duyệt, vừa bị CASCADE theo phòng).
  t.after(async () => {
    for (const { uid } of Object.values(people)) {
      await pool
        .query('DELETE FROM users WHERE uid = $1', [uid])
        .catch((err) => console.error('[test] Không xóa được', uid, err.message));
    }
    await pool.end().catch(() => {});
  });

  const tokens = createTokenService({ secret: 'integration-secret-'.padEnd(40, 'x') });
  const extra = typeof options === 'function' ? options(people) : options;
  const base = await startTestServer(t, {
    pgPool: pool,
    tokens,
    verifyGoogle: async (idToken) => {
      const who = Object.entries(people).find(([n]) => idToken === `token-${n}-${run}`);
      if (!who) throw new ApiError(401, 'INVALID_GOOGLE_TOKEN', 'sai');
      return { ...who[1], provider: 'google', photoUrl: null, emailVerified: true };
    },
    ...extra,
  });

  async function call(path, { token, body, method = body ? 'POST' : 'GET', headers = {} } = {}) {
    const binary = Buffer.isBuffer(body);
    const res = await fetch(base + path, {
      method,
      headers: {
        ...(body && !binary && { 'Content-Type': 'application/json' }),
        ...(binary && { 'Content-Type': 'image/jpeg' }),
        ...(token && { Authorization: 'Bearer ' + token }),
        ...headers,
      },
      body: binary ? body : body && JSON.stringify(body),
    });
    const buffer = Buffer.from(await res.arrayBuffer());
    let data = null;
    if ((res.headers.get('content-type') || '').includes('json')) data = JSON.parse(buffer.toString('utf8'));
    return { status: res.status, data, headers: res.headers, bytes: buffer };
  }

  /** Đăng nhập, trả nguyên phản hồi { accessToken, refreshToken, user, ... }. */
  async function login(name) {
    const res = await call('/api/v1/auth/google', { body: { idToken: `token-${name}-${run}` } });
    return res.status === 200 ? res.data : res;
  }

  return { call, login, people, pool, base, run };
}

const JPEG = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0xff, 0xd9]);

/** Chờ điều kiện (vd. nhật ký AI ghi kiểu bắn-rồi-quên) tối đa ~2 giây. */
async function eventually(check, { tries = 40, delayMs = 50 } = {}) {
  for (let i = 0; ; i++) {
    const value = await check();
    if (value || i >= tries) return value;
    await new Promise((resolve) => setTimeout(resolve, delayMs));
  }
}

module.exports = { setupDbApp, JPEG, eventually };
