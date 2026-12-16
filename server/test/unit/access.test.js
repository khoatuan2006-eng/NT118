const { test } = require('node:test');
const assert = require('node:assert/strict');
const { once } = require('node:events');
const { createApp } = require('../../src/app');
const { createGemini, GeminiError } = require('../../src/gemini');
const { createFirebaseAuth } = require('../../src/config/firebaseAdmin');

async function fixture(t, options = {}, overrides = {}) {
  const calls = [];
  const provider = {
    mock: false,
    model: 'test',
    check: async () => ({ ok: false }),
    async generate(prompt) {
      calls.push(prompt);
      return 'ok';
    },
    ...overrides,
  };
  const verify = async (token) => {
    if (token === 'expired') throw Object.assign(Error('private'), { code: 'auth/id-token-expired' });
    if (token === 'outage') throw Error('private');
    return { uid: token.split('.')[0] };
  };
  const server = createApp(provider, { verify, ...options }).listen(0, '127.0.0.1');
  t.after(() => server.close());
  await once(server, 'listening');
  const base = 'http://127.0.0.1:' + server.address().port;
  async function post(path, token, body = { message: 'test' }) {
    const res = await fetch(base + '/api/' + path, {
      method: 'POST',
      headers: { 'content-type': 'application/json', ...(token && { authorization: 'Bearer ' + token }) },
      body: JSON.stringify(body),
    });
    const data = await res.json();
    if (res.status >= 400) {
      assert.equal(data.requestId, res.headers.get('x-request-id'));
      assert.ok(data.error && data.code);
      assert.doesNotMatch(JSON.stringify(data), /private/);
    }
    return { status: res.status, data, headers: res.headers };
  }
  return { base, post, calls };
}

test('Tất cả API AI từ chối khách, token hết hạn và lỗi xác thực', async (t) => {
  const { post, calls } = await fixture(t);
  for (const path of ['chat', 'summarize', 'explain', 'check']) {
    assert.equal((await post(path)).status, 401);
    assert.equal((await post(path, 'expired')).status, 401);
  }
  assert.equal((await post('chat', 'outage')).status, 503);
  assert.equal(calls.length, 0);
});

test('Firebase Admin thật từ chối token sai định dạng', async (t) => {
  const { post } = await fixture(t, { verify: createFirebaseAuth({ projectId: 'demo-notecraft' }).verify });
  assert.equal((await post('chat', 'invalid')).status, 401);
});

test('Hạn mức theo UID dùng chung cho các API, độc lập giữa hai tài khoản', async (t) => {
  const { post, calls } = await fixture(t, { perMinute: 1 });
  assert.equal((await post('chat', 'A.first')).status, 200);
  const limited = await post('explain', 'A.second', { latex: 'x' });
  assert.equal(limited.status, 429);
  assert.ok(limited.headers.has('retry-after'));
  assert.equal((await post('chat', 'B')).status, 200);
  assert.equal(calls.length, 2);
});

test('Giới hạn theo IP trước khi xác thực', async (t) => {
  const { post } = await fixture(t, { perIp: 1 });
  assert.equal((await post('chat')).status, 401);
  assert.equal((await post('chat')).status, 429);
});

test('Chặn dữ liệu sai và lịch sử quá lớn trước khi gọi Gemini', async (t) => {
  const { post, calls } = await fixture(t);
  for (const extra of [
    { uid: 'B' },
    { history: [{ role: 'system', text: 'x' }] },
    { history: Array(4).fill({ role: 'model', text: 'a'.repeat(11000) }) },
    { note: { content: 'x'.repeat(20001) } },
  ]) {
    assert.equal((await post('chat', 'A', { message: 'x', ...extra })).status, 400);
  }
  assert.equal((await post('chat', 'A', { message: 'x'.repeat(270000) })).status, 413);
  assert.equal(calls.length, 0);
});

test('Health công khai báo model lỗi, không chuyển tiếp lỗi nội bộ', async (t) => {
  const { base, post } = await fixture(
    t,
    {},
    {
      generate: async () => {
        throw new GeminiError('private', 429);
      },
    },
  );
  const res = await fetch(base + '/api/health');
  assert.equal((await res.json()).gemini, false);
  assert.equal((await post('chat', 'A')).data.code, 'GEMINI_QUOTA');
});

test('Chế độ mẫu không yêu cầu tài khoản', async (t) => {
  const { post } = await fixture(t, {}, createGemini({ apiKey: '' }));
  assert.equal((await post('chat')).status, 200);
});
