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
  // /check dùng generateContent (JSON). Gemini giả luôn "nói đúng" để test việc thay số bác bỏ.
  async generateContent(payload) {
    checkCalls.push(payload);
    const input = JSON.parse(payload.contents[0].parts.at(-1).text.split('\n')[1]);
    const recognized = input.latex === 'x^2' ? 'x^3' : input.latex;
    const reply = {
      recognized,
      recognitionChanges: [],
      kind: 'identity',
      meaning: 'correct',
      issues: [],
      correctFormula: '',
      note: 'Gemini giả luôn nói đúng.',
    };
    return { parts: [{ text: JSON.stringify(reply) }], model: 'fake-model' };
  },
};
const checkCalls = [];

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

// uid khác nhau để các test không cùng ăn hạn mức AI mỗi phút của một tài khoản.
async function post(path, body, uid = 'test') {
  const res = await fetch(base + path, {
    method: 'POST',
    headers: { Authorization: `Bearer ${uid}`, 'Content-Type': 'application/json' },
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

test('POST /api/check: app cũ chỉ gửi latex + uncertain vẫn nhận corrected', async () => {
  checkCalls.length = 0;
  const checked = await post('/api/check', { latex: 'x^2', uncertain: ['2'] }, 'check');
  assert.equal(checked.status, 200);
  assert.equal(checked.body.corrected, 'x^3');
  assert.match(checkCalls.at(-1).contents[0].parts.at(-1).text, /"uncertain":\["2"\]/);
});

test('POST /api/v1/ai/check: gửi ảnh, đánh dấu, ngữ cảnh; thay số bác bỏ kết luận sai của AI', async () => {
  checkCalls.length = 0;
  const { status, body } = await post(
    '/api/v1/ai/check',
    {
      latex: '(a+b)^2=a^2+b^2',
      marked: '(a+b)^⟦2|0.41⟧=a^2+b^2',
      image: { mimeType: 'image/png', data: 'iVBORw0KGgo=' },
      context: 'Hằng đẳng thức',
    },
    'check',
  );
  assert.equal(status, 200);
  const [image, input] = checkCalls.at(-1).contents[0].parts;
  assert.equal(image.inlineData.mimeType, 'image/png');
  assert.match(input.text, /⟦2\|0\.41⟧/);
  assert.match(input.text, /Hằng đẳng thức/);
  assert.equal(body.corrected, '(a+b)^2=a^2+b^2');
  assert.equal(body.kind, 'identity');
  assert.equal(body.meaning, 'incorrect', 'Gemini giả nói đúng nhưng thay số thấy sai');
  assert.equal(body.numericCheck.holds, false);

  const badImage = await post(
    '/api/v1/ai/check',
    {
      latex: 'x',
      image: { mimeType: 'image/gif', data: 'AAAA' },
    },
    'check',
  );
  assert.equal(badImage.status, 400);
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
