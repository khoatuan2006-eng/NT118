const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { createPool } = require('../../src/config/db');
const { runMigrations } = require('../../scripts/migrate');
const { createTokenService } = require('../../src/auth/tokens');
const { purgeExpiredTrash } = require('../../src/services/notes.service');
const { withTransaction } = require('../../src/config/db');
const { startTestServer } = require('../helpers/server');

const DB_URL = process.env.DATABASE_URL;

/** Mỗi test một tài khoản riêng; trả hàm gọi API kèm header (để đọc ETag/Location). */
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
    verifyGoogle: async () => ({ uid, provider: 'google', email: null, displayName: 'SV', photoUrl: null }),
  });
  const login = await fetch(base + '/api/v1/auth/google', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ idToken: 'google-token-'.padEnd(30, '0') }),
  }).then((r) => r.json());
  const token = login.accessToken;

  const call = async (path, { body, method = body ? 'POST' : 'GET', headers = {} } = {}) => {
    const res = await fetch(base + path, {
      method,
      headers: {
        ...(body && { 'Content-Type': 'application/json' }),
        Authorization: 'Bearer ' + token,
        ...headers,
      },
      body: body && JSON.stringify(body),
    });
    const text = await res.text();
    return { status: res.status, headers: res.headers, data: text ? JSON.parse(text) : null };
  };
  const sync = (since = 0, changes = []) => call('/api/v1/sync', { body: { since, changes } });
  return { call, sync, pool, uid, base };
}

const skip = !DB_URL;

test('Thư mục: tạo, đổi tên với If-Match, thư mục con, chống vòng lặp, xóa', { skip }, async (t) => {
  const { call } = await setup(t);

  const id = randomUUID();
  const created = await call('/api/v1/folders', { body: { id, name: 'Giải tích', colorHex: '#4F46E5' } });
  assert.equal(created.status, 201);
  assert.equal(created.headers.get('location'), `/api/v1/folders/${id}`);
  assert.equal(created.headers.get('etag'), '"1"');
  assert.equal(
    (await call('/api/v1/folders', { body: { id, name: 'Giải tích', colorHex: '#4F46E5' } })).status,
    200,
    'gửi lại y hệt: trả bản cũ, không tạo trùng',
  );
  assert.equal((await call('/api/v1/folders', { body: { id, name: 'Khác' } })).data.code, 'ALREADY_EXISTS');
  assert.equal(
    (await call('/api/v1/folders', { body: { name: 'giải TÍCH' } })).data.code,
    'FOLDER_NAME_TAKEN',
  );

  const child = (await call('/api/v1/folders', { body: { name: 'Tích phân', parentId: id } })).data;
  assert.equal(child.parentId, id);

  const patch = (fid, body, version) =>
    call('/api/v1/folders/' + fid, {
      method: 'PATCH',
      body,
      headers: version === undefined ? {} : { 'If-Match': `"${version}"` },
    });
  assert.equal((await patch(id, { name: 'GT1' })).status, 428, 'thiếu If-Match');
  assert.equal((await patch(id, { name: 'GT1' }, 9)).status, 409);
  const renamed = await patch(id, { name: 'Giải tích 1' }, 1);
  assert.equal(renamed.status, 200);
  assert.equal(renamed.headers.get('etag'), '"2"');
  assert.equal((await patch(id, { parentId: child.id }, 2)).data.code, 'FOLDER_CYCLE');

  const note = (await call('/api/v1/notes', { body: { title: 'A', content: 'x', folderId: id } })).data;
  const tree = (await call('/api/v1/folders')).data;
  assert.equal(tree.folders.length, 1);
  assert.equal(tree.folders[0].noteCount, 1);
  assert.equal(tree.folders[0].children[0].id, child.id);

  const removed = await call(`/api/v1/folders/${id}?notePolicy=trash`, { method: 'DELETE' });
  assert.equal(removed.status, 200);
  assert.deepEqual(removed.data, { id, notePolicy: 'trash', notes: 1, movedFolders: 1 });
  assert.equal((await call('/api/v1/notes/' + note.id)).data.code, 'NOTE_IN_TRASH');
  const after = (await call('/api/v1/folders')).data;
  assert.equal(after.folders[0].id, child.id, 'thư mục con lên một cấp');
  assert.equal(after.folders[0].parentId, null);
  assert.equal((await call(`/api/v1/folders/${id}`, { method: 'DELETE' })).status, 404);
});

