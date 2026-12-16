const test = require('node:test');
const assert = require('node:assert/strict');
const { startTestServer } = require('../helpers/server');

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
