// Run agent chạy nền trên PostgreSQL thật: tạo run, theo dõi SSE, lưu bước và kết quả, duyệt gợi ý, giới hạn.
// Gemini giả theo kịch bản, không gọi mạng.
const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { createPool } = require('../../src/config/db');
const { runMigrations } = require('../../scripts/migrate');
const { contentHash } = require('../../src/services/sync.service');
const { createExecutor } = require('../../src/agents/executor');
const { startTestServer } = require('../helpers/server');

const DB_URL = process.env.DATABASE_URL;

function finalJson(noteId) {
  return JSON.stringify({
    summary: 'Thiếu ví dụ.',
    gaps: [{ topic: 'OSPF', reason: 'Chỉ có định nghĩa', noteId }],
    questions: [
      { question: 'OSPF là gì?', answer: 'Link-state', level: 'de', noteId },
      { question: 'Vì sao cần Area 0?', answer: 'Backbone', level: 'vua', noteId },
      { question: 'So sánh với RIP', answer: '...', level: 'kho', noteId },
    ],
  });
}

/** Gemini giả: mỗi run đọc ghi chú rồi trả JSON. `gate` cho phép giữ run ở trạng thái đang chạy. */
function fakeGemini(noteId, { gate } = {}) {
  return {
    mock: false,
    model: 'fake',
    check: async () => ({ ok: true }),
    async generateWithTools({ contents }) {
      if (gate) await gate.promise;
      const first = contents.length === 1;
      const parts = first
        ? [{ functionCall: { id: 'c1', name: 'read_notes', args: { noteIds: [noteId] } } }]
        : [{ text: finalJson(noteId) }];
      return {
        content: { role: 'model', parts },
        calls: first ? [{ id: 'c1', name: 'read_notes', args: { noteIds: [noteId] } }] : [],
        text: first ? '' : finalJson(noteId),
      };
    },
  };
}

function deferred() {
  let resolve;
  const promise = new Promise((r) => (resolve = r));
  return { promise, resolve };
}

async function setup(t, gate, wrap = (gemini) => gemini) {
  await runMigrations(DB_URL);
  const pool = createPool(DB_URL);
  const run = randomUUID();
  const [a, b] = ['a', 'b'].map((n) => `agent-runs:${n}-${run}`);
  t.after(() => pool.end().catch(() => {}));
  t.after(() => pool.query('DELETE FROM users WHERE uid = ANY($1)', [[a, b]]).catch(() => {}));
  for (const uid of [a, b]) {
    await pool.query('INSERT INTO users (uid, email) VALUES ($1, $2)', [uid, `${uid}@test.local`]);
  }
  const noteId = randomUUID();
  const [title, content] = ['Mạng', 'OSPF là giao thức trạng thái liên kết'];
  await pool.query(
    'INSERT INTO notes (id, owner_uid, title, content, content_hash) VALUES ($1,$2,$3,$4,$5)',
    [noteId, a, title, content, contentHash(title, content)],
  );
  const executor = createExecutor({
    db: pool,
    gemini: wrap(fakeGemini(noteId, { gate })),
    maxRunningPerUser: 2,
  });
  // Luôn thả Gemini giả trước khi chờ, để test thất bại giữa chừng không làm treo bước dọn dẹp.
  t.after(() => {
    gate?.resolve();
    return executor.idle();
  });
  const base = await startTestServer(t, {
    pgPool: pool,
    tokens: { verifyAccess: async (token) => ({ uid: token }) },
    agentExecutor: executor,
  });
  const call = async (path, { token = a, body, method = body ? 'POST' : 'GET' } = {}) => {
    const res = await fetch(base + '/api/v1/agent' + path, {
      method,
      headers: { Authorization: 'Bearer ' + token, ...(body && { 'Content-Type': 'application/json' }) },
      body: body && JSON.stringify(body),
    });
    return { status: res.status, data: await res.json().catch(() => null) };
  };
  /** Đọc toàn bộ luồng SSE đến khi máy chủ đóng. */
  const events = async (runId, token = a) => {
    const res = await fetch(`${base}/api/v1/agent/runs/${runId}/events`, {
      headers: { Authorization: 'Bearer ' + token },
    });
    if (res.status !== 200) return { status: res.status };
    const text = await res.text();
    const list = text
      .split('\n\n')
      .filter((block) => block.startsWith('event:'))
      .map((block) => {
        const [, event] = /^event: (\w+)/.exec(block);
        const [, data] = /\ndata: (.*)/.exec(block);
        return { event, data: JSON.parse(data) };
      });
    return { status: 200, list, type: res.headers.get('content-type') };
  };
  return { pool, a, b, noteId, call, events, executor };
}

