const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { createPool } = require('../../src/config/db');
const { runMigrations } = require('../../scripts/migrate');
const { createTokenService } = require('../../src/auth/tokens');
const { startTestServer } = require('../helpers/server');

const DB_URL = process.env.DATABASE_URL;

/** Ba tài khoản: chủ (A), người nhận (B), người lạ (C). Đăng nhập bằng idToken = "token-<tên>-<run>". */
async function setup(t) {
  await runMigrations(DB_URL);
  const pool = createPool(DB_URL);
  const run = randomUUID();
  const people = Object.fromEntries(
    ['a', 'b', 'c'].map((n) => [
      n,
      { uid: `google:${n}-${run}`, email: `${n}-${run}@uit.edu.vn`, displayName: `Người ${n.toUpperCase()}` },
    ]),
  );
  t.after(() => pool.end().catch(() => {}));
  t.after(() =>
    pool
      .query('DELETE FROM users WHERE uid = ANY($1)', [Object.values(people).map((p) => p.uid)])
      .catch(() => {}),
  );
  const tokens = createTokenService({ secret: 'integration-secret-'.padEnd(40, 'x') });
  const base = await startTestServer(t, {
    pgPool: pool,
    tokens,
    verifyGoogle: async (idToken) => {
      const who = Object.entries(people).find(([n]) => idToken === `token-${n}-${run}`);
      if (!who) {
        const { ApiError } = require('../../src/errors');
        throw new ApiError(401, 'INVALID_GOOGLE_TOKEN', 'sai');
      }
      return { ...who[1], provider: 'google', photoUrl: null };
    },
  });
  const call = async (path, { token, body, method = body ? 'POST' : 'GET' } = {}) => {
    const res = await fetch(base + path, {
      method,
      headers: {
        ...(body && !Buffer.isBuffer(body) && { 'Content-Type': 'application/json' }),
        ...(body && Buffer.isBuffer(body) && { 'Content-Type': 'image/jpeg' }),
        ...(token && { Authorization: 'Bearer ' + token }),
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
    return { status: res.status, data, bytes: text.length };
  };
  const login = async (n) =>
    (await call('/api/v1/auth/google', { body: { idToken: `token-${n}-${run}` } })).data.accessToken;
  const [a, b, c] = [await login('a'), await login('b'), await login('c')];
  return { call, people, a, b, c };
}

const now = Date.now();
const noteChange = (id, baseVersion, data = {}, extra = {}) => ({
  kind: 'note',
  id,
  baseVersion,
  data: {
    title: 'Đại số',
    content: 'Ma trận $$A^{-1}$$',
    folderId: null,
    pinned: false,
    createdAt: now,
    updatedAt: now,
    ...data,
  },
  ...extra,
});

test(
  'Chia sẻ ghi chú: mời theo email, quyền xem/sửa, đồng bộ, thu hồi, rời đi',
  { skip: !DB_URL },
  async (t) => {
    const { call, people, a, b, c } = await setup(t);
    const sync = (token, since, changes = []) => call('/api/v1/sync', { token, body: { since, changes } });

    // A tạo ghi chú (có thư mục, ghim, nhắc ôn) rồi chia sẻ cho B quyền xem.
    const folderId = randomUUID();
    const id = randomUUID();
    await sync(a, 0, [
      {
        kind: 'folder',
        id: folderId,
        baseVersion: 0,
        data: { name: 'Riêng A', createdAt: now, updatedAt: now },
      },
    ]);
    const created = await sync(a, 0, [noteChange(id, 0, { folderId, pinned: true, reminderAt: now + 1000 })]);
    assert.equal(created.data.results[0].status, 'applied');
    const ownNote = created.data.pulled.find((p) => p.id === id);
    assert.equal(ownNote.access, 'owner');

    const before = (await sync(b, 0)).data;
    assert.equal(before.pulled.length, 0);

    // Lỗi: email chưa có tài khoản, chia sẻ cho chính mình, người khác không phải chủ.
    const path = `/api/v1/notes/${id}/shares`;
    assert.equal(
      (await call(path, { token: a, method: 'PUT', body: { email: 'khong-co@uit.edu.vn' } })).data.code,
      'USER_NOT_FOUND',
    );
    assert.equal(
      (await call(path, { token: a, method: 'PUT', body: { email: people.a.email } })).status,
      422,
    );
    assert.equal(
      (await call(path, { token: c, method: 'PUT', body: { email: people.b.email } })).status,
      404,
    );
    assert.equal((await call(path, { token: b })).status, 404);

    const shared = await call(path, {
      token: a,
      method: 'PUT',
      body: { email: people.b.email.toUpperCase(), role: 'view' },
    });
    assert.equal(shared.status, 201);
    assert.equal(shared.data.uid, people.b.uid);
    assert.equal(shared.data.role, 'view');
    assert.equal(
      (await call(path, { token: a, method: 'PUT', body: { email: people.b.email, role: 'view' } })).status,
      200,
    );
    assert.deepEqual(
      (await call(path, { token: a })).data.shares.map((s) => [s.email, s.role]),
      [[people.b.email, 'view']],
    );

    // B nhận ghi chú: không thấy thư mục, ghim, nhắc ôn của A; biết ai chia sẻ.
    const got = (await sync(b, before.cursor)).data;
    assert.equal(got.pulled.length, 1);
    const seen = got.pulled[0];
    assert.equal(seen.id, id);
    assert.equal(seen.access, 'view');
    assert.equal(seen.title, 'Đại số');
    assert.equal(seen.folderId, null);
    assert.equal(seen.pinned, false);
    assert.equal(seen.reminderAt, null);
    assert.equal(seen.ownerName, 'Người A');
    // C không thấy gì.
    assert.equal((await sync(c, 0)).data.pulled.length, 0);

    // Quyền xem: B gửi sửa bị từ chối, ghi chú của A không đổi.
    const viewEdit = await sync(b, got.cursor, [noteChange(id, seen.version, { title: 'B sửa' })]);
    assert.equal(viewEdit.data.results[0].status, 'rejected');
    assert.equal(viewEdit.data.results[0].reason, 'READ_ONLY');

    // Nâng quyền sửa: B thấy thay đổi quyền dù ghi chú không đổi.
    await call(path, { token: a, method: 'PUT', body: { email: people.b.email, role: 'edit' } });
    const upgraded = (await sync(b, viewEdit.data.cursor)).data;
    assert.equal(upgraded.pulled.length, 1);
    assert.equal(upgraded.pulled[0].access, 'edit');

    // B sửa nội dung; thư mục/ghim/xóa gửi kèm bị bỏ qua. A nhận bản B sửa, giữ thư mục và ghim của mình.
    const edited = await sync(b, upgraded.cursor, [
      noteChange(id, upgraded.pulled[0].version, { title: 'B đã sửa', content: 'Định thức', pinned: true }),
    ]);
    assert.equal(edited.data.results[0].status, 'applied');
    const ownerView = (await sync(a, created.data.cursor)).data.pulled.find((p) => p.id === id);
    assert.equal(ownerView.title, 'B đã sửa');
    assert.equal(ownerView.content, 'Định thức');
    assert.equal(ownerView.folderId, folderId);
    assert.equal(ownerView.pinned, true);
    assert.equal(ownerView.reminderAt, now + 1000);

    // B gửi xóa: không được ("kept"), ghi chú vẫn còn.
    const del = await sync(b, edited.data.cursor, [
      noteChange(id, ownerView.version, { title: 'B đã sửa', content: 'Định thức' }, { deleted: true }),
    ]);
    assert.equal(del.data.results[0].status, 'kept');

    // Xung đột: A và B cùng sửa từ một version. A trước, B sau → B nhận bản sao của riêng B.
    const v = ownerView.version;
    assert.equal(
      (await sync(a, 0, [noteChange(id, v, { title: 'A sửa', folderId, pinned: true })])).data.results[0]
        .status,
      'applied',
    );
    const clash = await sync(b, del.data.cursor, [
      noteChange(id, v, { title: 'B sửa tiếp', content: 'Khác' }),
    ]);
    assert.equal(clash.data.results[0].status, 'conflict');
    const copy = clash.data.pulled.find((p) => p.id === clash.data.results[0].copyId);
    assert.equal(copy.access, 'owner');
    assert.match(copy.title, /bản xung đột/);
    assert.equal(clash.data.pulled.find((p) => p.id === id).title, 'A sửa');

    // Ảnh: A tải ảnh lên và chèn vào ghi chú → B (được chia sẻ) đọc được, C thì không.
    const photo = `${randomUUID()}.jpg`;
    const jpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0xff, 0xd9]);
    assert.equal(
      (await call(`/api/v1/photos/${photo}`, { token: a, method: 'PUT', body: jpeg })).status,
      201,
    );
    assert.equal((await call(`/api/v1/photos/${photo}`, { token: b })).status, 404); // chưa có trong ghi chú
    const withPhoto = (await sync(a, 0)).data.pulled.find((p) => p.id === id);
    await sync(a, 0, [
      noteChange(id, withPhoto.version, {
        title: 'A sửa',
        content: `![](photos/${photo})`,
        folderId,
        pinned: true,
      }),
    ]);
    assert.equal((await call(`/api/v1/photos/${photo}`, { token: b })).status, 200);
    assert.equal((await call(`/api/v1/photos/${photo}`, { token: c })).status, 404);

    // A thu hồi → B nhận access "none" (không lộ nội dung), sửa tiếp bị từ chối, ảnh không đọc được nữa.
    const cursorB = clash.data.cursor;
    assert.equal(
      (await call(`${path}/${encodeURIComponent(people.b.uid)}`, { token: a, method: 'DELETE' })).status,
      204,
    );
    const revoked = (await sync(b, cursorB)).data.pulled.filter((p) => p.id === id);
    assert.equal(revoked.at(-1).access, 'none');
    assert.equal(revoked.at(-1).content, '');
    assert.equal(
      (await sync(b, 0, [noteChange(id, 99, { title: 'x' })])).data.results[0].reason,
      'NO_ACCESS',
    );
    assert.equal((await call(`/api/v1/photos/${photo}`, { token: b })).status, 404);
    assert.deepEqual((await call(path, { token: a })).data.shares, []);

    // Mời lại rồi B tự rời đi. C không xóa được lượt chia sẻ của B.
    await call(path, { token: a, method: 'PUT', body: { email: people.b.email, role: 'edit' } });
    const back = (await sync(b, cursorB)).data.pulled.filter((p) => p.id === id);
    assert.equal(back.at(-1).access, 'edit');
    assert.equal(
      (await call(`${path}/${encodeURIComponent(people.b.uid)}`, { token: c, method: 'DELETE' })).status,
      404,
    );
    assert.equal((await call(`${path}/me`, { token: b, method: 'DELETE' })).status, 204);
    assert.equal((await call(`${path}/me`, { token: b, method: 'DELETE' })).status, 404);
    const left = (await sync(b, cursorB)).data.pulled.filter((p) => p.id === id);
    assert.equal(left.at(-1).access, 'none');

    // Chủ chuyển ghi chú vào thùng rác: người nhận mất quyền xem.
    await call(path, { token: a, method: 'PUT', body: { email: people.b.email, role: 'view' } });
    const latest = (await sync(a, 0)).data.pulled.find((p) => p.id === id);
    await sync(a, 0, [
      noteChange(
        id,
        latest.version,
        { title: latest.title, content: latest.content, folderId, pinned: true },
        { deleted: true },
      ),
    ]);
    const trashed = (await sync(b, 0)).data.pulled.filter((p) => p.id === id);
    assert.equal(trashed.at(-1).access, 'none');
    assert.equal((await call(path, { token: a })).status, 404);
  },
);
