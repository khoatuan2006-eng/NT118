const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { setupDbApp, JPEG, eventually } = require('../helpers/db-app');

const DB_URL = process.env.DATABASE_URL;
const enc = encodeURIComponent;

test(
  'Web Admin: phân quyền, khóa tài khoản, kiểm duyệt báo cáo, dọn dung lượng, giám sát AI, @Skill',
  { skip: !DB_URL },
  async (t) => {
    const { call, login, people, pool, run } = await setupDbApp(t, ['a', 'b', 'c', 'd'], (p) => ({
      adminEmails: [p.a.email.toUpperCase()], // so khớp không phân biệt hoa thường
    }));
    const la = await login('a');
    const lb = await login('b');
    assert.equal(la.user.role, 'admin');
    assert.equal(lb.user.role, 'user');
    assert.ok(!('isLocked' in lb.user));
    const [a, b, c, d] = [
      la.accessToken,
      lb.accessToken,
      (await login('c')).accessToken,
      (await login('d')).accessToken,
    ];
    const admin = (path, opts = {}) => call(`/api/v1/admin${path}`, { token: a, ...opts });

    // ----- Phân quyền: cả nhánh /admin chặn người thường (kể cả đường dẫn không tồn tại) -----
    assert.equal((await call('/api/v1/admin/stats/overview')).status, 401);
    assert.equal((await call('/api/v1/admin/stats/overview', { token: b })).data.code, 'ADMIN_ONLY');
    assert.equal((await call('/api/v1/admin/khong-co', { token: b })).status, 403);
    assert.equal((await admin('/khong-co')).status, 404);
    assert.equal((await admin('/me')).data.email, people.a.email);

    // ----- Dữ liệu mẫu: B lập phòng, C và D vào; ghi chú riêng của B có ảnh -----
    const space = (await call('/api/v1/spaces', { token: b, body: { name: `Phòng kiểm duyệt ${run}` } }))
      .data;
    for (const tk of [c, d])
      await call('/api/v1/spaces/join', { token: tk, body: { joinCode: space.joinCode } });
    const sessionId = (
      await call(`/api/v1/spaces/${space.id}/sessions`, { token: b, body: { title: 'Họp 1' } })
    ).data.id;
    const postPhoto = `${randomUUID()}.jpg`;
    const notePhoto = `${randomUUID()}.jpg`;
    for (const name of [postPhoto, notePhoto]) {
      assert.equal(
        (await call(`/api/v1/photos/${name}`, { token: b, method: 'PUT', body: JPEG })).status,
        201,
      );
    }
    const post = (
      await call(`/api/v1/sessions/${sessionId}/posts`, {
        token: b,
        body: { title: 'Thẻ vi phạm', content: `Quảng cáo ![](${postPhoto})` },
      })
    ).data;
    const comment = (
      await call(`/api/v1/posts/${post.id}/comments`, { token: c, body: { content: 'Bình luận' } })
    ).data;
    const privateNote = await call('/api/v1/notes', {
      token: b,
      body: { title: 'Nhật ký', content: `Nội dung riêng tư của B ![](${notePhoto})` },
    });
    assert.equal(privateNote.status, 201);
    const report = (target, targetId, tk, reason = 'Spam quảng cáo') =>
      call('/api/v1/reports', { token: tk, body: { targetType: target, targetId, reason } });
    const r1 = (await report('post', post.id, c)).data;
    const r2 = (await report('post', post.id, d)).data;
    const r3 = (await report('comment', comment.id, d, 'Lạc đề')).data;

    // ----- 1. Tổng quan -----
    const overview = await admin('/stats/overview?days=7');
    assert.equal(overview.status, 200);
    assert.equal(overview.data.series.length, 7);
    assert.ok(overview.data.kpis.totalUsers >= 4);
    assert.ok(overview.data.kpis.pendingReports >= 3);
    assert.ok(overview.data.kpis.photoBytes >= JPEG.length * 2);
    assert.equal((await admin('/stats/overview?days=30')).data.series.length, 30);
    assert.equal((await admin('/stats/overview?days=9')).status, 400);

    // ----- 2. Người dùng: tìm kiếm, chi tiết (không lộ nội dung ghi chú) -----
    const found = await admin(`/users?q=${enc(people.b.email)}`);
    assert.equal(found.data.items.length, 1);
    assert.equal(found.data.items[0].usage.notes, 1);
    assert.equal(found.data.items[0].usage.spaces, 1);
    const firstPage = await admin(`/users?q=${enc(run)}&limit=2`);
    const secondPage = await admin(`/users?q=${enc(run)}&limit=2&cursor=${firstPage.data.nextCursor}`);
    assert.equal(firstPage.data.items.length + secondPage.data.items.length, 4);
    assert.equal((await admin(`/users?q=${enc(run)}&role=admin`)).data.items.length, 1);

    const detail = await admin(`/users/${enc(people.b.uid)}`);
    assert.equal(detail.data.usage.activeNotes, 1);
    assert.equal(detail.data.usage.spacesOwned, 1);
    assert.equal(detail.data.usage.photos, 2);
    assert.ok(detail.data.sessions.length >= 1);
    assert.ok(!JSON.stringify(detail.data).includes('riêng tư'), 'Admin không được thấy nội dung ghi chú');
    assert.equal((await admin('/users/khong-co')).data.code, 'USER_NOT_FOUND');

    // ----- Khóa / mở khóa: hiệu lực ngay, kể cả access token còn hạn -----
    const self = await admin(`/users/${enc(people.a.uid)}`, { method: 'PATCH', body: { role: 'user' } });
    assert.equal(self.data.code, 'CANNOT_MODIFY_SELF');
    const locked = await admin(`/users/${enc(people.b.uid)}`, {
      method: 'PATCH',
      body: { locked: true, lockedReason: 'Spam' },
    });
    assert.equal(locked.status, 200);
    assert.equal(locked.data.isLocked, true);
    assert.equal(locked.data.lockedReason, 'Spam');
    assert.ok(locked.data.revokedSessions >= 1);
    assert.equal(locked.data.sessions.length, 0);
    assert.equal((await call('/api/v1/spaces', { token: b })).data.code, 'ACCOUNT_LOCKED');
    assert.equal(
      (await call('/api/v1/auth/refresh', { body: { refreshToken: lb.refreshToken } })).data.code,
      'ACCOUNT_LOCKED',
    );
    assert.equal((await login('b')).data.code, 'ACCOUNT_LOCKED');
    const unlocked = await admin(`/users/${enc(people.b.uid)}`, { method: 'PATCH', body: { locked: false } });
    assert.equal(unlocked.data.isLocked, false);
    assert.equal(unlocked.data.lockedReason, null);
    const b2 = (await login('b')).accessToken;
    assert.equal((await call('/api/v1/spaces', { token: b2 })).status, 200);

    // Cấp rồi thu quyền Admin: requireAdmin đọc DB mỗi lần nên thu quyền có hiệu lực ngay.
    await admin(`/users/${enc(people.c.uid)}`, { method: 'PATCH', body: { role: 'admin' } });
    assert.equal((await call('/api/v1/admin/me', { token: c })).status, 200);
    await admin(`/users/${enc(people.c.uid)}`, { method: 'PATCH', body: { role: 'user' } });
    assert.equal((await call('/api/v1/admin/me', { token: c })).data.code, 'ADMIN_ONLY');

    const revoked = await admin(`/users/${enc(people.d.uid)}/sessions`, { method: 'DELETE' });
    assert.ok(revoked.data.revoked >= 1);

    // ----- 3. Phòng nhóm & kiểm duyệt -----
    const spaces = await admin(`/spaces?q=${enc(run)}`);
    assert.equal(spaces.data.items.length, 1);
    assert.equal(spaces.data.items[0].memberCount, 3);
    assert.equal(spaces.data.items[0].pendingReports, 3);
    assert.equal(spaces.data.items[0].owner.email, people.b.email);
    const spaceDetail = await admin(`/spaces/${space.id}`);
    assert.equal(spaceDetail.data.sessions[0].posts, 1);
    assert.ok(
      !JSON.stringify(spaceDetail.data.sessions).includes('Quảng cáo'),
      'Chỉ xem nội dung qua báo cáo',
    );

    const lockSpace = await admin(`/spaces/${space.id}`, {
      method: 'PATCH',
      body: { locked: true, lockedReason: 'Đang điều tra' },
    });
    assert.equal(lockSpace.data.isLocked, true);
    assert.equal(
      (await call(`/api/v1/sessions/${sessionId}/posts`, { token: b2, body: { content: 'thêm' } })).data.code,
      'SPACE_LOCKED',
    );
    await admin(`/spaces/${space.id}`, { method: 'PATCH', body: { locked: false } });

    const queue = await admin(`/reports?spaceId=${space.id}`);
    assert.deepEqual(
      queue.data.items.map((r) => r.id),
      [r1.id, r2.id, r3.id],
    );
    const first = queue.data.items[0];
    assert.equal(first.target.content, `Quảng cáo ![](${postPhoto})`);
    assert.equal(first.target.author.uid, people.b.uid);
    assert.deepEqual(first.target.photos, [postPhoto]);
    assert.equal(first.pendingSameTarget, 2);
    const img = await admin(`/reports/${r1.id}/photos/${postPhoto}`);
    assert.equal(img.status, 200);
    assert.equal(img.headers.get('content-type'), 'image/jpeg');
    assert.equal((await admin(`/reports/${r1.id}/photos/${notePhoto}`)).status, 404);

    const removed = await admin(`/reports/${r1.id}`, {
      method: 'PATCH',
      body: { status: 'resolved', action: 'remove_content', note: 'Gỡ thẻ quảng cáo' },
    });
    assert.equal(removed.data.affected, 2);
    assert.equal(removed.data.report.status, 'resolved');
    assert.equal(removed.data.report.target.removed, true);
    assert.equal(
      (await admin(`/reports/${r2.id}`, { method: 'PATCH', body: { status: 'dismissed' } })).status,
      409,
    );
    assert.equal((await call(`/api/v1/sessions/${sessionId}/posts`, { token: c })).data.items.length, 0);

    const badDismiss = await admin(`/reports/${r3.id}`, {
      method: 'PATCH',
      body: { status: 'dismissed', action: 'remove_content' },
    });
    assert.equal(badDismiss.status, 400);
    const dismissed = await admin(`/reports/${r3.id}`, { method: 'PATCH', body: { status: 'dismissed' } });
    assert.equal(dismissed.data.report.action, 'none');
    const resolvedList = await admin(`/reports?status=resolved&spaceId=${space.id}`);
    assert.equal(resolvedList.data.items.length, 2);

    // ----- 4. Dung lượng & dọn ảnh mồ côi -----
    const summary = await admin('/storage/summary');
    assert.ok(summary.data.photos.count >= 2);
    assert.equal(summary.data.notes.trashDays, 30);
    assert.ok(summary.data.tables.some((tb) => tb.name === 'photos'));

    // Ảnh mồ côi đã cũ của D; ảnh trong ghi chú của B cũng cũ nhưng còn được tham chiếu nên phải giữ.
    const orphan = `${randomUUID()}.jpg`;
    await pool.query(
      `INSERT INTO photos (owner_uid, name, bytes, size_bytes, created_at)
       VALUES ($1, $2, $3, $4, NOW() - INTERVAL '10 days')`,
      [people.d.uid, orphan, JPEG, JPEG.length],
    );
    await pool.query(`UPDATE photos SET created_at = NOW() - INTERVAL '10 days' WHERE name = $1`, [
      notePhoto,
    ]);
    const dry = await admin('/storage/cleanup-orphan-photos', { body: { olderThanDays: 7 } });
    assert.equal(dry.data.dryRun, true);
    assert.ok(dry.data.photos >= 1);
    const still = await pool.query('SELECT 1 FROM photos WHERE name = $1', [orphan]);
    assert.equal(still.rowCount, 1, 'dryRun không được xóa');
    const cleaned = await admin('/storage/cleanup-orphan-photos', {
      body: { dryRun: false, olderThanDays: 7 },
    });
    assert.ok(cleaned.data.photos >= 1);
    assert.equal((await pool.query('SELECT 1 FROM photos WHERE name = $1', [orphan])).rowCount, 0);
    assert.equal((await pool.query('SELECT 1 FROM photos WHERE name = $1', [notePhoto])).rowCount, 1);
    const purge = await admin('/storage/purge-expired-trash', { body: {} });
    assert.equal(purge.data.trashDays, 30);

    // ----- 5. Giám sát AI & @Skill -----
    const agent = await call('/api/v1/ai/agent/run', {
      token: d,
      body: { message: 'Tổng hợp buổi họp', sessionId },
    });
    assert.equal(agent.status, 200);
    assert.deepEqual(
      agent.data.steps.map((s) => s.tool),
      ['search_notes', 'get_space_digest'],
    );
    assert.match(agent.data.reply, /Chế độ thử/);
    assert.equal(
      (await call('/api/v1/ai/agent/run', { token: d, body: { message: 'x', sessionId: randomUUID() } })).data
        .code,
      'SESSION_NOT_FOUND',
    );

    // Nhật ký ghi không đồng bộ; kiểm tra qua trang chi tiết tài khoản để không phụ thuộc
    // vào thứ hạng top 10 khi DB thử có sẵn dữ liệu khác.
    const logged = await eventually(async () => {
      const res = await admin(`/users/${encodeURIComponent(people.d.uid)}`);
      return res.data.aiByAction30d.some((a) => a.action === 'agent_run' && a.calls >= 2);
    });
    assert.ok(logged, 'nhật ký AI phải được ghi');
    const usage = await admin('/ai/usage?action=agent_run');
    assert.ok(usage.data.topTools.some((tl) => tl.tool === 'get_space_digest'));
    assert.ok(usage.data.byStatus.some((s) => s.statusCode === 404 && s.errorCode === 'SESSION_NOT_FOUND'));
    assert.equal(usage.data.series.length, 7);
    assert.equal((await admin('/ai/usage?from=2026-01-01&to=2026-12-31')).status, 400);
    assert.equal((await admin('/ai/usage?from=2026-05-10&to=2026-05-01')).status, 400);

    const quota = await admin('/ai/quota-status?check=true');
    assert.equal(quota.data.gemini.mock, true);
    assert.equal(quota.data.reachable, false);
    assert.ok(quota.data.lastHour.calls >= 2);

    const slug = `test-${run.slice(0, 8)}`;
    const skill = await admin('/skills', {
      body: { slug, title: 'Thử nghiệm', promptTemplate: 'Hãy tóm tắt thật ngắn: {{input}}' },
    });
    assert.equal(skill.status, 201);
    assert.equal(skill.data.isActive, true);
    assert.equal(
      (await admin('/skills', { body: { slug, title: 'Trùng', promptTemplate: 'Trùng slug {{input}}' } }))
        .data.code,
      'SKILL_SLUG_TAKEN',
    );
    const visible = async () =>
      (await call('/api/v1/ai/skills', { token: d })).data.skills.some((s) => s.slug === slug);
    assert.equal(await visible(), true);
    await admin(`/skills/${skill.data.id}`, { method: 'PATCH', body: { isActive: false } });
    assert.equal(await visible(), false);
    assert.equal(
      (await call('/api/v1/ai/agent/run', { token: d, body: { message: 'x', skill: slug } })).data.code,
      'SKILL_NOT_FOUND',
    );
    assert.equal((await admin(`/skills/${skill.data.id}`, { method: 'DELETE' })).status, 204);
    assert.equal((await admin(`/skills/${skill.data.id}`, { method: 'DELETE' })).status, 404);

    // ----- Nhật ký quản trị -----
    const audit = await admin('/audit-logs?limit=100');
    const mine = audit.data.items.filter((x) => x.admin?.uid === people.a.uid).map((x) => x.action);
    for (const action of [
      'user.lock',
      'user.unlock',
      'user.role',
      'user.sessions_revoke',
      'space.lock',
      'space.unlock',
      'report.resolve',
      'report.dismiss',
      'storage.cleanup_orphan_photos',
      'storage.purge_expired_trash',
      'skill.create',
      'skill.update',
      'skill.delete',
    ]) {
      assert.ok(mine.includes(action), `thiếu nhật ký ${action}`);
    }
  },
);
