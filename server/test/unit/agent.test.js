// Agent con: bộ chạy, lớp công cụ, route. Gemini và DB đều giả, không gọi mạng.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { runAgent, createBudget, parseOutput, normalizeLatex } = require('../../src/agents/runner');
const { AGENTS } = require('../../src/agents');
const tools = require('../../src/agents/tools');
const { createApp } = require('../../src/app');
const { createGemini } = require('../../src/gemini');

const NOTE = '0b9f7a52-6c1e-4d4b-9a3e-1f2c3d4e5f60';
const def = AGENTS['hoc-tap'];
const FINAL = JSON.stringify({
  summary: 'Ghi chú thiếu ví dụ.',
  gaps: [{ topic: 'OSPF', reason: 'Chỉ có định nghĩa', noteId: NOTE }],
  questions: [
    {
      question: 'OSPF là gì?',
      answer: 'Giao thức định tuyến trạng thái liên kết',
      level: 'de',
      noteId: NOTE,
    },
  ],
});

/** Gemini giả trả lần lượt các lượt đã soạn sẵn, ghi lại contents mỗi lần gọi. */
function scriptedGemini(turns) {
  const seen = [];
  return {
    seen,
    async generateWithTools(input) {
      seen.push(structuredClone(input));
      const next = turns.shift();
      if (!next) throw Error('hết kịch bản');
      const parts = [
        ...(next.calls || []).map((c) => ({ functionCall: c, thoughtSignature: 'sig' })),
        ...(next.text ? [{ text: next.text }] : []),
      ];
      return { content: { role: 'model', parts }, calls: next.calls || [], text: next.text || '' };
    },
  };
}

/** DB giả: ghi lại truy vấn, trả các dòng ghi chú cho read_notes / search_notes. */
function fakeDb() {
  const queries = [];
  return {
    queries,
    async query(sql, params) {
      queries.push({ sql, params });
      const row = {
        id: NOTE,
        title: 'Mạng',
        content: 'OSPF là giao thức...',
        updated_at: new Date(0),
        shared: false,
      };
      // Kiểm tra tài khoản bị khóa (services/accounts.js) ở mọi request đã đăng nhập.
      if (sql.includes('is_locked FROM users')) return { rows: [{ role: 'user', is_locked: false }] };
      if (sql.includes('plainto_tsquery')) return { rows: [{ ...row, excerpt: row.content }] };
      return { rows: params[1].includes(NOTE) ? [row] : [] };
    },
  };
}

test('runner: tìm, đọc rồi trả JSON đúng schema', async () => {
  const gemini = scriptedGemini([
    { calls: [{ id: 'c1', name: 'search_notes', args: { query: 'OSPF' } }] },
    { calls: [{ id: 'c2', name: 'read_notes', args: { noteIds: [NOTE] } }] },
    { text: '```json\n' + FINAL + '\n```' },
  ]);
  const db = fakeDb();
  const budget = createBudget(4);
  const result = await runAgent({
    gemini,
    def,
    brief: { objective: 'ôn OSPF' },
    ctx: { db, uid: 'u1' },
    budget,
  });

  assert.equal(result.status, 'done');
  assert.equal(result.output.questions[0].level, 'de');
  assert.equal(budget.used, 3);
  assert.deepEqual(
    result.steps.map((s) => s.kind + ':' + (s.tool || s.calls.join(','))),
    ['model:search_notes', 'tool:search_notes', 'model:read_notes', 'tool:read_notes', 'model:'],
  );
  // Gửi lại nguyên lượt của model (kể cả thoughtSignature) và trả functionResponse kèm id.
  const third = gemini.seen[2].contents;
  assert.equal(third[1].parts[0].thoughtSignature, 'sig');
  assert.deepEqual(third[2].parts[0].functionResponse.id, 'c1');
  // Mọi truy vấn đều mang uid của người dùng, không lấy từ model.
  assert.ok(db.queries.every((q) => q.params[0] === 'u1'));
  // Chỉ khai báo công cụ của agent.
  assert.deepEqual(gemini.seen[0].tools.map((t) => t.name).sort(), ['read_notes', 'search_notes']);
});

test('runner: dừng khi hết ngân sách', async () => {
  const loop = { calls: [{ name: 'search_notes', args: { query: 'x' } }] };
  const gemini = scriptedGemini([loop, loop, loop]);
  const budget = createBudget(2);
  const result = await runAgent({
    gemini,
    def,
    brief: { objective: 'x' },
    ctx: { db: fakeDb(), uid: 'u1' },
    budget,
  });
  assert.equal(result.status, 'incomplete');
  assert.equal(result.reason, 'budget');
  assert.equal(budget.used, 2);
});

test('runner: dừng khi quá số vòng của agent', async () => {
  const loop = { calls: [{ name: 'search_notes', args: { query: 'x' } }] };
  const gemini = scriptedGemini(Array.from({ length: 10 }, () => loop));
  const result = await runAgent({
    gemini,
    def,
    brief: { objective: 'x' },
    ctx: { db: fakeDb(), uid: 'u1' },
    budget: createBudget(99),
  });
  assert.equal(result.reason, 'max_turns');
  assert.equal(gemini.seen.length, def.maxTurns);
});

