const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { createPool } = require('../../src/config/db');
const { runMigrations } = require('../../scripts/migrate');
const { createTokenService } = require('../../src/auth/tokens');
const { createApp } = require('../../src/app');
const tools = require('../../src/agents/tools');

const DB_URL = process.env.DATABASE_URL;

test(
  'Subagent tong-hop-buoi: chặn người lạ đọc thẻ, tổng hợp Master Note và báo mâu thuẫn',
  { skip: !DB_URL },
  async (t) => {
    await runMigrations(DB_URL);
    const pool = createPool(DB_URL);
    const run = randomUUID();
    const people = Object.fromEntries(
      ['a', 'b', 'c'].map((n) => [
        n,
        {
          uid: `google:${n}-${run}`,
          email: `${n}-${run}@uit.edu.vn`,
          displayName: `Người ${n.toUpperCase()}`,
        },
      ]),
    );
    t.after(() => pool.end().catch(() => {}));
    t.after(() =>
      pool
        .query('DELETE FROM users WHERE uid = ANY($1)', [Object.values(people).map((p) => p.uid)])
        .catch(() => {}),
    );

    const tokens = createTokenService({ secret: 'integration-secret-'.padEnd(40, 'x') });
    let turnIndex = 0;
    let sessionIdRef = null;

    const fakeGemini = {
      model: 'fake-model',
      mock: false,
      check: async () => ({ ok: true }),
      generate: async () => 'ok',
      generateWithTools: async ({ contents }) => {
        turnIndex++;
        if (turnIndex === 1) {
          assert.match(contents[0].parts[0].text, new RegExp(sessionIdRef));
          return {
            text: '',
            calls: [{ name: 'read_session_posts', args: { sessionId: sessionIdRef } }],
            content: {
              role: 'model',
              parts: [{ functionCall: { name: 'read_session_posts', args: { sessionId: sessionIdRef } } }],
            },
          };
        }
        if (turnIndex === 2) {
          const toolResp = contents[contents.length - 1].parts[0].functionResponse.response;
          assert.equal(toolResp.posts.length, 2);
          assert.equal(toolResp.nextOffset, null);
          const args = {
            sessionId: sessionIdRef,
            ideas: [
              {
                topic: 'Hạn nộp',
                options: toolResp.posts.map((post) => ({ text: post.content, sourceIds: [post.id] })),
              },
            ],
            masterMarkdown: '# Tổng hợp buổi 5\n\n- Hạn nộp cần xác nhận lại (20/01 hoặc 25/01).',
            conflicts: ['Người A ghi hạn nộp 20/01, Người B ghi hạn nộp 25/01.'],
          };
          return {
            text: '',
            calls: [{ name: 'propose_session_master', args }],
            content: {
              role: 'model',
              parts: [{ functionCall: { name: 'propose_session_master', args } }],
            },
          };
        }
        const json = JSON.stringify({
          summary: 'Đã tổng hợp 2 thẻ ghi chú và phát hiện 1 điểm lệch hạn nộp.',
          masterMarkdown: '# Tổng hợp buổi 5\n\n- Hạn nộp cần xác nhận lại (20/01 hoặc 25/01).',
          conflicts: ['Người A ghi hạn nộp 20/01, Người B ghi hạn nộp 25/01.'],
          highlights: ['Cần chốt ngày nộp đồ án'],
        });
        return { text: json, calls: [], content: { role: 'model', parts: [{ text: json }] } };
      },
    };

    const app = createApp(fakeGemini, {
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
    const server = await new Promise((resolve) => {
      const s = app.listen(0, '127.0.0.1', () => resolve(s));
    });
    t.after(async () => {
      server.closeAllConnections?.();
      await new Promise((resolve) => server.close(resolve));
    });
    const base = `http://127.0.0.1:${server.address().port}`;

    const call = async (path, { token, body, method = body ? 'POST' : 'GET' } = {}) => {
      const res = await fetch(base + path, {
        method,
        headers: {
          ...(body && { 'Content-Type': 'application/json' }),
          ...(token && { Authorization: 'Bearer ' + token }),
        },
        body: body && JSON.stringify(body),
      });
      const data = await res.json().catch(() => null);
      return { status: res.status, data };
    };
    const login = async (n) =>
      (await call('/api/v1/auth/google', { body: { idToken: `token-${n}-${run}` } })).data.accessToken;
    const [a, b] = [await login('a'), await login('b')];

    // 1. Tạo phòng, B join, tạo buổi và 2 thẻ ghi lệch hạn nộp
    const space = await call('/api/v1/spaces', { token: a, body: { name: 'Phòng Agent Test' } });
    assert.equal(space.status, 201);
    await call('/api/v1/spaces/join', { token: b, body: { joinCode: space.data.joinCode } });
    const session = await call(`/api/v1/spaces/${space.data.id}/sessions`, {
      token: a,
      body: { title: 'Buổi 5: Demo AI' },
    });
    assert.equal(session.status, 201);
    sessionIdRef = session.data.id;

    await call(`/api/v1/sessions/${sessionIdRef}/posts`, {
      token: a,
      body: { title: 'Lịch nộp', content: 'Hạn nộp đồ án là 20/01' },
    });
    await call(`/api/v1/sessions/${sessionIdRef}/posts`, {
      token: b,
      body: { title: 'Ghi chú lịch', content: 'Thầy dặn hạn nộp là 25/01' },
    });

    // 2. Tool read_session_posts chặn người lạ C
    const strangerTool = await tools.execute(
      { name: 'read_session_posts', args: { sessionId: sessionIdRef } },
      ['read_session_posts'],
      { db: pool, uid: people.c.uid },
    );
    assert.equal(strangerTool.ok, true);
    assert.equal(strangerTool.response.error, 'SESSION_NOT_FOUND');

    // 2b. Chỉ chủ phòng được chạy Thư ký: thành viên B bị chặn, thiếu sessionId cũng bị chặn
    const byMember = await call('/api/v1/agent/runs', {
      token: b,
      body: { agent: 'tong-hop-buoi', sessionId: sessionIdRef, request: 'Tổng hợp giúp tôi.' },
    });
    assert.equal(byMember.status, 403);
    assert.equal(byMember.data.code, 'HOST_ONLY');
    const noSession = await call('/api/v1/agent/runs', {
      token: a,
      body: { agent: 'tong-hop-buoi', request: 'Tổng hợp giúp tôi.' },
    });
    assert.equal(noSession.status, 400);
    assert.equal(noSession.data.code, 'SESSION_REQUIRED');

    // 3. Chạy agent tong-hop-buoi qua REST API
    const started = await call('/api/v1/agent/runs', {
      token: a,
      body: {
        agent: 'tong-hop-buoi',
        sessionId: sessionIdRef,
        request: 'Tổng hợp buổi 5 và kiểm tra lệch thông tin.',
      },
    });
    assert.equal(started.status, 202);
    const runId = started.data.id;

    // Chờ run hoàn tất
    let finalRun;
    for (let i = 0; i < 40; i++) {
      finalRun = (await call(`/api/v1/agent/runs/${runId}`, { token: a })).data;
      if (finalRun.status !== 'running') break;
      await new Promise((r) => setTimeout(r, 50));
    }
    assert.equal(finalRun.status, 'done');
    assert.ok(finalRun.output, 'Phải lưu output');
    assert.equal(finalRun.output.content.conflicts.length, 1);
    assert.equal(finalRun.output.content.sessionMasters.length, 1);
    const proposal = finalRun.output.content.sessionMasters[0];
    assert.equal(proposal.ideas[0].options.length, 2);
    assert.deepEqual(
      proposal.readIds,
      proposal.ideas[0].options.flatMap((o) => o.sourceIds),
    );
    assert.match(finalRun.output.content.masterMarkdown, /Tổng hợp buổi 5/);
  },
);
