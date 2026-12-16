const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { createApp } = require('../src/app');
const { createGemini } = require('../src/gemini');
const { createPool } = require('../src/config/db');
const { runMigrations } = require('../scripts/migrate');

async function startTestServer(t, options = {}) {
  const app = createApp(createGemini({ apiKey: '' }), options);
  const server = await new Promise((resolve) => {
    const s = app.listen(0, '127.0.0.1', () => resolve(s));
  });
  t.after(async () => {
    server.closeAllConnections?.();
    await new Promise((resolve) => server.close(resolve));
  });
  const { port } = server.address();
  return `http://127.0.0.1:${port}`;
}

test('GET /health và phân quyền /api/v1/auth/* (Unit)', async (t) => {
  let revokedUid = null;
  const mockVerify = async (token) => {
    if (token === 'valid-token') {
      return { uid: 'uid_unit_1', email: 'sv@uit.edu.vn', name: 'Nguyen Van A' };
    }
    const err = new Error('expired');
    err.code = 'auth/id-token-expired';
    throw err;
  };

  const baseUrl = await startTestServer(t, {
    verify: mockVerify,
    revokeRefreshTokens: async (uid) => {
      revokedUid = uid;
    },
  });

  // 1. /health công khai
  const healthRes = await fetch(`${baseUrl}/health`);
  assert.equal(healthRes.status, 200);
  const health = await healthRes.json();
  assert.equal(health.ok, true);
  assert.equal(health.name, 'NoteCraft');

  // 2. Thiếu token -> 401 kèm chuẩn RFC 9457 + tương thích ngược
  const noAuth = await fetch(`${baseUrl}/api/v1/users/me`);
  assert.equal(noAuth.status, 401);
  const noAuthBody = await noAuth.json();
  assert.equal(noAuthBody.code, 'AUTH_REQUIRED');
  assert.equal(noAuthBody.status, 401);
  assert.ok(noAuthBody.type.includes('/problems/auth-required'));

  // 3. Token hết hạn -> 401
  const expired = await fetch(`${baseUrl}/api/v1/users/me`, {
    headers: { Authorization: 'Bearer bad-token' },
  });
  assert.equal(expired.status, 401);
  assert.equal((await expired.json()).code, 'INVALID_TOKEN');

  // 4. POST /api/v1/auth/logout gọi revokeRefreshTokens và trả 204
  const logout = await fetch(`${baseUrl}/api/v1/auth/logout`, {
    method: 'POST',
    headers: {
      Authorization: 'Bearer valid-token',
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({ revokeAllSessions: true }),
  });
  assert.equal(logout.status, 204);
  assert.equal(revokedUid, 'uid_unit_1');
});

const DB_URL = process.env.DATABASE_URL;

test(
  'POST /api/v1/auth/session và GET /api/v1/users/me với PostgreSQL thật',
  { skip: !DB_URL },
  async (t) => {
    await runMigrations(DB_URL);
    const pool = createPool(DB_URL);
    const uid = 'auth_test_' + randomUUID();

    // LIFO: pool.end() đăng ký trước sẽ chạy SAU khi xóa user test
    t.after(async () => {
      await pool.end().catch(() => {});
    });
    t.after(async () => {
      await pool.query('DELETE FROM users WHERE uid = $1', [uid]).catch(() => {});
    });

    const baseUrl = await startTestServer(t, {
      pgPool: pool,
      verify: async (token) => {
        assert.equal(token, 'real-user-token');
        return { uid, email: 'test@uit.edu.vn', name: 'Test User', picture: 'https://example.com/a.png' };
      },
    });

    // 1. /health kiểm tra DB thật
    const health = await (await fetch(`${baseUrl}/health`)).json();
    assert.equal(health.ok, true);
    assert.equal(health.db, true);

    // 2. Chưa gọi /auth/session -> /users/me trả 404
    const beforeSession = await fetch(`${baseUrl}/api/v1/users/me`, {
      headers: { Authorization: 'Bearer real-user-token' },
    });
    assert.equal(beforeSession.status, 404);
    assert.equal((await beforeSession.json()).code, 'USER_NOT_FOUND');

    // 3. Gọi POST /api/v1/auth/session -> UPSERT user
    const sessionRes = await fetch(`${baseUrl}/api/v1/auth/session`, {
      method: 'POST',
      headers: {
        Authorization: 'Bearer real-user-token',
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ deviceId: 'pixel-demo' }),
    });
    assert.equal(sessionRes.status, 200);
    const sessionBody = await sessionRes.json();
    assert.equal(sessionBody.user.uid, uid);
    assert.equal(sessionBody.user.email, 'test@uit.edu.vn');
    assert.equal(sessionBody.latestSyncSeq, 0);

    // 4. Gọi GET /api/v1/users/me -> trả hồ sơ và stats
    const meRes = await fetch(`${baseUrl}/api/v1/users/me`, {
      headers: { Authorization: 'Bearer real-user-token' },
    });
    assert.equal(meRes.status, 200);
    const meBody = await meRes.json();
    assert.equal(meBody.uid, uid);
    assert.deepEqual(meBody.stats, { activeNotes: 0, trashedNotes: 0, folders: 0 });
  },
);