test('runner: câu trả lời không đúng JSON vẫn trả text', async () => {
  const gemini = scriptedGemini([{ text: 'Mình không tìm thấy ghi chú.' }]);
  const result = await runAgent({
    gemini,
    def,
    brief: { objective: 'x' },
    ctx: { db: fakeDb(), uid: 'u1' },
    budget: createBudget(4),
  });
  assert.equal(result.status, 'done');
  assert.equal(result.output, null);
  assert.equal(result.text, 'Mình không tìm thấy ghi chú.');
});

test('tools: từ chối công cụ ngoài danh sách và tham số sai, không chạm DB', async () => {
  const db = fakeDb();
  const ctx = { db, uid: 'u1' };
  const denied = await tools.execute({ name: 'share_task', args: {} }, def.tools, ctx);
  assert.equal(denied.ok, false);
  assert.match(denied.response.error, /không được phép/);
  const invalid = await tools.execute(
    { name: 'read_notes', args: { noteIds: ['khong-phai-uuid'] } },
    def.tools,
    ctx,
  );
  assert.equal(invalid.ok, false);
  assert.match(invalid.response.error, /Tham số không hợp lệ/);
  const extra = await tools.execute(
    { name: 'search_notes', args: { query: 'a', uid: 'u2' } },
    def.tools,
    ctx,
  );
  assert.equal(extra.ok, false);
  assert.equal(db.queries.length, 0);
});

test('tools: lỗi DB trả về cho model chứ không ném', async () => {
  const ctx = { db: { query: async () => Promise.reject(Error('mất kết nối')) }, uid: 'u1' };
  const res = await tools.execute({ name: 'search_notes', args: { query: 'a' } }, def.tools, ctx);
  assert.equal(res.ok, false);
  assert.match(res.response.error, /tạm thời lỗi/);
});

test('tools: read_notes báo id không đọc được mà không lộ lý do', async () => {
  const other = '1b9f7a52-6c1e-4d4b-9a3e-1f2c3d4e5f60';
  const res = await tools.execute({ name: 'read_notes', args: { noteIds: [NOTE, other] } }, def.tools, {
    db: fakeDb(),
    uid: 'u1',
  });
  assert.equal(res.response.notes.length, 1);
  assert.deepEqual(res.response.notFound, [other]);
});

test('parseOutput: lấy JSON trong chữ thừa, từ chối sai schema', () => {
  assert.ok(parseOutput('Đây:\n' + FINAL, def.output));
  assert.equal(parseOutput('{"summary": 1}', def.output), null);
  assert.equal(parseOutput('không có json', def.output), null);
});

test('gemini mock: generateWithTools trả text, không gọi mạng', async () => {
  const res = await createGemini().generateWithTools({ system: 's', contents: [], tools: [] });
  assert.deepEqual(res.calls, []);
  assert.match(res.text, /Chế độ thử/);
});

// ---------- Route ----------

async function withServer(options, fn) {
  const gemini = scriptedGemini([{ text: FINAL }]);
  const server = createApp(gemini, {
    tokens: { verifyAccess: async (token) => ({ uid: token }) },
    ...options,
  }).listen(0, '127.0.0.1');
  await new Promise((r) => server.once('listening', r));
  try {
    await fn(`http://127.0.0.1:${server.address().port}/api/v1/agent/runs`);
  } finally {
    server.close();
  }
}

const post = (url, body, token = 'u1') =>
  fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...(token && { Authorization: 'Bearer ' + token }) },
    body: JSON.stringify(body),
  });

test('route: kiểm tra đầu vào, đăng nhập và DB', async () => {
  await withServer({ pgPool: fakeDb() }, async (url) => {
    assert.equal((await post(url, { agent: 'khong-co', request: 'x' })).status, 400);
    assert.equal((await post(url, { agent: 'hoc-tap', request: '' })).status, 400);
    assert.equal((await post(url, { agent: 'hoc-tap', request: 'x' }, null)).status, 401);
  });
  await withServer({}, async (url) => {
    assert.equal((await post(url, { agent: 'hoc-tap', request: 'x' })).status, 503);
  });
});

test('normalizeLatex: đổi $...$ đơn sang $$...$$, giữ nguyên $$...$$', () => {
  assert.equal(
    normalizeLatex('công thức $Cost = 10^8 / bw$ và $x$'),
    'công thức $$Cost = 10^8 / bw$$ và $$x$$',
  );
  assert.equal(normalizeLatex('đã đúng $$E = mc^2$$'), 'đã đúng $$E = mc^2$$');
  assert.equal(normalizeLatex('giá 5$ thôi'), 'giá 5$ thôi');
  assert.deepEqual(normalizeLatex({ a: ['$y$'], n: 1 }), { a: ['$$y$$'], n: 1 });
});
