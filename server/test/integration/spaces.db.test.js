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
    return { status: res.status, data };
  };
  const login = async (n) =>
    (await call('/api/v1/auth/google', { body: { idToken: `token-${n}-${run}` } })).data.accessToken;
  const [a, b, c] = [await login('a'), await login('b'), await login('c')];
  return { call, people, a, b, c };
}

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
