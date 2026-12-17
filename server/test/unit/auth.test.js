const test = require('node:test');
const assert = require('node:assert/strict');
const { startTestServer } = require('../helpers/server');
const { createTokenService } = require('../../src/auth/tokens');

test('GET /health và phân quyền /api/v1/* (Unit, không cần DB)', async (t) => {
  const tokens = createTokenService({ secret: 's'.repeat(40) });
  const baseUrl = await startTestServer(t, { tokens, pgPool: null });

  const health = await fetch(`${baseUrl}/health`);
  assert.equal(health.status, 200);
  assert.equal((await health.json()).name, 'NoteCraft');

  // Thiếu DB → 503 trước khi xử lý đăng nhập
  const login = await fetch(`${baseUrl}/api/v1/auth/google`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ idToken: 'x'.repeat(30) }),
  });
  assert.equal(login.status, 503);

  for (const path of ['/api/v1/users/me']) {
    const noAuth = await fetch(baseUrl + path);
    assert.equal(noAuth.status, 503); // DB chưa sẵn sàng được báo trước
  }
});

test('requireUser: thiếu token, token rác đều 401 theo RFC 9457', async (t) => {
  const tokens = createTokenService({ secret: 's'.repeat(40) });
  const baseUrl = await startTestServer(t, { tokens, pgPool: { query: async () => ({ rows: [] }) } });

  const noAuth = await fetch(`${baseUrl}/api/v1/users/me`);
  assert.equal(noAuth.status, 401);
  const body = await noAuth.json();
  assert.equal(body.code, 'AUTH_REQUIRED');
  assert.ok(body.type.includes('/problems/auth-required'));

  const bad = await fetch(`${baseUrl}/api/v1/sync`, {
    method: 'POST',
    headers: { Authorization: 'Bearer abc.def.ghi', 'Content-Type': 'application/json' },
    body: '{"since":0}',
  });
  assert.equal(bad.status, 401);
  assert.equal((await bad.json()).code, 'INVALID_TOKEN');
});

test('Refresh token ngẫu nhiên, chỉ lưu hash', () => {
  const tokens = createTokenService({ secret: 's'.repeat(40) });
  const a = tokens.newRefreshToken();
  const b = tokens.newRefreshToken();
  assert.notEqual(a.refreshToken, b.refreshToken);
  assert.equal(a.refreshHash, tokens.hashRefresh(a.refreshToken));
  assert.match(a.refreshHash, /^[0-9a-f]{64}$/);
  assert.throws(() => createTokenService({ secret: 'ngan' }), /32/);
});
