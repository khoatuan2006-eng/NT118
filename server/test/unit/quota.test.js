const { test } = require('node:test');
const assert = require('node:assert/strict');
const { createGemini } = require('../../src/gemini');
const { loadEnv } = require('../../src/config/env');
const ok = () => Response.json({ candidates: [{ content: { parts: [{ text: 'OK' }] } }] });
function setup(t, responses, options = {}) {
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
    ...options,
  });
  return { gemini, calls, ask: () => gemini.generate('test'), advance: (ms) => (elapsed += ms) };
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

const POOL = { apiKey: 'k1', apiKeys: ['k1', 'k2', 'k3'], backupKey: '' };
const INVALID = () => Response.json({ error: { details: [{ reason: 'API_KEY_INVALID' }] } }, { status: 400 });

test('Xoay vòng: dùng hết model chính trên mọi khóa rồi mới sang model dự phòng', async (t) => {
  const { calls, ask, advance } = setup(t, [], POOL);
  for (let i = 0; i < 6; i++) await ask();
  assert.deepEqual(calls, [
    ['a', 'k1'],
    ['a', 'k2'],
    ['a', 'k3'],
    ['b', 'k1'],
    ['b', 'k2'],
    ['b', 'k3'],
  ]);
  await assert.rejects(ask, { status: 429, retryAfter: 60 });
  advance(60000);
  await ask();
  assert.deepEqual(calls.at(-1), ['a', 'k1']);
});

test('Xoay vòng: gọi song song được chia đều cho các khóa', async (t) => {
  const { calls, ask } = setup(t, [], { ...POOL, limits: { a: 5, b: 5 } });
  await Promise.all(Array.from({ length: 6 }, ask));
  assert.deepEqual(
    calls.map(([, key]) => key),
    ['k1', 'k2', 'k3', 'k1', 'k2', 'k3'],
  );
});

test('Một khóa hết hạn mức: yêu cầu đó sang khóa khác ngay, khóa kia nghỉ đủ thời gian', async (t) => {
  const { gemini, calls, ask, advance } = setup(
    t,
    [Response.json({}, { status: 429, headers: { 'Retry-After': '90' } })],
    { ...POOL, limits: { a: 5, b: 5 } },
  );
  await ask();
  await ask();
  await ask();
  assert.deepEqual(
    calls.map(([, key]) => key),
    ['k1', 'k2', 'k3', 'k2'],
  );
  assert.deepEqual(gemini.status().buckets[0], {
    model: 'a',
    rpm: 15,
    usedLastMinute: 4,
    keysPaused: 1,
    pausedUntil: null,
  });
  advance(91000);
  await ask();
  assert.equal(calls.at(-1)[1], 'k1');
});

test('Mọi khóa đều hết hạn mức: báo thời gian chờ ngắn nhất', async (t) => {
  const limit = (s) => Response.json({}, { status: 429, headers: { 'Retry-After': String(s) } });
  const { calls, ask } = setup(t, [limit(90), limit(20), limit(50)], POOL);
  await assert.rejects(ask, { status: 429, retryAfter: 20 });
  assert.equal(calls.length, 3);
});

test('Khóa bị từ chối thì bỏ qua 10 phút, không làm hỏng yêu cầu', async (t) => {
  const { gemini, calls, ask, advance } = setup(t, [INVALID()], { ...POOL, limits: { a: 5, b: 5 } });
  await ask();
  await ask();
  await ask();
  assert.deepEqual(
    calls.map(([, key]) => key),
    ['k1', 'k2', 'k3', 'k2'],
  );
  assert.equal(gemini.status().keysRejected, 1);
  advance(600000);
  await ask();
  assert.equal(calls.at(-1)[1], 'k1');
  assert.equal(gemini.status().keysRejected, 0);
});

test('Mọi khóa đều bị từ chối: báo lỗi cấu hình, không báo hết hạn mức', async (t) => {
  const { calls, ask } = setup(t, [INVALID(), INVALID(), INVALID()], POOL);
  await assert.rejects(ask, { status: 502 });
  await assert.rejects(ask, { status: 502 });
  assert.equal(calls.length, 3);
});

test('Model quá tải thì đổi model, không thử lại model đó bằng khóa khác', async (t) => {
  const { calls, ask } = setup(t, [Response.json({}, { status: 503 })], POOL);
  await ask();
  assert.deepEqual(
    calls.map(([model]) => model),
    ['a', 'b'],
  );
});

test('Kiểm tra khi khởi động đếm khóa dùng được; trạng thái không lộ khóa', async (t) => {
  const { gemini } = setup(t, [INVALID()], POOL);
  assert.deepEqual(await gemini.check(), {
    ok: true,
    message: 'Gemini sẵn sàng, model a, 2/3 khóa dùng được',
  });
  assert.equal(gemini.status().keys, 3);
  assert.doesNotMatch(JSON.stringify(gemini.status()), /k[123]/);
});

test('Đọc GEMINI_API_KEYS cách nhau bởi dấu phẩy', () => {
  const env = loadEnv({ GEMINI_API_KEYS: 'x1, x2,,x3 ' });
  assert.deepEqual(env.gemini.apiKeys, ['x1', 'x2', 'x3']);
  assert.equal(createGemini(env.gemini).mock, false);
});

test('Khóa dự phòng trùng khóa trong vòng xoay thì không tính là đang dùng dự phòng', async (t) => {
  const { gemini, ask } = setup(t, [], { ...POOL, backupKey: 'k2' });
  await ask();
  assert.equal(gemini.status().usingBackup, false);
  assert.equal(gemini.status().hasBackupKey, false);
  const single = setup(t, [INVALID()]);
  await single.ask();
  assert.equal(single.gemini.status().usingBackup, true);
});