test('run chạy nền: SSE phát từng bước, lưu kết quả gợi ý, duyệt được', async (t) => {
  const gate = deferred();
  const { a, b, noteId, call, events, executor } = await setup(t, gate);

  const created = await call('/runs', { body: { agent: 'hoc-tap', request: 'ôn OSPF', noteIds: [noteId] } });
  assert.equal(created.status, 202);
  assert.equal(created.data.status, 'running');
  const id = created.data.id;

  // Theo dõi trong lúc run đang chạy, rồi mới cho Gemini giả trả lời.
  const stream = events(id);
  await new Promise((r) => setTimeout(r, 100));
  gate.resolve();
  const sse = await stream;
  assert.match(sse.type, /text\/event-stream/);
  assert.deepEqual(
    sse.list.map((e) => e.event + ':' + (e.data.kind || e.data.status)),
    // Bước đầu là máy chủ đọc sẵn ghi chú nguồn.
    ['step:tool', 'step:model', 'step:tool', 'step:model', 'end:done'],
  );
  assert.deepEqual(
    sse.list.slice(0, 4).map((e) => e.data.seq),
    [1, 2, 3, 4],
  );
  await executor.idle();

  const run = await call(`/runs/${id}`);
  assert.equal(run.data.status, 'done');
  assert.deepEqual(run.data.budget, { used: 2, limit: 4 });
  assert.equal(run.data.steps.length, 4);
  assert.equal(run.data.output.noteId, noteId);
  assert.equal(run.data.output.content.questions.length, 3);

  // Kết nối SSE sau khi run đã xong: phát lại đủ bước rồi kết thúc.
  const replay = await events(id);
  assert.equal(replay.list.length, 5);
  assert.equal(replay.list.at(-1).event, 'end');

  // Thẻ gợi ý theo ghi chú, rồi chấp nhận (gửi lại cùng quyết định vẫn được, quyết định khác thì 409).
  const outputs = await call(`/outputs?noteId=${noteId}`);
  assert.deepEqual(
    outputs.data.outputs.map((o) => o.id),
    [run.data.output.id],
  );
  const outputId = run.data.output.id;
  assert.equal(
    (await call(`/outputs/${outputId}`, { method: 'PATCH', body: { status: 'accepted' } })).status,
    200,
  );
  assert.equal(
    (await call(`/outputs/${outputId}`, { method: 'PATCH', body: { status: 'accepted' } })).status,
    200,
  );
  assert.equal(
    (await call(`/outputs/${outputId}`, { method: 'PATCH', body: { status: 'dismissed' } })).status,
    409,
  );
  assert.equal((await call(`/outputs?noteId=${noteId}`)).data.outputs.length, 0);

  // Người khác không thấy run, luồng SSE hay kết quả.
  assert.equal((await call(`/runs/${id}`, { token: b })).status, 404);
  assert.equal((await events(id, b)).status, 404);
  assert.equal(
    (await call(`/outputs/${outputId}`, { token: b, method: 'PATCH', body: { status: 'dismissed' } })).status,
    404,
  );
  assert.equal((await call('/runs', { token: b })).data.runs.length, 0);
  assert.equal((await call('/runs')).data.runs[0].id, id);
  void a;
});

test('giới hạn run đang chạy và đánh dấu run dở dang khi khởi động lại', async (t) => {
  const gate = deferred();
  const { pool, a, noteId, call, executor } = await setup(t, gate);
  const body = { agent: 'hoc-tap', request: 'ôn', noteIds: [noteId] };
  assert.equal((await call('/runs', { body })).status, 202);
  assert.equal((await call('/runs', { body })).status, 202);
  const third = await call('/runs', { body });
  assert.equal(third.status, 429);
  assert.equal(third.data.code, 'AGENT_BUSY');

  // Giả lập máy chủ chết giữa chừng: một run 'running' không có tiến trình nào chạy.
  const orphan = randomUUID();
  await pool.query(
    `INSERT INTO agent_runs (id, uid, agent, entry, request, budget_limit) VALUES ($1, $2, 'hoc-tap', 'direct', 'x', 4)`,
    [orphan, a],
  );

  gate.resolve();
  await executor.idle();

  assert.ok((await executor.recover()) >= 1);

  const row = (await pool.query('SELECT status, reason FROM agent_runs WHERE id = $1', [orphan])).rows[0];
  assert.deepEqual(row, { status: 'failed', reason: 'interrupted' });
});

