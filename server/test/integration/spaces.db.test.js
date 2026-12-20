const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { setupDbApp, JPEG } = require('../helpers/db-app');

const DB_URL = process.env.DATABASE_URL;

test(
  'Phòng nhóm: tạo phòng, vào bằng mã, buổi + Bản tổng hợp chuẩn, thẻ, 👍, hỏi đáp, Fork, báo cáo',
  { skip: !DB_URL },
  async (t) => {
    const { call, login, people } = await setupDbApp(t, ['a', 'b', 'c']);
    const [a, b, c] = [
      (await login('a')).accessToken,
      (await login('b')).accessToken,
      (await login('c')).accessToken,
    ];

    // ----- Phòng & mã vào phòng -----
    const created = await call('/api/v1/spaces', {
      token: a,
      body: { name: 'Giải tích 2', description: 'Nhóm 7' },
    });
    assert.equal(created.status, 201);
    const space = created.data;
    assert.match(space.joinCode, /^[A-HJ-NP-Z2-9]{6}$/);
    assert.equal(space.myRole, 'host');
    assert.equal(space.isOwner, true);
    assert.equal(created.headers.get('location'), `/api/v1/spaces/${space.id}`);

    // Gõ thường, có gạch ngang vẫn vào được; vào lại lần nữa trả 200.
    const messy = `${space.joinCode.slice(0, 3).toLowerCase()}-${space.joinCode.slice(3)}`;
    const joined = await call('/api/v1/spaces/join', { token: b, body: { joinCode: messy } });
    assert.equal(joined.status, 201);
    assert.equal(joined.data.myRole, 'member');
    assert.equal(joined.data.members.length, 2);
    assert.equal(
      (await call('/api/v1/spaces/join', { token: b, body: { joinCode: space.joinCode } })).status,
      200,
    );
    const wrong = await call('/api/v1/spaces/join', { token: c, body: { joinCode: 'ZZZZZZ' } });
    assert.ok([404].includes(wrong.status) && wrong.data.code === 'INVALID_JOIN_CODE');

    // Người ngoài phòng nhận 404, không lộ phòng có tồn tại hay không.
    assert.equal((await call(`/api/v1/spaces/${space.id}`, { token: c })).data.code, 'SPACE_NOT_FOUND');
    const mine = await call('/api/v1/spaces', { token: b });
    assert.deepEqual(
      mine.data.spaces.map((s) => s.id),
      [space.id],
    );

    // ----- Buổi học & Bản tổng hợp chuẩn (chỉ host) -----
    assert.equal(
      (await call(`/api/v1/spaces/${space.id}/sessions`, { token: b, body: { title: 'Buổi 1' } })).data.code,
      'HOST_ONLY',
    );
    const ses = await call(`/api/v1/spaces/${space.id}/sessions`, {
      token: a,
      body: { title: 'Buổi 1: Tích phân bội' },
    });
    assert.equal(ses.status, 201);
    const sessionId = ses.data.id;
    const read = await call(`/api/v1/sessions/${sessionId}`, { token: b });
    assert.equal(read.headers.get('etag'), '"0"');
    assert.equal(read.data.master.markdown, '');

    const master = (version, markdown, token = a) =>
      call(`/api/v1/sessions/${sessionId}/master`, {
        token,
        method: 'PATCH',
        headers: { 'If-Match': `"${version}"` },
        body: { markdown },
      });
    const v1 = await master(0, '# Tổng hợp\n$$\\iint_D f\\,dA$$');
    assert.equal(v1.status, 200);
    assert.equal(v1.data.version, 1);
    assert.equal(v1.headers.get('etag'), '"1"');
    const stale = await master(0, 'ghi đè bản cũ');
    assert.equal(stale.status, 409);
    assert.equal(stale.data.code, 'VERSION_CONFLICT');
    assert.equal((await master(1, 'thành viên sửa', b)).data.code, 'HOST_ONLY');

    // ----- Thẻ ghi chú có ảnh, 👍, sắp xếp -----
    const photo = `${randomUUID()}.jpg`;
    assert.equal(
      (await call(`/api/v1/photos/${photo}`, { token: b, method: 'PUT', body: JPEG })).status,
      201,
    );
    const postB = await call(`/api/v1/sessions/${sessionId}/posts`, {
      token: b,
      body: { title: 'Đổi biến cực', content: `Dùng $x = r\\cos\\theta$ ![hình](${photo})` },
    });
    assert.equal(postB.status, 201);
    const postA = await call(`/api/v1/sessions/${sessionId}/posts`, {
      token: a,
      body: { content: 'Nhớ nhân Jacobian $r$' },
    });
    // Thành viên khác trong phòng xem được ảnh trong thẻ; người ngoài thì không.
    assert.equal((await call(`/api/v1/photos/${photo}`, { token: a })).status, 200);
    assert.equal((await call(`/api/v1/photos/${photo}`, { token: c })).status, 404);

    assert.equal(
      (await call(`/api/v1/posts/${postB.data.id}/vote`, { token: b, body: {} })).data.code,
      'CANNOT_VOTE_OWN_POST',
    );
    const vote = await call(`/api/v1/posts/${postB.data.id}/vote`, { token: a, body: {} });
    assert.deepEqual(vote.data, { postId: postB.data.id, voted: true, upvoteCount: 1 });
    // Đặt hẳn voted = true lần nữa thì không đếm thêm.
    assert.equal(
      (await call(`/api/v1/posts/${postB.data.id}/vote`, { token: a, body: { voted: true } })).data
        .upvoteCount,
      1,
    );

    const top = await call(`/api/v1/sessions/${sessionId}/posts?sort=top`, { token: a });
    assert.deepEqual(
      top.data.items.map((p) => p.id),
      [postB.data.id, postA.data.id],
    );
    assert.equal(top.data.items[0].votedByMe, true);
    const newest = await call(`/api/v1/sessions/${sessionId}/posts?sort=new&limit=1`, { token: a });
    assert.equal(newest.data.items[0].id, postA.data.id);
    assert.equal(newest.data.hasMore, true);
    const next = await call(
      `/api/v1/sessions/${sessionId}/posts?sort=new&limit=1&cursor=${newest.data.nextCursor}`,
      { token: a },
    );
    assert.equal(next.data.items[0].id, postB.data.id);
    assert.equal(
      (
        await call(`/api/v1/sessions/${sessionId}/posts?sort=top&cursor=${newest.data.nextCursor}`, {
          token: a,
        })
      ).data.code,
      'INVALID_CURSOR',
    );

    // Chỉ người viết sửa được thẻ.
    assert.equal(
      (await call(`/api/v1/posts/${postB.data.id}`, { token: a, method: 'PATCH', body: { title: 'x' } })).data
        .code,
      'NOT_AUTHOR',
    );

    // ----- Hỏi đáp -----
    const comment = await call(`/api/v1/posts/${postB.data.id}/comments`, {
      token: a,
      body: { content: 'Sao lại nhân thêm r?' },
    });
    assert.equal(comment.status, 201);
    const comments = await call(`/api/v1/posts/${postB.data.id}/comments`, { token: b });
    assert.equal(comments.data.items.length, 1);
    assert.equal(comments.data.items[0].author.uid, people.a.uid);

    // ----- Fork thẻ về sổ cá nhân -----
    const fork = await call(`/api/v1/posts/${postB.data.id}/fork`, { token: a, body: {} });
    assert.equal(fork.status, 201);
    assert.equal(fork.data.forkedFromPostId, postB.data.id);
    assert.match(fork.data.content, /Fork từ thẻ của Người B · Giải tích 2 › Buổi 1: Tích phân bội/);
    assert.equal(fork.headers.get('location'), `/api/v1/notes/${fork.data.id}`);
    const pulled = await call('/api/v1/sync', { token: a, body: { since: 0, changes: [] } });
    assert.ok(pulled.data.pulled.some((n) => n.id === fork.data.id && n.serverSeq > 0));
    const noteRead = await call(`/api/v1/notes/${fork.data.id}`, { token: a });
    assert.equal(noteRead.status, 200);

    // ----- Báo cáo vi phạm -----
    const report = await call('/api/v1/reports', {
      token: a,
      body: { targetType: 'post', targetId: postB.data.id, reason: 'Nội dung sai lệch' },
    });
    assert.equal(report.status, 201);
    const again = await call('/api/v1/reports', {
      token: a,
      body: { targetType: 'post', targetId: postB.data.id, reason: 'Gửi lại' },
    });
    assert.equal(again.status, 200);
    assert.equal(again.data.id, report.data.id);
    const outsider = await call('/api/v1/reports', {
      token: c,
      body: { targetType: 'post', targetId: postB.data.id, reason: 'Người ngoài' },
    });
    assert.equal(outsider.data.code, 'TARGET_NOT_FOUND');

    // ----- Rời phòng, lưu trữ -----
    assert.equal(
      (await call(`/api/v1/spaces/${space.id}/members/me`, { token: a, method: 'DELETE' })).data.code,
      'OWNER_CANNOT_LEAVE',
    );
    assert.equal(
      (await call(`/api/v1/spaces/${space.id}/members/me`, { token: b, method: 'DELETE' })).status,
      204,
    );
    assert.equal((await call(`/api/v1/spaces/${space.id}`, { token: b })).status, 404);
    // Rời phòng rồi vẫn còn ghi chú đã Fork trước đó (không phụ thuộc thẻ gốc).
    assert.equal((await call(`/api/v1/photos/${photo}`, { token: a })).status, 200);

    const archived = await call(`/api/v1/spaces/${space.id}`, { token: a, method: 'DELETE' });
    assert.equal(archived.data.isArchived, true);
    const late = await call('/api/v1/spaces/join', { token: c, body: { joinCode: space.joinCode } });
    assert.equal(late.data.code, 'SPACE_ARCHIVED');
    assert.equal(
      (await call(`/api/v1/sessions/${sessionId}/posts`, { token: a, body: { content: 'muộn' } })).data.code,
      'SPACE_ARCHIVED',
    );
  },
);