test('Ghi chú: tạo, đọc với ETag/304, sửa với If-Match, xung đột 409, xóa mềm', { skip }, async (t) => {
  const { call } = await setup(t);
  assert.equal((await call('/api/v1/notes', { body: { folderId: randomUUID() } })).status, 404);

  const created = await call('/api/v1/notes', { body: { title: 'Đạo hàm', content: "$$f'(x)$$" } });
  assert.equal(created.status, 201);
  const id = created.data.id;
  assert.equal(created.data.version, 1);

  const read = await call('/api/v1/notes/' + id);
  assert.equal(read.data.content, "$$f'(x)$$");
  assert.equal(read.headers.get('etag'), '"1"');
  assert.equal((await call('/api/v1/notes/' + id, { headers: { 'If-None-Match': '"1"' } })).status, 304);

  const patch = (body, version) =>
    call('/api/v1/notes/' + id, { method: 'PATCH', body, headers: { 'If-Match': `"${version}"` } });
  const pinned = await patch({ pinned: true }, 1);
  assert.equal(pinned.data.version, 2);
  assert.equal(pinned.data.content, "$$f'(x)$$", 'PATCH chỉ đổi trường được gửi');
  assert.equal((await patch({ pinned: true }, 2)).data.version, 2, 'không đổi gì thì không tăng version');

  const stale = await patch({ content: 'bản cũ' }, 1);
  assert.equal(stale.status, 409);
  assert.equal(stale.data.code, 'VERSION_CONFLICT');
  assert.equal(stale.data.current.version, 2, 'kèm bản trên server');
  assert.equal((await patch({}, 2)).status, 400, 'body rỗng');

  const trashed = await call('/api/v1/notes/' + id, { method: 'DELETE', headers: { 'If-Match': '"2"' } });
  assert.equal(trashed.status, 200);
  assert.equal(trashed.data.deleted, true);
  assert.equal(trashed.data.autoPurgeAt - trashed.data.deletedAt, 30 * 86_400_000);
  assert.equal((await call('/api/v1/notes/' + id, { method: 'DELETE' })).status, 404);
});

test('Danh sách: tìm không dấu, lọc, sắp xếp, phân trang bằng cursor', { skip }, async (t) => {
  const { call } = await setup(t);
  const folder = (await call('/api/v1/folders', { body: { name: 'Toán' } })).data;
  const titles = ['Tích phân từng phần', 'Đạo hàm', 'Ma trận', 'Xác suất', 'Giới hạn 50%'];
  for (const [i, title] of titles.entries()) {
    await call('/api/v1/notes', {
      body: { title, content: 'nội dung ' + i, pinned: i === 2, folderId: i < 2 ? folder.id : null },
    });
  }

  const list = (query) => call('/api/v1/notes?' + new URLSearchParams(query)).then((r) => r.data);
  assert.deepEqual(
    (await list({ q: 'tich phan' })).items.map((n) => n.title),
    ['Tích phân từng phần'],
  );
  assert.equal((await list({ q: 'dao ham' })).items.length, 1, 'đ → d');
  assert.equal((await list({ q: '50%' })).items.length, 1, '% là ký tự thường, không phải wildcard');
  assert.equal((await list({ q: '%' })).items.length, 1);
  assert.equal((await list({ folderId: folder.id })).items.length, 2);
  assert.equal((await list({ folderId: 'none' })).items.length, 3);
  assert.deepEqual(
    (await list({ pinned: 'true' })).items.map((n) => n.title),
    ['Ma trận'],
  );
  const first = (await list({})).items[0];
  assert.equal(first.title, 'Ma trận', 'ghi chú ghim lên đầu');
  assert.ok(first.excerpt && first.content === undefined, 'danh sách chỉ trả excerpt');

  for (const sort of ['updated', 'created', 'title']) {
    const seen = [];
    let cursor;
    do {
      const pageData = await list({ sort, limit: 2, ...(cursor && { cursor }) });
      assert.ok(pageData.items.length <= 2);
      seen.push(...pageData.items.map((n) => n.title));
      cursor = pageData.nextCursor;
    } while (cursor);
    assert.equal(seen.length, 5, `${sort}: đủ 5 ghi chú, không trùng không sót`);
    assert.equal(new Set(seen).size, 5);
    assert.equal(seen[0], 'Ma trận', `${sort}: ghi chú ghim luôn đứng đầu`);
    if (sort === 'created')
      assert.deepEqual(seen.slice(1), ['Giới hạn 50%', 'Xác suất', 'Đạo hàm', 'Tích phân từng phần']);
  }
  assert.equal((await call('/api/v1/notes?cursor=abc')).data.code, 'INVALID_CURSOR');
  const updatedCursor = (await list({ limit: 1 })).nextCursor;
  assert.equal(
    (await call('/api/v1/notes?sort=title&cursor=' + updatedCursor)).data.code,
    'INVALID_CURSOR',
    'cursor của kiểu sắp xếp khác',
  );
  assert.equal((await call('/api/v1/notes?limit=500')).status, 400);
});

