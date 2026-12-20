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
  '@Memory + @Skill của Web Admin đi vào Thư ký AI, lượt chạy được ghi vào ai_usage_logs',
  { skip: !DB_URL },
  async (t) => {
    await runMigrations(DB_URL);
    const pool = createPool(DB_URL);
    const run = randomUUID();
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
        .query('DELETE FROM ai_usage_logs WHERE user_uid = ANY($1)', [[normalUser.uid]])
        .catch(() => {});
      await pool
        .query('DELETE FROM users WHERE uid = ANY($1)', [[normalUser.uid]])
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
      verifyGoogle: async (idToken) => {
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

    const userLogin = await call('/api/v1/auth/google', { body: { idToken: `tok-user-${run}` } });
    assert.equal(userLogin.status, 200);
    const userToken = userLogin.data.accessToken;

    // Kho @Skill do Admin quản lý (CRUD qua Web Admin có test riêng ở admin.db.test.js).
    await pool.query(
      `INSERT INTO system_skills (id, slug, title, description, prompt_template, target_agent)
       VALUES ($1, $2, 'Tóm tắt nhanh Demo', 'Thử nghiệm', 'Luôn trả lời đúng 3 gạch đầu dòng ngắn gọn.', 'dieu-phoi')`,
      [randomUUID(), customSlug],
    );
    const userSkills = await call('/api/v1/agent/skills', { token: userToken });
    assert.equal(userSkills.status, 200);
    const skill = userSkills.data.skills.find((s) => s.slug === customSlug);
    assert.equal(skill?.targetAgent, 'dieu-phoi');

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

    // Lượt chạy agent được ghi theo thiết kế ai_usage_logs của Web Admin.
    let logged;
    for (let i = 0; i < 20 && !logged; i++) {
      logged = (
        await pool.query(
          `SELECT action, skill_slug, tool_steps, status_code FROM ai_usage_logs WHERE user_uid = $1`,
          [normalUser.uid],
        )
      ).rows[0];
      if (!logged) await new Promise((r) => setTimeout(r, 50));
    }
    assert.equal(logged.action, 'agent_run');
    assert.equal(logged.skill_slug, customSlug);
    assert.equal(logged.status_code, 200);
    assert.equal(logged.tool_steps[0].agent, 'dieu-phoi');
  },
);
