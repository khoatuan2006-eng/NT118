const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { createPool } = require('../../src/config/db');
const { runMigrations } = require('../../scripts/migrate');
const { startTestServer } = require('../helpers/server');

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
