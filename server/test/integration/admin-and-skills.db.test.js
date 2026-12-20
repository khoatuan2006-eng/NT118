const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { createPool } = require('../../src/config/db');
const { runMigrations } = require('../../scripts/migrate');
const { createTokenService } = require('../../src/auth/tokens');
const { createApp } = require('../../src/app');
const { contentHash } = require('../../src/services/sync.service');

const DB_URL = process.env.DATABASE_URL;

test(
  'Giai đoạn 4: Admin API (403 user thường, overview, lock, skills CRUD) + @Memory + @Skill + ai_usage_logs',
  { skip: !DB_URL },
  async (t) => {
    await runMigrations(DB_URL);
    const pool = createPool(DB_URL);
    const run = randomUUID();
    const adminUser = {
      uid: `google:admin-${run}`,
      email: `admin-${run}@uit.edu.vn`,
      displayName: 'Admin Test',
    };
    const normalUser = {
      uid: `google:user-${run}`,
      email: `user-${run}@uit.edu.vn`,
      displayName: 'User Test',
    };
    const customSlug = `skill-test-${run.slice(0, 8)}`;

    let app;
    let server;
    t.after(async () => {
      if (server) {
        server.closeAllConnections?.();
        await new Promise((resolve) => server.close(resolve));
      }
      await app?.locals?.agentExecutor?.idle?.().catch(() => {});
      await pool.query('DELETE FROM system_skills WHERE slug = $1', [customSlug]).catch(() => {});
      await pool
        .query('DELETE FROM ai_usage_logs WHERE user_uid = ANY($1)', [[adminUser.uid, normalUser.uid]])
        .catch(() => {});
      await pool
        .query('DELETE FROM users WHERE uid = ANY($1)', [[adminUser.uid, normalUser.uid]])
        .catch(() => {});
      await pool.end().catch(() => {});
    });

    let seenSystem = '';
    let seenBrief = '';
    const fakeGemini = {
      model: 'fake-gemini-4',
      mock: false,
      check: async () => ({ ok: true }),
      generate: async () => 'ok',
      generateWithTools: async ({ system, contents }) => {
        seenSystem = system;
        seenBrief = contents[0].parts[0].text;
        const json = JSON.stringify({
          answer: 'Đã đọc trí nhớ và làm theo Skill.',
          unfinished: [],
        });
        return { text: json, calls: [], content: { role: 'model', parts: [{ text: json }] } };
      },
    };

    const tokens = createTokenService({ secret: 'integration-secret-'.padEnd(40, 'x') });
    app = createApp(fakeGemini, {
      pgPool: pool,
      tokens,
      adminEmails: [adminUser.email],
      corsOrigins: ['http://localhost:5173'],
      verifyGoogle: async (idToken) => {
        if (idToken === `tok-admin-${run}`) return { ...adminUser, provider: 'google', photoUrl: null };
        if (idToken === `tok-user-${run}`) return { ...normalUser, provider: 'google', photoUrl: null };
        const { ApiError } = require('../../src/errors');
        throw new ApiError(401, 'INVALID_GOOGLE_TOKEN', 'sai');
      },
    });
    server = await new Promise((resolve) => {
      const s = app.listen(0, '127.0.0.1', () => resolve(s));
    });
    const base = `http://127.0.0.1:${server.address().port}`;
    const call = async (path, { token, body, method = body ? 'POST' : 'GET', headers = {} } = {}) => {
      const res = await fetch(base + path, {
        method,
        headers: {
          ...(body && { 'Content-Type': 'application/json' }),
          ...(token && { Authorization: 'Bearer ' + token }),
          ...headers,
        },
        body: body && JSON.stringify(body),
      });
      const data = await res.json().catch(() => null);
      return { status: res.status, data, headers: res.headers };
    };

    const adminLogin = await call('/api/v1/auth/google', { body: { idToken: `tok-admin-${run}` } });
    assert.equal(adminLogin.status, 200);
    assert.equal(adminLogin.data.user.role, 'admin');
    const adminToken = adminLogin.data.accessToken;

    const userLogin = await call('/api/v1/auth/google', { body: { idToken: `tok-user-${run}` } });
    assert.equal(userLogin.status, 200);
    assert.equal(userLogin.data.user.role, 'user');
    const userToken = userLogin.data.accessToken;

    // 1. CORS cho Web Admin origin
    const preflight = await call('/api/v1/admin/stats/overview', {
      method: 'OPTIONS',
      headers: { Origin: 'http://localhost:5173' },
    });
    assert.equal(preflight.status, 204);
    assert.equal(preflight.headers.get('access-control-allow-origin'), 'http://localhost:5173');

    // 2. User thường bị chặn 403 trên Admin API
    const forbidden = await call('/api/v1/admin/stats/overview', { token: userToken });
    assert.equal(forbidden.status, 403);

    // 3. Admin xem overview, users, storage
    const ov = await call('/api/v1/admin/stats/overview', { token: adminToken });
    assert.equal(ov.status, 200);
    assert.ok(ov.data.totalUsers >= 2);
    const storage = await call('/api/v1/admin/storage/summary', { token: adminToken });
    assert.equal(storage.status, 200);

    // 4. Admin tạo @Skill mới -> User thường thấy ngay trong GET /api/v1/agent/skills
    const createdSkill = await call('/api/v1/admin/skills', {
      token: adminToken,
      body: {
        slug: customSlug,
        title: 'Tóm tắt nhanh Demo',
        description: 'Thử nghiệm tạo skill từ Web Admin',
        promptTemplate: 'Luôn trả lời đúng 3 gạch đầu dòng ngắn gọn.',
        targetAgent: 'dieu-phoi',
      },
    });
    assert.equal(createdSkill.status, 201);

    const userSkills = await call('/api/v1/agent/skills', { token: userToken });
    assert.equal(userSkills.status, 200);
    assert.ok(userSkills.data.skills.some((s) => s.slug === customSlug));

    // 5. Tạo tờ ghi chú @Memory cho user thường -> chạy agent kèm skillSlug
    const memId = randomUUID();
    const memContent = 'Sinh viên UIT, thích câu trả lời cực ngắn gọn.';
    await pool.query(
      `INSERT INTO notes (id, owner_uid, title, content, content_hash) VALUES ($1, $2, '@Memory', $3, $4)`,
      [memId, normalUser.uid, memContent, contentHash('@Memory', memContent)],
    );

    const started = await call('/api/v1/agent/runs', {
      token: userToken,
      body: {
        agent: 'dieu-phoi',
        request: 'Tóm tắt giúp tôi.',
        skillSlug: customSlug,
      },
    });
    assert.equal(started.status, 202);

    let finalRun;
    for (let i = 0; i < 40; i++) {
      finalRun = (await call(`/api/v1/agent/runs/${started.data.id}`, { token: userToken })).data;
      if (finalRun.status !== 'running') break;
      await new Promise((r) => setTimeout(r, 50));
    }
    assert.equal(finalRun.status, 'done');
    assert.match(seenSystem, /Sinh viên UIT/);
    assert.match(seenBrief, /3 gạch đầu dòng ngắn gọn/);

    // 6. Xác nhận ai_usage_logs ghi nhận lượt gọi agent_run
    const usage = await call('/api/v1/admin/ai/usage?days=7', { token: adminToken });
    assert.equal(usage.status, 200);
    assert.ok(usage.data.byAction.some((x) => x.action === 'agent_run' && x.agentId === 'dieu-phoi'));

    // 7. Admin khóa tài khoản -> đăng nhập lại bị 403 ACCOUNT_LOCKED
    const locked = await call(`/api/v1/admin/users/${normalUser.uid}`, {
      token: adminToken,
      method: 'PATCH',
      body: { isLocked: true },
    });
    assert.equal(locked.status, 200);
    assert.equal(locked.data.isLocked, true);
    const blockedLogin = await call('/api/v1/auth/google', { body: { idToken: `tok-user-${run}` } });
    assert.equal(blockedLogin.status, 403);
    assert.equal(blockedLogin.data.code, 'ACCOUNT_LOCKED');

    // Dọn skill qua API Admin
    const delSkill = await call(`/api/v1/admin/skills/${createdSkill.data.id}`, {
      token: adminToken,
      method: 'DELETE',
    });
    assert.equal(delSkill.status, 204);
  },
);
