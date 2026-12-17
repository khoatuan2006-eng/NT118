// Chạy: npm test  (dùng node:test có sẵn, không cần thư viện test)
const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const { createApp } = require('../../src/app');
const { GeminiError } = require('../../src/gemini');

// Gemini giả: ghi lại prompt để kiểm tra, không gọi mạng
const calls = [];
const fakeGemini = {
  mock: false,
  async check() {
    return { ok: true };
  },
  model: 'fake-model',
  async generate(prompt, history = []) {
    calls.push({ prompt, history });
    if (prompt.includes('LOI_GEMINI')) throw new GeminiError('Gemini báo lỗi: thử', 502);
    return `tra-loi:${prompt.length}`;
  },
};

let server;
let base;

before(async () => {
  server = createApp(fakeGemini, { tokens: { verifyAccess: async (token) => ({ uid: token }) } }).listen(
    0,
    '127.0.0.1',
  );
  await new Promise((r) => server.once('listening', r));
  base = `http://127.0.0.1:${server.address().port}`;
});

after(() => server.close());

async function post(path, body) {
  const res = await fetch(base + path, {
    method: 'POST',
    headers: { Authorization: 'Bearer test', 'Content-Type': 'application/json' },
    body: typeof body === 'string' ? body : JSON.stringify(body),
  });
  return { status: res.status, body: await res.json() };
}

test('GET /api/health trả về trạng thái', async () => {
  const res = await fetch(`${base}/api/health`);
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), {
    ok: true,
    name: 'NoteCraft',
    gemini: true,
    model: 'fake-model',
    mock: false,
    authRequired: true,
  });
});

test('POST /api/chat gửi kèm ghi chú và lịch sử', async () => {
  calls.length = 0;
  const { status, body } = await post('/api/chat', {
    message: 'Đạo hàm là gì?',
    note: { title: 'Giải tích', content: 'Đạo hàm của $$x^2$$ là $$2x$$' },
    history: [
      { role: 'user', text: 'chào' },
      { role: 'model', text: 'chào bạn' },
      { role: 'user', text: '  ' },
    ],
  });
  assert.equal(status, 200);
  assert.match(body.reply, /^tra-loi:/);
  assert.match(calls[0].prompt, /# Giải tích/);
  assert.match(calls[0].prompt, /Câu hỏi: Đạo hàm là gì\?/);
  assert.equal(calls[0].history.length, 2, 'bỏ lượt rỗng');
});

test('POST /api/chat thiếu message thì 400', async () => {
  const { status, body } = await post('/api/chat', { message: '   ' });
  assert.equal(status, 400);
  assert.match(body.error, /message/);
});

test('POST /api/summarize và /api/explain', async () => {
  const s = await post('/api/summarize', { title: 'A', content: 'Nội dung' });
  assert.equal(s.status, 200);
  assert.ok(s.body.summary);

  const e = await post('/api/explain', { latex: '\\frac{a}{b}', context: 'Phân số' });
  assert.equal(e.status, 200);
  assert.ok(e.body.explanation);
  assert.match(calls.at(-1).prompt, /\$\$\\frac\{a\}\{b\}\$\$/);
});

test('POST /api/check', async () => {
  const checked = await post('/api/check', { latex: 'x^2', uncertain: ['2'] });
  assert.equal(checked.status, 200);
  assert.ok(checked.body.corrected);
  assert.match(calls.at(-1).prompt, /x\^2/);
});

test('Lỗi từ Gemini trả về 502 kèm thông báo', async () => {
  const { status, body } = await post('/api/chat', { message: 'LOI_GEMINI' });
  assert.equal(status, 502);
  assert.match(body.error, /Gemini/);
});

test('Body sai JSON và API không tồn tại', async () => {
  const bad = await post('/api/chat', '{khong-phai-json');
  assert.equal(bad.status, 400);
  const res = await fetch(`${base}/api/khong-co`);
  assert.equal(res.status, 404);
});

test('AI ở /api/v1/ai/* giống /api/*, tóm tắt có các kiểu', async () => {
  const chat = await post('/api/v1/ai/chat', { message: 'Xin chào' });
  assert.equal(chat.status, 200);
  assert.ok(chat.body.reply);

  const guide = await post('/api/v1/ai/summarize', { content: 'Nội dung', style: 'study_guide' });
  assert.equal(guide.status, 200);
  assert.match(calls.at(-1).prompt, /đề cương ôn tập/);
  await post('/api/v1/ai/summarize', { content: 'Nội dung', style: 'brief' });
  assert.match(calls.at(-1).prompt, /2–3 câu/);
  await post('/api/summarize', { content: 'Nội dung' });
  assert.match(calls.at(-1).prompt, /gạch đầu dòng/, 'mặc định như cũ cho app bản hiện tại');
  assert.equal((await post('/api/v1/ai/summarize', { content: 'x', style: 'dai' })).status, 400);
});
