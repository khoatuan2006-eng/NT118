const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { createPool } = require('../../src/config/db');
const { runMigrations } = require('../../scripts/migrate');
const { createTokenService } = require('../../src/auth/tokens');
const { startTestServer } = require('../helpers/server');

const DB_URL = process.env.DATABASE_URL;

async function setup(t) {
  await runMigrations(DB_URL);
  const pool = createPool(DB_URL);
  const sub = randomUUID();
  const uid = 'google:' + sub;
  t.after(() => pool.end().catch(() => {}));
  t.after(() => pool.query('DELETE FROM users WHERE uid = $1', [uid]).catch(() => {}));
  const tokens = createTokenService({ secret: 'integration-secret-'.padEnd(40, 'x') });
  const base = await startTestServer(t, {
    pgPool: pool,
    tokens,
    verifyGoogle: async (idToken) => {
      if (idToken !== 'google-token-' + sub.padEnd(20, '0')) {
        const { ApiError } = require('../../src/errors');
        throw new ApiError(401, 'INVALID_GOOGLE_TOKEN', 'sai');
      }
      return { uid, provider: 'google', email: 'sv@uit.edu.vn', displayName: 'Sinh Viên', photoUrl: null };
    },
  });
  const call = async (path, { token, body, method = body ? 'POST' : 'GET', headers = {} } = {}) => {
    const res = await fetch(base + path, {
      method,
      headers: {
        ...(body && !Buffer.isBuffer(body) && { 'Content-Type': 'application/json' }),
        ...(token && { Authorization: 'Bearer ' + token }),
        ...headers,
      },
      body: Buffer.isBuffer(body) ? body : body && JSON.stringify(body),
    });
    const text = await res.text();
    let data = text;
    try {
      data = JSON.parse(text);
    } catch {
      /* ảnh */
    }
    return { status: res.status, data };
  };
  const login = async (deviceName) =>
    (
      await call('/api/v1/auth/google', {
        body: { idToken: 'google-token-' + sub.padEnd(20, '0'), deviceName },
      })
    ).data;
  return { call, login, uid, pool };
}

const now = Date.now();
const note = (id, baseVersion, data = {}, extra = {}) => ({
  kind: 'note',
  id,
  baseVersion,
  data: {
    title: 'Giải tích',
    content: 'Tích phân $$\\int x dx$$',
    folderId: null,
    pinned: false,
    createdAt: now,
    updatedAt: now,
    ...data,
  },
  ...extra,
});

test('Đăng nhập Google, xoay vòng refresh token và phát hiện dùng lại', { skip: !DB_URL }, async (t) => {
  const { call, login } = await setup(t);
  assert.equal(
    (await call('/api/v1/auth/google', { body: { idToken: 'google-token-sai-hoan-toan' } })).status,
    401,
  );

  const first = await login('A13');
  assert.ok(first.accessToken && first.refreshToken);
  assert.equal(first.user.displayName, 'Sinh Viên');
  assert.equal(first.latestSyncSeq, 0);

  const me = await call('/api/v1/users/me', { token: first.accessToken });
  assert.equal(me.status, 200);
  assert.deepEqual(me.data.stats, { activeNotes: 0, trashedNotes: 0, folders: 0 });

  const renamed = await call('/api/v1/users/me', {
    method: 'PATCH',
    token: first.accessToken,
    body: { displayName: 'Khoa' },
  });
  assert.equal(renamed.data.displayName, 'Khoa');
  assert.equal((await login('A13')).user.displayName, 'Khoa', 'đăng nhập lại không ghi đè tên đã đặt');

  const rotated = await call('/api/v1/auth/refresh', { body: { refreshToken: first.refreshToken } });
  assert.equal(rotated.status, 200);
  assert.notEqual(rotated.data.refreshToken, first.refreshToken);

  // Dùng lại token cũ: coi như bị đánh cắp, thu hồi mọi phiên (kể cả token vừa xoay)
  const reused = await call('/api/v1/auth/refresh', { body: { refreshToken: first.refreshToken } });
  assert.equal(reused.status, 401);
  assert.equal(reused.data.code, 'REFRESH_REUSED');
  assert.equal(
    (await call('/api/v1/auth/refresh', { body: { refreshToken: rotated.data.refreshToken } })).status,
    401,
  );

  const again = await login('A13');
  assert.equal((await call('/api/v1/auth/logout', { token: again.accessToken, body: {} })).status, 204);
  assert.equal(
    (await call('/api/v1/auth/refresh', { body: { refreshToken: again.refreshToken } })).status,
    401,
  );
});