test('điều phối viên: giao cho agent con, ngân sách chung, gộp đề xuất và kết quả', async (t) => {
  await runMigrations(DB_URL);
  const pool = createPool(DB_URL);
  const uid = `agent-orch:${randomUUID()}`;
  t.after(() => pool.end().catch(() => {}));
  t.after(() => pool.query('DELETE FROM users WHERE uid = $1', [uid]).catch(() => {}));
  await pool.query('INSERT INTO users (uid, email) VALUES ($1, $2)', [uid, `${uid}@test.local`]);
  const noteId = randomUUID();
  const content = 'OSPF dùng Bellman-Ford.';
  await pool.query(
    'INSERT INTO notes (id, owner_uid, title, content, content_hash) VALUES ($1,$2,$3,$4,$5)',
    [noteId, uid, 'Mạng', content, contentHash('Mạng', content)],
  );

  // Kịch bản theo prompt hệ thống của từng agent.
  const reply = (calls, text = '') => ({
    content: { role: 'model', parts: calls.length ? calls.map((c) => ({ functionCall: c })) : [{ text }] },
    calls,
    text,
  });
  const seen = [];
  const gemini = {
    async generateWithTools({ tools, contents }) {
      const who = tools.some((x) => x.name === 'delegate') ? 'orch' : 'kiem-tra';
      seen.push(who);
      const turn = contents.filter((c) => c.role === 'model').length;
      if (who === 'orch' && turn === 0) {
        return reply([
          {
            id: 'd1',
            name: 'delegate',
            args: {
              agent: 'kiem-tra',
              objective: 'Tìm lỗi sai về OSPF',
              outputFormat: 'lỗi',
              noteIds: [noteId],
              boundaries: 'không tạo câu hỏi',
            },
          },
          {
            id: 'd2',
            name: 'delegate',
            args: {
              agent: 'thu-ky',
              objective: 'x',
              outputFormat: 'y',
              noteIds: ['not-a-uuid'],
              boundaries: 'z',
            },
          },
        ]);
      }
      if (who === 'orch') {
        // Kết quả agent con đã được trả về cho điều phối viên.
        const back = contents.at(-1).parts.map((p) => p.functionResponse.response);
        assert.equal(back[0].status, 'done');
        assert.deepEqual(back[0].proposals, ['edit: sai']);
        assert.match(back[1].error, /Tham số/);
        return reply([], JSON.stringify({ answer: 'Có 1 lỗi, đã đề xuất sửa.', unfinished: [] }));
      }
      if (turn === 0) {
        return reply([
          {
            id: 'p1',
            name: 'propose_note_edit',
            args: { noteId, find: 'Bellman-Ford', replace: 'Dijkstra', reason: 'sai' },
          },
        ]);
      }
      return reply(
        [],
        JSON.stringify({
          summary: 'Có lỗi',
          issues: [{ kind: 'sai', detail: 'OSPF dùng Dijkstra', noteIds: [noteId] }],
        }),
      );
    },
  };
  const store = require('../../src/services/agents.service');
  const executor = createExecutor({ db: pool, gemini });
  const run = await executor.start(uid, {
    agent: 'dieu-phoi',
    request: 'Ghi chú mạng có sai gì không?',
    noteIds: [noteId],
  });
  await executor.idle();
  const r = await store.getRun(pool, uid, run.id);

  assert.equal(r.status, 'done', JSON.stringify({ status: r.status, reason: r.reason, steps: r.steps }));
  assert.equal(r.entry, 'open');
  assert.deepEqual(seen, ['orch', 'kiem-tra', 'kiem-tra', 'orch']);
  assert.deepEqual([...new Set(r.steps.map((s) => s.agent))].sort(), ['dieu-phoi', 'kiem-tra']);
  const out = r.output.content;
  assert.equal(out.answer, 'Có 1 lỗi, đã đề xuất sửa.');
  assert.deepEqual(
    out.edits.map((e) => e.replace),
    ['Dijkstra'],
  );
  assert.deepEqual(out.tasks, []);
  assert.deepEqual(
    out.parts.map((p) => [p.agent, p.status]),
    [['kiem-tra', 'done']],
  );
  assert.equal(r.output.noteId, noteId);
});

test('đang chờ hạn mức: người mở lại app giữa chừng vẫn được báo, chờ xong thì làm tiếp', async (t) => {
  let first = true;
  const { noteId, call, events, executor } = await setup(t, null, (gemini) => ({
    ...gemini,
    async generateWithTools(input) {
      if (first) {
        first = false;
        throw Object.assign(Error('hết hạn mức'), { status: 429, retryAfter: 2, code: 'GEMINI_QUOTA' });
      }
      return gemini.generateWithTools(input);
    },
  }));
  const body = { agent: 'hoc-tap', request: 'ôn', noteIds: [noteId] };
  const { id } = (await call('/runs', { body })).data;
  await new Promise((r) => setTimeout(r, 300)); // nối vào khi máy chủ đã bắt đầu chờ
  const { list } = await events(id);
  const wait = list.find((e) => e.event === 'wait').data;
  assert.equal(wait.agent, 'hoc-tap');
  assert.equal(wait.reason, 'quota');
  assert.ok(wait.seconds >= 1 && wait.seconds <= 2);
  assert.equal(list.at(-1).event, 'end');
  assert.equal(list.at(-1).data.status, 'done');
  await executor.idle();
  assert.equal(executor.waiting(id), null);
});
