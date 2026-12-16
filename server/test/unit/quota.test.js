const { test } = require('node:test');
const assert = require('node:assert/strict');
const { createGemini } = require('../../src/gemini');
const ok = () => Response.json({ candidates: [{ content: { parts: [{ text: 'OK' }] } }] });
function setup(t, responses) {
  let elapsed = 0;
  const calls = [];
  t.mock.method(global, 'fetch', async (url, init) => {
    calls.push([url.split('/').at(-1).split(':')[0], init.headers['x-goog-api-key']]);
    return responses.shift() || ok();
  });
  const gemini = createGemini({
    apiKey: 'primary',
    backupKey: 'backup',
    model: 'a',
    fallback: 'b',
    limits: { a: 1, b: 1 },
    now: () => elapsed,
  });
  return { calls, ask: () => gemini.generate('test'), advance: (ms) => (elapsed += ms) };
}
test('RPM theo model và phục hồi sau cửa sổ 60 giây', async (t) => {
  const { calls, ask, advance } = setup(t, []);
  await ask();
  await ask();
  await assert.rejects(ask, { status: 429, retryAfter: 60 });
  advance(60000);
  await ask();
  assert.deepEqual(calls, [
    ['a', 'primary'],
    ['b', 'primary'],
    ['a', 'primary'],
  ]);
});
test('429 không rõ phạm vi dừng cả nhóm, không đổi key', async (t) => {
  const { calls, ask, advance } = setup(t, [
    Response.json({}, { status: 429, headers: { 'Retry-After': '90' } }),
  ]);
  await assert.rejects(ask, { status: 429, retryAfter: 90 });
  advance(61000);
  await assert.rejects(ask, { status: 429, retryAfter: 29 });
  assert.equal(calls.length, 1);
});
test('Chỉ chuyển model khi có giới hạn theo model hoặc lỗi tạm thời', async (t) => {
  const violation = { quotaId: 'RequestsPerMinutePerModel', quotaDimensions: { model: 'a' } };
  const { calls, ask, advance } = setup(t, [
    Response.json({ error: { details: [{ violations: [violation] }] } }, { status: 429 }),
    ok(),
    Response.json({}, { status: 503 }),
    ok(),
  ]);
  await ask();
  advance(61000);
  await ask();
  assert.deepEqual(calls, [
    ['a', 'primary'],
    ['b', 'primary'],
    ['a', 'primary'],
    ['b', 'primary'],
  ]);
});
test('Thay key sai một lần, giữ chung hạn mức', async (t) => {
  const { calls, ask } = setup(t, [
    Response.json({ error: { details: [{ reason: 'API_KEY_INVALID' }] } }, { status: 400 }),
  ]);
  await ask();
  await ask();
  assert.deepEqual(calls, [
    ['a', 'primary'],
    ['a', 'backup'],
    ['b', 'backup'],
  ]);
});
test('Lỗi dữ liệu không gửi lại', async (t) => {
  const { calls, ask } = setup(t, [Response.json({}, { status: 400 })]);
  await assert.rejects(ask, { status: 502 });
  assert.equal(calls.length, 1);
});