test(
  'Đồng bộ hai máy: tạo, kéo về, xung đột, xóa thư mục, thùng rác, xóa vĩnh viễn',
  { skip: !DB_URL },
  async (t) => {
    const { call, login } = await setup(t);
    const a = (await login('Máy A')).accessToken;
    const b = (await login('Máy B')).accessToken;
    const sync = async (token, since, changes = [], limit) =>
      (await call('/api/v1/sync', { token, body: { since, changes, ...(limit && { limit }) } })).data;

    // Máy A tạo thư mục + ghi chú trong thư mục
    const folderId = randomUUID();
    const noteId = randomUUID();
    const r1 = await sync(a, 0, [
      note(noteId, 0, { folderId, reminderAt: now + 3600_000 }),
      {
        kind: 'folder',
        id: folderId,
        baseVersion: 0,
        data: { name: 'Toán', colorHex: '#4F46E5', createdAt: now, updatedAt: now },
      },
    ]);
    assert.deepEqual(
      r1.results.map((r) => [r.kind, r.status, r.version]),
      [
        ['folder', 'applied', 1],
        ['note', 'applied', 1],
      ],
    );
    assert.equal(r1.pulled.length, 2);
    const pulledNote = r1.pulled.find((p) => p.kind === 'note');
    assert.equal(pulledNote.folderId, folderId, 'thư mục được tạo trước nên ghi chú giữ được folderId');
    assert.equal(pulledNote.reminderAt, now + 3600_000);

    // Gửi lại y hệt (mạng rớt): không tạo bản sao, không tăng version
    const retry = await sync(a, r1.cursor, [note(noteId, 0, { folderId, reminderAt: now + 3600_000 })]);
    assert.equal(retry.results[0].status, 'applied');
    assert.equal(retry.results[0].version, 1);
    assert.equal(retry.pulled.length, 0);

    // Máy B lấy toàn bộ theo trang 1 bản ghi
    const p1 = await sync(b, 0, [], 1);
    assert.equal(p1.pulled.length, 1);
    assert.equal(p1.hasMore, true);
    const p2 = await sync(b, p1.cursor, [], 1);
    assert.equal(p2.pulled[0].id, noteId);
    const bCursor = p2.cursor;

    // A sửa (version 1 → 2), B sửa từ version 1 → xung đột: giữ bản A, bản B thành ghi chú mới
    const r2 = await sync(a, r1.cursor, [note(noteId, 1, { folderId, content: 'Bản của máy A' })]);
    assert.equal(r2.results[0].version, 2);
    const r3 = await sync(b, bCursor, [note(noteId, 1, { folderId, content: 'Bản của máy B' })]);
    assert.equal(r3.results[0].status, 'conflict');
    const copy = r3.pulled.find((p) => p.id === r3.results[0].copyId);
    assert.equal(copy.content, 'Bản của máy B');
    assert.equal(copy.conflictOf, noteId);
    assert.match(copy.title, /bản xung đột/);
    assert.equal(r3.pulled.find((p) => p.id === noteId).content, 'Bản của máy A');

    // B chỉ đổi ghim từ bản cũ nhưng nội dung giống server: gộp, không tạo bản sao
    const r4 = await sync(b, r3.cursor, [
      note(noteId, 1, { folderId, content: 'Bản của máy A', pinned: true }),
    ]);
    assert.equal(r4.results[0].status, 'applied');
    assert.equal(r4.pulled.find((p) => p.id === noteId).pinned, true);

    // A xóa thư mục: ghi chú trong thư mục chuyển về "không thư mục"
    const r5 = await sync(a, r2.cursor, [
      {
        kind: 'folder',
        id: folderId,
        baseVersion: 1,
        deleted: true,
        data: { name: 'Toán', colorHex: '#4F46E5', createdAt: now, updatedAt: now + 1 },
      },
    ]);
    const movedNotes = r5.pulled.filter((p) => p.kind === 'note' && p.folderId === null);
    assert.ok(movedNotes.some((p) => p.id === noteId) && movedNotes.some((p) => p.id === copy.id));

    // Tên thư mục trùng (không phân biệt hoa thường) được đổi thành "Tên (2)"
    const r6 = await sync(a, r5.cursor, [
      {
        kind: 'folder',
        id: randomUUID(),
        baseVersion: 0,
        data: { name: 'Lý', colorHex: null, createdAt: now, updatedAt: now },
      },
      {
        kind: 'folder',
        id: randomUUID(),
        baseVersion: 0,
        data: { name: 'lý', colorHex: null, createdAt: now, updatedAt: now },
      },
    ]);
    assert.deepEqual(
      r6.pulled
        .filter((p) => p.kind === 'folder')
        .map((p) => p.name)
        .sort(),
      ['Lý', 'lý (2)'],
    );

    // Thùng rác rồi xóa vĩnh viễn: còn "bia mộ" để máy khác xóa theo, nội dung đã bị xóa sạch
    const current = r5.pulled.find((p) => p.id === noteId);
    const r7 = await sync(a, r6.cursor, [
      note(noteId, current.version, { content: current.content, pinned: true }, { deleted: true }),
    ]);
    assert.equal(r7.pulled[0].deleted, true);
    const r8 = await sync(a, r7.cursor, [
      note(noteId, r7.results[0].version, {}, { deleted: true, purged: true }),
    ]);
    assert.equal(r8.pulled[0].purged, true);
    assert.equal(r8.pulled[0].content, '');
    // Máy cũ sửa ghi chú đã xóa vĩnh viễn: báo "gone"
    assert.equal(
      (await sync(b, r4.cursor, [note(noteId, 3, { content: 'muộn' })])).results[0].status,
      'gone',
    );

    const me = await call('/api/v1/users/me', { token: a });
    assert.deepEqual(me.data.stats, { activeNotes: 1, trashedNotes: 0, folders: 2 });
  },
);

