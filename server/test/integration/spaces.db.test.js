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
  const call = async (path, { token, body, method = body ? 'POST' : 'GET', contentType } = {}) => {
    const res = await fetch(base + path, {
      method,
      headers: {
        ...(body && !Buffer.isBuffer(body) && { 'Content-Type': 'application/json' }),
        ...(body && Buffer.isBuffer(body) && { 'Content-Type': contentType || 'image/jpeg' }),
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
    return { status: res.status, data };
  };
  const login = async (n) =>
    (await call('/api/v1/auth/google', { body: { idToken: `token-${n}-${run}` } })).data.accessToken;
  const [a, b, c] = [await login('a'), await login('b'), await login('c')];
  return { call, people, a, b, c, pool };
}

test('Mỗi người một ghi chú riêng, thu hồi, tổng hợp và đóng buổi', { skip: !DB_URL }, async (t) => {
  const { call, people, a, b, c, pool } = await setup(t);
  const room = (await call('/api/v1/spaces', { token: a, body: { name: 'Sổ nhóm' } })).data;
  await call('/api/v1/spaces/join', { token: b, body: { joinCode: room.joinCode } });
  const sessionId = (await call('/api/v1/spaces', { token: a })).data.spaces[0].openSessions[0].id;
  const url = '/api/v1/sessions/' + sessionId;
  const read = async (token) => (await call(url, { token })).data;
  const link = (token, noteId, visibility, previousId) =>
    call(url + '/notebook', { method: 'PUT', token, body: { noteId, visibility, previousId } });
  const create = async (title) =>
    (await call('/api/v1/notes', { token: b, body: { title, content: 'PRIVATE-ORIGINAL deadline 17' } })).data
      .id;
  const n = await create('PRIVATE-TITLE'),
    other = await create('Other');
  assert.equal((await link(c, n)).status, 404);
  assert.equal((await link(a, n)).status, 404);
  const created = await link(b, n);
  assert.equal(created.status, 200);
  const id = created.data.notebook.id;
  assert.equal((await link(b, other)).status, 409);
  assert.equal((await read(a)).posts.length, 0);
  assert.equal((await read(b)).notebook.visibility, 'private');
  assert.equal((await call('/api/v1/notebook-links/' + n, { token: b })).data.links[0].sessionId, sessionId);
  assert.equal((await call('/api/v1/notebook-links/' + n, { token: a })).data.links.length, 0);
  // Dấu nhóm ở danh sách ghi chú: chỉ ghi chú của mình, đúng phòng, biết đã cho cả phòng xem chưa.
  const rooms = async (token) => (await call('/api/v1/notebook-links', { token })).data.links;
  const badge = { noteId: n, spaceId: room.id, spaceName: 'Sổ nhóm' };
  assert.deepEqual(await rooms(b), [{ ...badge, isPrivate: true }]);
  assert.deepEqual([await rooms(a), await rooms(c)], [[], []]);
  const tools = require('../../src/agents/tools');
  const readAI = async () =>
    (
      await tools.execute({ name: 'read_session_posts', args: { sessionId } }, ['read_session_posts'], {
        db: pool,
        uid: people.a.uid,
        sessionId,
        summarizeOnly: async () => '["Hạn là ngày 17."]',
      })
    ).response;
  assert.equal((await readAI()).posts.length, 0);
  assert.equal((await link(b, n, 'ai', id)).status, 200);
  const restricted = await read(a);
  assert.equal(restricted.posts[0].visibility, 'ai');
  assert.ok(!JSON.stringify(restricted).includes('PRIVATE'));
  assert.ok(!JSON.stringify(restricted).includes(n));
  const ai = await readAI();
  assert.equal(ai.posts[0].content, 'Hạn là ngày 17.');
  assert.ok(!JSON.stringify(ai).includes('PRIVATE'));
  const post = '/api/v1/posts/' + id;
  assert.equal((await call(post + '/comments', { token: a })).status, 404);
  assert.equal((await call(post + '/fork', { token: a, method: 'POST' })).status, 404);
  await link(b, n, 'room', id);
  assert.deepEqual(await rooms(b), [{ ...badge, isPrivate: false }]);
  assert.equal((await call(post + '/comments', { token: a, body: { content: 'Cảm ơn' } })).status, 201);
  assert.equal((await call(post + '/vote', { token: a, method: 'POST' })).status, 404);
  assert.equal((await read(a)).posts[0].title, 'PRIVATE-TITLE');
  const change = (content) =>
    pool.query('UPDATE notes SET content=$1,version=version+1 WHERE id=$2', [content, n]);
  const prev = (await read(a)).posts[0].revision;
  await change('Đã sửa');
  const publish = (revision) =>
    call(url + '/master', {
      token: a,
      method: 'PATCH',
      body: {
        masterMarkdown: '',
        readIds: [id],
        readVersions: { [id]: revision },
        review: [{ topic: 'Kiến thức', choice: 0, options: [{ text: 'Tóm tắt', sourceIds: [id] }] }],
      },
    });
  assert.equal((await publish(prev)).status, 409);
  assert.equal((await publish((await read(a)).posts[0].revision)).status, 200);
  assert.equal((await read(a)).posts[0].content, 'Đã sửa');
  assert.equal((await call(post + '/fork', { token: a, method: 'POST' })).status, 201);
  await call(url, { method: 'PATCH', token: a, body: { isClosed: true } });
  await change('Sau khi đóng');
  assert.equal((await read(a)).posts[0].content, 'Đã sửa');
  assert.equal((await link(b, n, 'private', id)).status, 200);
  assert.equal((await read(a)).posts.length, 0);
  assert.equal((await link(b, n, 'room', id)).status, 409);
  await call(url, { method: 'PATCH', token: a, body: { isClosed: false } });
  const next = await link(b, other, 'private', id);
  assert.notEqual(next.data.notebook.id, id);
  assert.equal((await call('/api/v1/notes/' + n, { token: b })).data.content, 'Sau khi đóng');
  await link(b, other, 'room', next.data.notebook.id);
  await pool.query('UPDATE notes SET is_deleted=TRUE WHERE id=$1', [other]);
  assert.equal((await read(b)).notebook, null);
  await pool.query('UPDATE notes SET is_deleted=FALSE WHERE id=$1', [other]);
  assert.equal((await read(a)).posts.length, 0);
  assert.equal((await link(b, other, 'room')).status, 200);
  assert.deepEqual(
    (await rooms(b)).map((r) => r.noteId),
    [other],
  );
  await call('/api/v1/spaces/' + room.id + '/members/me', { token: b, method: 'DELETE' });
  assert.deepEqual(await rooms(b), []);
  assert.equal((await read(a)).posts.length, 0);
  assert.equal((await call('/api/v1/notes/' + other, { token: b })).status, 200);
});

test('Đóng góp riêng, duyệt từng ý và kiểm tra nguồn', { skip: !DB_URL }, async (t) => {
  const { call, a, b } = await setup(t);
  const room = (await call('/api/v1/spaces', { token: a, body: { name: 'NT118' } })).data;
  await call('/api/v1/spaces/join', { token: b, body: { joinCode: room.joinCode } });
  const list = (await call('/api/v1/spaces', { token: b })).data.spaces;
  const url = '/api/v1/sessions/' + list[0].openSessions[0].id;
  const sourceNoteId = randomUUID();
  const post = (await call(url + '/posts', { token: b, body: { content: 'Ngày 15', sourceNoteId } })).data;
  const other = (await call(url + '/posts', { token: a, body: { content: 'Ngày 16' } })).data;
  const read = async (token) => (await call(url, { token })).data;
  assert.equal((await read(b)).posts.find((p) => p.id === post.id).sourceNoteId, sourceNoteId);
  assert.ok(!JSON.stringify(await read(a)).includes(sourceNoteId));
  const item = {
    topic: 'Hạn nộp',
    options: [
      { text: 'Ngày 15', sourceIds: [post.id] },
      { text: 'Ngày 16', sourceIds: [other.id] },
    ],
  };
  const publish = (choice, token = a, options = item.options) =>
    call(url + '/master', {
      method: 'PATCH',
      token,
      body: { masterMarkdown: 'ignore', review: [{ ...item, options, choice }] },
    });
  assert.equal((await publish(0, b)).status, 403);
  assert.equal((await publish(0, a, [{ text: 'Fake', sourceIds: [randomUUID()] }])).status, 409);
  const stale = await call(url + '/master', {
    method: 'PATCH',
    token: a,
    body: { masterMarkdown: '', review: [{ ...item, choice: 1 }], readIds: [post.id] },
  });
  assert.equal(stale.status, 409);
  assert.equal((await publish(-1)).status, 200);
  assert.match((await read(b)).session.masterMarkdown, /Chưa xác định/);
  assert.equal((await publish(1)).status, 200);
  const session = (await read(b)).session;
  assert.equal(session.review[0].choice, 1);
  assert.match(session.masterMarkdown, /Ngày 16/);
  assert.doesNotMatch(session.masterMarkdown, /Ngày 15/);
});
test(
  'Phòng/Buổi: tạo phòng, join bằng mã 6 ký tự, thẻ, upvote, comment, master, fork & sync, báo cáo',
  { skip: !DB_URL },
  async (t) => {
    const { call, people, a, b, c } = await setup(t);

    // 1. A tạo phòng, kiểm tra joinCode 6 ký tự
    const created = await call('/api/v1/spaces', {
      token: a,
      body: { name: 'NT118 Nhóm 1', description: 'Ghi chú bài giảng' },
    });
    assert.equal(created.status, 201);
    const spaceId = created.data.id;
    const joinCode = created.data.joinCode;
    assert.equal(joinCode.length, 6);
    assert.equal(created.data.myRole, 'host');
    assert.equal(created.data.sessionCount, 1);

    // 2. Người lạ C không xem được phòng
    const strangerGet = await call(`/api/v1/spaces/${spaceId}`, { token: c });
    assert.equal(strangerGet.status, 404);

    // 3. B vào phòng bằng mã (chữ thường vẫn khớp)
    const joined = await call('/api/v1/spaces/join', {
      token: b,
      body: { joinCode: joinCode.toLowerCase() },
    });
    assert.equal(joined.status, 200);
    assert.equal(joined.data.myRole, 'member');
    assert.equal(joined.data.memberCount, 2);

    // 4. A tạo buổi học
    const sessionRes = await call(`/api/v1/spaces/${spaceId}/sessions`, {
      token: a,
      body: { title: 'Buổi 1: Kiến trúc Offline-first' },
    });
    assert.equal(sessionRes.status, 201);
    const sessionId = sessionRes.data.id;

    // 5. B thả thẻ ghi chú
    const postRes = await call(`/api/v1/sessions/${sessionId}/posts`, {
      token: b,
      body: { title: 'Công thức Room', content: 'Chuẩn hóa $$a^2 + b^2 = c^2$$' },
    });
    assert.equal(postRes.status, 201);
    const postId = postRes.data.id;

    // 6. A upvote rồi hủy vote
    const vote1 = await call(`/api/v1/posts/${postId}/vote`, { token: a, method: 'POST' });
    assert.equal(vote1.status, 200);
    assert.deepEqual(vote1.data, { voted: true, upvoteCount: 1 });

    const vote2 = await call(`/api/v1/posts/${postId}/vote`, { token: a, method: 'POST' });
    assert.equal(vote2.status, 200);
    assert.deepEqual(vote2.data, { voted: false, upvoteCount: 0 });

    // 7. A bình luận dưới thẻ của B
    const cmt = await call(`/api/v1/posts/${postId}/comments`, {
      token: a,
      body: { content: 'Chỗ này rõ lắm!' },
    });
    assert.equal(cmt.status, 201);
    const listCmt = await call(`/api/v1/posts/${postId}/comments`, { token: b });
    assert.equal(listCmt.status, 200);
    assert.equal(listCmt.data.comments.length, 1);

    // 8. B (member) không sửa được master_markdown; A (host) sửa được
    const bMaster = await call(`/api/v1/sessions/${sessionId}/master`, {
      token: b,
      method: 'PATCH',
      body: { masterMarkdown: 'B không được sửa' },
    });
    assert.equal(bMaster.status, 403);

    const aMaster = await call(`/api/v1/sessions/${sessionId}/master`, {
      token: a,
      method: 'PATCH',
      body: { masterMarkdown: '# Tổng hợp buổi 1\n\nNội dung chốt.' },
    });
    assert.equal(aMaster.status, 200);
    assert.match(aMaster.data.masterMarkdown, /Tổng hợp buổi 1/);

    // 9. A Fork thẻ của B về sổ cá nhân -> /api/v1/sync kéo được bài đó
    const forked = await call(`/api/v1/posts/${postId}/fork`, { token: a, method: 'POST' });
    assert.equal(forked.status, 201);
    const synced = await call('/api/v1/sync', { token: a, body: { since: 0, changes: [] } });
    assert.equal(synced.status, 200);
    const pulledNote = synced.data.pulled.find((x) => x.kind === 'note' && x.id === forked.data.noteId);
    assert.ok(pulledNote, 'Ghi chú Fork phải xuất hiện trong /sync của A');
    assert.equal(pulledNote.title, 'Công thức Room');

    // 10. B Fork bản tổng hợp chuẩn
    const forkedMaster = await call(`/api/v1/sessions/${sessionId}/fork-master`, {
      token: b,
      method: 'POST',
    });
    assert.equal(forkedMaster.status, 201);
    const bSync = await call('/api/v1/sync', { token: b, body: { since: 0, changes: [] } });
    assert.ok(bSync.data.pulled.find((x) => x.kind === 'note' && x.id === forkedMaster.data.noteId));

    // 11. B báo cáo thẻ vi phạm
    const report = await call('/api/v1/reports', {
      token: b,
      body: { targetType: 'post', targetId: postId, reason: 'Kiểm tra luồng báo cáo' },
    });
    assert.equal(report.status, 201);
    assert.equal(report.data.status, 'pending');

    // 12. C (người lạ) không báo cáo được thẻ không thấy
    const strangerReport = await call('/api/v1/reports', {
      token: c,
      body: { targetType: 'post', targetId: postId, reason: 'Người lạ thử' },
    });
    assert.equal(strangerReport.status, 404);

    // 13. A xóa phòng khi chỉ còn mình? Không, đang còn B nên A rời phải báo 409 LAST_HOST
    const leaveLastHost = await call(`/api/v1/spaces/${spaceId}/members/me`, {
      token: a,
      method: 'DELETE',
    });
    assert.equal(leaveLastHost.status, 409);

    // B tự rời phòng thành công
    const bLeave = await call(`/api/v1/spaces/${spaceId}/members/me`, {
      token: b,
      method: 'DELETE',
    });
    assert.equal(bLeave.status, 204);
    assert.equal((await call(`/api/v1/spaces/${spaceId}`, { token: b })).status, 404);

    // Kiểm tra tên thành viên không rò rỉ
    const finalSpace = await call(`/api/v1/spaces/${spaceId}`, { token: a });
    assert.equal(finalSpace.data.members.length, 1);
    assert.equal(finalSpace.data.members[0].uid, people.a.uid);
  },
);

test(
  'Phòng/Buổi: đóng/mở lại buổi (is_closed) và quyền tải ghi âm (.m4a) giữa thành viên cùng phòng',
  { skip: !DB_URL },
  async (t) => {
    const { call, a, b, c } = await setup(t);

    // A tạo phòng, B tham gia, C là người lạ
    const created = await call('/api/v1/spaces', {
      token: a,
      body: { name: 'NT118 Audio & Close', description: 'Test đóng buổi và audio' },
    });
    assert.equal(created.status, 201);
    const spaceId = created.data.id;
    const joinRes = await call('/api/v1/spaces/join', {
      token: b,
      body: { joinCode: created.data.joinCode },
    });
    assert.equal(joinRes.status, 200);

    const sessionRes = await call(`/api/v1/spaces/${spaceId}/sessions`, {
      token: a,
      body: { title: 'Buổi 2: Ghi âm & chốt buổi' },
    });
    assert.equal(sessionRes.status, 201);
    const sessionId = sessionRes.data.id;
    assert.equal(sessionRes.data.isClosed, false);

    // A tải file M4A tối thiểu hợp lệ (header 'ftyp' ở byte 4..7) và đăng thẻ tham chiếu audio
    const audioId = `${randomUUID()}.m4a`;
    const m4aBytes = Buffer.from([
      0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x4d, 0x34, 0x41, 0x20, 0x00, 0x00, 0x00, 0x00,
    ]);
    const upload = await call(`/api/v1/audio/${audioId}`, {
      token: a,
      method: 'PUT',
      body: m4aBytes,
      contentType: 'audio/mp4',
    });
    assert.equal(upload.status, 201);

    const audioPost = await call(`/api/v1/sessions/${sessionId}/posts`, {
      token: a,
      body: { title: 'Đoạn thầy dặn', content: `[🎤 Ghi âm 0:05](audio/${audioId})` },
    });
    assert.equal(audioPost.status, 201);

    // Thành viên B cùng phòng tải được audio (200); người lạ C bị chặn (404)
    const bAudio = await call(`/api/v1/audio/${audioId}`, { token: b });
    assert.equal(bAudio.status, 200);
    const cAudio = await call(`/api/v1/audio/${audioId}`, { token: c });
    assert.equal(cAudio.status, 404);
    assert.equal(cAudio.data.code, 'AUDIO_MISSING');

    // Member B không được đóng buổi
    const bClose = await call(`/api/v1/sessions/${sessionId}`, {
      token: b,
      method: 'PATCH',
      body: { isClosed: true },
    });
    assert.equal(bClose.status, 403);
    assert.equal(bClose.data.code, 'FORBIDDEN');

    // Host A đóng buổi -> isClosed = true, closedAt != null
    const aClose = await call(`/api/v1/sessions/${sessionId}`, {
      token: a,
      method: 'PATCH',
      body: { isClosed: true },
    });
    assert.equal(aClose.status, 200);
    assert.equal(aClose.data.isClosed, true);
    assert.ok(aClose.data.closedAt);

    // Buổi đã đóng: thành viên B không thể thả thêm thẻ mới
    const postAfterClose = await call(`/api/v1/sessions/${sessionId}/posts`, {
      token: b,
      body: { title: 'Thẻ trễ', content: 'Không được phép đăng' },
    });
    assert.equal(postAfterClose.status, 403);
    assert.equal(postAfterClose.data.code, 'SESSION_CLOSED');

    // Host vẫn cập nhật được bản tổng hợp chuẩn và mở lại buổi được
    const masterAfterClose = await call(`/api/v1/sessions/${sessionId}/master`, {
      token: a,
      method: 'PATCH',
      body: { masterMarkdown: '# Biên bản đã chốt' },
    });
    assert.equal(masterAfterClose.status, 200);
    assert.equal(masterAfterClose.data.isClosed, true);

    const reopen = await call(`/api/v1/sessions/${sessionId}`, {
      token: a,
      method: 'PATCH',
      body: { isClosed: false },
    });
    assert.equal(reopen.status, 200);
    assert.equal(reopen.data.isClosed, false);
    assert.equal(reopen.data.closedAt, null);

    // Mở lại rồi thì B thả thẻ được
    const postAfterReopen = await call(`/api/v1/sessions/${sessionId}/posts`, {
      token: b,
      body: { title: 'Bổ sung', content: 'Đã mở lại buổi' },
    });
    assert.equal(postAfterReopen.status, 201);
  },
);

test(
  'Liên kết Thư mục ↔ Phòng và Ghi chú ↔ Buổi: cô lập theo người dùng, tự gỡ khi xóa thư mục hoặc rời phòng',
  { skip: !DB_URL },
  async (t) => {
    const { call, a, b, c } = await setup(t);
    const room = (await call('/api/v1/spaces', { token: a, body: { name: 'NT118' } })).data;
    await call('/api/v1/spaces/join', { token: b, body: { joinCode: room.joinCode } });
    const sessionId = room.openSessions[0].id;

    // Tạo thư mục cá nhân qua /api/v1/sync cho A và B
    const folderA = randomUUID();
    const folderA2 = randomUUID();
    const folderB = randomUUID();
    const now = Date.now();
    const pushFolder = (token, id, name, deleted = false, baseVersion = 0) =>
      call('/api/v1/sync', {
        token,
        body: {
          since: 0,
          changes: [
            {
              kind: 'folder',
              id,
              baseVersion,
              deleted,
              data: { name, colorHex: '#1D4FC4', createdAt: now, updatedAt: now },
            },
          ],
        },
      });
    assert.equal((await pushFolder(a, folderA, 'NT118 của A')).status, 200);
    assert.equal((await pushFolder(a, folderA2, 'Di động A')).status, 200);
    assert.equal((await pushFolder(b, folderB, 'NT118 của B')).status, 200);

    // Không được gắn thư mục của người khác hoặc người không thuộc phòng
    assert.equal(
      (
        await call(`/api/v1/spaces/${room.id}/folder`, {
          method: 'PUT',
          token: a,
          body: { folderId: folderB },
        })
      ).status,
      404,
    );
    assert.equal(
      (
        await call(`/api/v1/spaces/${room.id}/folder`, {
          method: 'PUT',
          token: c,
          body: { folderId: folderA },
        })
      ).status,
      404,
    );

    // A và B mỗi người gắn thư mục riêng
    assert.equal(
      (
        await call(`/api/v1/spaces/${room.id}/folder`, {
          method: 'PUT',
          token: a,
          body: { folderId: folderA },
        })
      ).status,
      200,
    );
    assert.equal(
      (
        await call(`/api/v1/spaces/${room.id}/folder`, {
          method: 'PUT',
          token: b,
          body: { folderId: folderB },
        })
      ).status,
      200,
    );

    // Kiểm tra ánh xạ tách biệt theo từng tài khoản trên cả listSpaces, getSpace, getSession, space-folder-links
    assert.equal((await call('/api/v1/spaces', { token: a })).data.spaces[0].linkedFolderId, folderA);
    assert.equal((await call('/api/v1/spaces', { token: b })).data.spaces[0].linkedFolderId, folderB);
    assert.ok(
      !JSON.stringify((await call(`/api/v1/spaces/${room.id}`, { token: a })).data).includes(folderB),
    );
    assert.equal((await call(`/api/v1/sessions/${sessionId}`, { token: b })).data.linkedFolderId, folderB);
    assert.equal((await call('/api/v1/space-folder-links', { token: a })).data.links[0].folderId, folderA);

    // A đổi liên kết sang folderA2 không ảnh hưởng B
    await call(`/api/v1/spaces/${room.id}/folder`, { method: 'PUT', token: a, body: { folderId: folderA2 } });
    assert.equal((await call('/api/v1/spaces', { token: a })).data.spaces[0].linkedFolderId, folderA2);
    assert.equal((await call('/api/v1/spaces', { token: b })).data.spaces[0].linkedFolderId, folderB);

    // Xóa mềm thư mục folderA2 -> tự gỡ ánh xạ của A, không xóa phòng/buổi
    await pushFolder(a, folderA2, 'Di động A', true, 1);
    assert.equal((await call('/api/v1/spaces', { token: a })).data.spaces[0].linkedFolderId, null);
    assert.equal((await call('/api/v1/space-folder-links', { token: a })).data.links.length, 0);

    // Kiểm tra trạng thái notebook-links (hasMaster, masterVersion, spaceId) và myNoteId trong getSpace
    const noteB = (
      await call('/api/v1/notes', { token: b, body: { title: 'Bài B', content: 'Room Database' } })
    ).data.id;
    await call(`/api/v1/sessions/${sessionId}/notebook`, {
      method: 'PUT',
      token: b,
      body: { noteId: noteB, visibility: 'private' },
    });
    const detailB = (await call(`/api/v1/spaces/${room.id}`, { token: b })).data;
    const detailA = (await call(`/api/v1/spaces/${room.id}`, { token: a })).data;
    assert.equal(detailB.sessions.find((s) => s.id === sessionId).myNoteId, noteB);
    assert.equal(detailA.sessions.find((s) => s.id === sessionId).myNoteId, null);

    let nbLinks = (await call(`/api/v1/notebook-links/${noteB}`, { token: b })).data.links;
    assert.equal(nbLinks[0].spaceId, room.id);
    assert.equal(nbLinks[0].hasMaster, false);

    await call(`/api/v1/sessions/${sessionId}/master`, {
      method: 'PATCH',
      token: a,
      body: { masterMarkdown: '# Bản chung đã chốt' },
    });
    nbLinks = (await call(`/api/v1/notebook-links/${noteB}`, { token: b })).data.links;
    assert.equal(nbLinks[0].hasMaster, true);
    assert.equal(nbLinks[0].masterVersion, 1);

    // B rời phòng -> tự gỡ cả space_folder_links lẫn liên kết buổi, nhưng thư mục và ghi chú của B vẫn còn
    assert.equal(
      (await call(`/api/v1/spaces/${room.id}/members/me`, { method: 'DELETE', token: b })).status,
      204,
    );
    assert.equal((await call('/api/v1/space-folder-links', { token: b })).data.links.length, 0);
    assert.equal((await call(`/api/v1/notes/${noteB}`, { token: b })).status, 200);
  },
);