test(
  'Thùng rác: danh sách, khôi phục về Chưa phân loại, xóa vĩnh viễn, dọn sạch, tự dọn 30 ngày',
  { skip },
  async (t) => {
    const { call, pool, uid } = await setup(t);
    const folder = (await call('/api/v1/folders', { body: { name: 'Lý' } })).data;
    const ids = [];
    for (let i = 0; i < 4; i++) {
      const note = (await call('/api/v1/notes', { body: { title: 'N' + i, folderId: folder.id } })).data;
      await call('/api/v1/notes/' + note.id, { method: 'DELETE' });
      ids.push(note.id);
    }
    assert.equal(
      (await call('/api/v1/trash/notes/' + ids[0] + '/restore', { method: 'POST' })).data.folderId,
      folder.id,
    );
    await call('/api/v1/notes/' + ids[0], { method: 'DELETE' });

    await call(`/api/v1/folders/${folder.id}`, { method: 'DELETE' });
    const page1 = (await call('/api/v1/trash/notes?limit=3')).data;
    assert.equal(page1.items.length, 3);
    assert.ok(page1.items[0].autoPurgeAt);
    const page2 = (await call('/api/v1/trash/notes?limit=3&cursor=' + page1.nextCursor)).data;
    assert.equal(page2.items.length, 1);
    assert.equal(page2.hasMore, false);

    const restored = await call('/api/v1/trash/notes/' + ids[1] + '/restore', { method: 'POST' });
    assert.equal(restored.status, 200);
    assert.equal(restored.data.folderId, null, 'thư mục cũ đã xóa → Chưa phân loại');
    assert.equal(
      (await call('/api/v1/trash/notes/' + ids[1], { method: 'DELETE' })).data.code,
      'NOTE_NOT_IN_TRASH',
    );

    assert.equal((await call('/api/v1/trash/notes/' + ids[2], { method: 'DELETE' })).status, 204);
    assert.equal((await call('/api/v1/trash/notes/' + ids[2] + '/restore', { method: 'POST' })).status, 404);

    // Giả lập ghi chú nằm trong Thùng rác 31 ngày rồi chạy bộ dọn tự động
    await pool.query(`UPDATE notes SET deleted_at = NOW() - INTERVAL '31 days' WHERE id = $1`, [ids[3]]);
    assert.ok((await purgeExpiredTrash(pool, withTransaction)) >= 1);
    const left = (await call('/api/v1/trash/notes')).data.items.map((n) => n.id);
    assert.deepEqual(left, [ids[0]]);

    assert.deepEqual((await call('/api/v1/trash/notes', { method: 'DELETE' })).data, { purged: 1 });
    assert.equal((await call('/api/v1/trash/notes')).data.items.length, 0);
    const me = (await call('/api/v1/users/me')).data;
    assert.equal(me.uid, uid);
    assert.deepEqual(me.stats, { activeNotes: 1, trashedNotes: 0, folders: 0 });
  },
);

test('Thay đổi qua REST xuất hiện ở /sync, sửa qua /sync thấy ở REST', { skip }, async (t) => {
  const { call, sync } = await setup(t);
  const start = (await sync(0)).data.cursor;

  const note = (await call('/api/v1/notes', { body: { title: 'Từ Postman', content: 'a' } })).data;
  const pulled = (await sync(start)).data;
  const row = pulled.pulled.find((r) => r.id === note.id);
  assert.equal(row.title, 'Từ Postman');
  assert.equal(row.version, 1);

  // Máy sửa từ version 1 qua /sync → REST thấy version 2
  const now = Date.now();
  const res = await sync(pulled.cursor, [
    {
      kind: 'note',
      id: note.id,
      baseVersion: 1,
      data: { title: 'Từ điện thoại', content: 'b', createdAt: now, updatedAt: now },
    },
  ]);
  assert.equal(res.data.results[0].status, 'applied');
  const read = (await call('/api/v1/notes/' + note.id)).data;
  assert.equal(read.title, 'Từ điện thoại');
  assert.equal(read.version, 2);

  // Xóa vĩnh viễn qua REST → máy nhận tombstone
  await call('/api/v1/notes/' + note.id, { method: 'DELETE' });
  await call('/api/v1/trash/notes/' + note.id, { method: 'DELETE' });
  const gone = (await sync(res.data.cursor)).data.pulled.find((r) => r.id === note.id);
  assert.equal(gone.purged, true);
  assert.equal(gone.content, '');
});

test('Id sai định dạng, không đăng nhập, dữ liệu của người khác', { skip }, async (t) => {
  const { call } = await setup(t);
  const other = await setup(t);
  assert.equal((await call('/api/v1/notes/abc')).status, 400);
  const note = (await call('/api/v1/notes', { body: { title: 'Riêng tư' } })).data;
  assert.equal((await other.call('/api/v1/notes/' + note.id)).status, 404, 'người khác không đọc được');
  assert.equal((await other.call('/api/v1/notes/' + note.id, { method: 'DELETE' })).status, 404);
  assert.equal(
    (await other.call('/api/v1/notes', { body: { id: note.id, title: 'Riêng tư' } })).data.code,
    'ID_TAKEN',
  );
  assert.equal((await other.call('/api/v1/notes')).data.items.length, 0);
  const anonymous = await fetch(other.base + '/api/v1/notes');
  assert.equal(anonymous.status, 401, 'chưa đăng nhập');
});