test('Ảnh: lưu theo tên file, chỉ chủ sở hữu đọc được', { skip: !DB_URL }, async (t) => {
  const { call, login } = await setup(t);
  const token = (await login('A13')).accessToken;
  const other = await setup(t);
  const otherToken = (await other.login('Máy khác')).accessToken;
  const jpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3, 0xff, 0xd9]);
  const name = randomUUID() + '.jpg';
  const put = (n, body = jpeg, tk = token) =>
    call('/api/v1/photos/' + n, {
      method: 'PUT',
      token: tk,
      body,
      headers: { 'Content-Type': 'image/jpeg' },
    });

  assert.equal((await put(name)).status, 201);
  assert.equal((await put(name)).status, 200, 'tải lại cùng ảnh không lỗi');
  assert.equal((await put('../etc.jpg')).status, 404);
  assert.equal((await put('abc.jpg')).status, 400, 'tên không phải uuid');
  assert.equal((await put(randomUUID() + '.jpg', Buffer.from('not a jpeg'))).status, 400);

  const res = await call('/api/v1/photos/' + name, { token });
  assert.equal(res.status, 200);
  assert.equal(
    (await call('/api/v1/photos/' + name, { token: otherToken })).status,
    404,
    'người khác không đọc được',
  );
  assert.equal((await call('/api/v1/photos/' + randomUUID() + '.jpg', { token })).status, 404);

  const del = (n, tk = token) => call('/api/v1/photos/' + n, { method: 'DELETE', token: tk });
  assert.equal((await del(name, otherToken)).status, 404, 'người khác không xóa được');
  assert.equal((await del(name)).status, 204);
  assert.equal((await call('/api/v1/photos/' + name, { token })).status, 404, 'đã xóa');
  assert.equal((await del(name)).status, 404);
});

test('Ghi âm: lưu file m4a, chỉ chủ sở hữu đọc và xóa được', { skip: !DB_URL }, async (t) => {
  const { call, login } = await setup(t);
  const token = (await login('A13')).accessToken;
  const other = await setup(t);
  const otherToken = (await other.login('Máy khác')).accessToken;
  const m4a = Buffer.concat([Buffer.from([0, 0, 0, 0x18]), Buffer.from('ftypM4A '), Buffer.alloc(16, 7)]);
  const name = randomUUID() + '.m4a';
  const put = (n, body = m4a, tk = token, type = 'audio/mp4') =>
    call('/api/v1/audio/' + n, { method: 'PUT', token: tk, body, headers: { 'Content-Type': type } });

  assert.equal((await put(name)).status, 201);
  assert.equal((await put(name)).status, 200, 'tải lại cùng file không lỗi');
  assert.equal((await put('abc.m4a')).status, 400, 'tên không phải uuid');
  assert.equal((await put(randomUUID() + '.jpg')).status, 400, 'sai đuôi');
  assert.equal((await put(randomUUID() + '.m4a', Buffer.from('not audio at all'))).status, 400);
  assert.equal((await put(randomUUID() + '.m4a', m4a, token, 'image/jpeg')).status, 400, 'sai Content-Type');
  assert.equal((await put(randomUUID() + '.m4a', m4a, null)).status, 401);

  const res = await call('/api/v1/audio/' + name, { token });
  assert.equal(res.status, 200);
  assert.equal(
    (await call('/api/v1/audio/' + name, { token: otherToken })).status,
    404,
    'người khác không đọc được',
  );

  const del = (n, tk = token) => call('/api/v1/audio/' + n, { method: 'DELETE', token: tk });
  assert.equal((await del(name, otherToken)).status, 404);
  assert.equal((await del(name)).status, 204);
  assert.equal((await call('/api/v1/audio/' + name, { token })).status, 404, 'đã xóa');
});
