const test = require('node:test');
const assert = require('node:assert/strict');
const express = require('express');
const { unifiedDiff } = require('../../src/services/diff');
const { cors } = require('../../src/middleware/cors');
const { createAccountGuard } = require('../../src/services/accounts');
const { encodeCursor, decodeCursor, page } = require('../../src/services/paging');
const { normalizeJoinCode, JOIN_CODE_ALPHABET } = require('../../src/services/spaces.service');
const { adminWeb, resolveAdminWebDir } = require('../../src/routes/admin-web');

test('Diff theo dòng: chỉ phần thay đổi, đếm dòng thêm/bớt', () => {
  const before = 'a\nb\nc\nd';
  const after = 'a\nB\nc\nd\ne';
  const { diff, added, removed } = unifiedDiff(before, after);
  assert.equal(added, 2);
  assert.equal(removed, 1);
  assert.match(diff, /^-b$/m);
  assert.match(diff, /^\+B$/m);
  assert.match(diff, /^\+e$/m);
  assert.equal(unifiedDiff('giống', 'giống').diff, '');
});

test('CORS: chỉ origin được phép mới có header, preflight trả 204', async (t) => {
  const app = express();
  app.use(cors(['http://localhost:5173']));
  app.get('/x', (req, res) => res.json({ ok: true }));
  const server = app.listen(0);
  t.after(() => server.close());
  const base = `http://127.0.0.1:${server.address().port}`;

  const ok = await fetch(base + '/x', { headers: { Origin: 'http://localhost:5173' } });
  assert.equal(ok.headers.get('access-control-allow-origin'), 'http://localhost:5173');
  assert.match(ok.headers.get('vary'), /Origin/);
  const evil = await fetch(base + '/x', { headers: { Origin: 'https://evil.example' } });
  assert.equal(evil.headers.get('access-control-allow-origin'), null);
  const pre = await fetch(base + '/x', {
    method: 'OPTIONS',
    headers: { Origin: 'http://localhost:5173', 'Access-Control-Request-Method': 'PATCH' },
  });
  assert.equal(pre.status, 204);
  assert.match(pre.headers.get('access-control-allow-headers'), /Authorization/);
  assert.equal(pre.headers.get('access-control-allow-credentials'), null);
});

test('Chặn tài khoản bị khóa: nhớ đệm có hạn và forget() có hiệu lực ngay', async () => {
  let locked = false;
  let queries = 0;
  const db = {
    async query() {
      queries++;
      return { rows: [{ role: 'user', is_locked: locked }] };
    },
  };
  let clock = 0;
  const guard = createAccountGuard(db, { ttlMs: 1000, now: () => clock });
  const verify = guard.wrap(async () => ({ uid: 'u1', sid: 's1' }));
  assert.deepEqual(await verify('t'), { uid: 'u1', sid: 's1', role: 'user' });
  await verify('t');
  assert.equal(queries, 1, 'lần hai dùng bộ nhớ đệm');
  locked = true;
  await verify('t'); // còn trong ttl: chưa thấy khóa
  guard.forget('u1');
  await assert.rejects(verify('t'), { code: 'ACCOUNT_LOCKED' });
  locked = false;
  clock = 5000;
  await verify('t');

  const gone = createAccountGuard({ query: async () => ({ rows: [] }) });
  await assert.rejects(gone.wrap(async () => ({ uid: 'x' }))('t'), { code: 'INVALID_TOKEN' });
});

test('Cursor phân trang: đúng kiểu sắp xếp mới nhận, sai thì 400', () => {
  const cursor = encodeCursor('users', ['2026-01-01', 'u1']);
  assert.deepEqual(decodeCursor(cursor, 'users', 2), ['2026-01-01', 'u1']);
  assert.throws(() => decodeCursor(cursor, 'spaces', 2), { code: 'INVALID_CURSOR' });
  assert.throws(() => decodeCursor('rác', 'users', 2), { code: 'INVALID_CURSOR' });
  const result = page([{ id: 1 }, { id: 2 }, { id: 3 }], 2, 'x', (r) => [r.id]);
  assert.equal(result.hasMore, true);
  assert.deepEqual(decodeCursor(result.nextCursor, 'x', 1), [2]);
});

test('Mã vào phòng: bỏ ký tự dễ nhầm, chuẩn hóa chữ thường/gạch ngang', () => {
  assert.ok(!/[01IO]/.test(JOIN_CODE_ALPHABET));
  assert.equal(normalizeJoinCode('ab3-x 9k'), 'AB3X9K');
});

test('Web Admin tĩnh: tắt được, thiếu bản build thì báo rõ, CSP chỉ cho phép cùng origin', async (t) => {
  assert.equal(adminWeb('off'), null);
  assert.equal(resolveAdminWebDir('off'), null);
  const app = express();
  app.use('/admin', adminWeb('./khong-co-thu-muc-nay'));
  app.use((err, req, res, _next) => res.status(err.status).json({ code: err.code }));
  const server = app.listen(0);
  t.after(() => server.close());
  const res = await fetch(`http://127.0.0.1:${server.address().port}/admin/`);
  assert.equal(res.status, 503);
  assert.equal((await res.json()).code, 'ADMIN_WEB_NOT_BUILT');
  const csp = res.headers.get('content-security-policy');
  assert.match(csp, /script-src 'self';/);
  assert.match(csp, /connect-src 'self'(;|$)/);
  assert.doesNotMatch(csp, /accounts\.google\.com/);
  assert.match(csp, /frame-ancestors 'none'/);
  assert.doesNotMatch(csp, /upgrade-insecure-requests/);
});
