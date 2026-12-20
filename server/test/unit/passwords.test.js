const test = require('node:test');
const assert = require('node:assert/strict');
const { hashPassword, verifyPassword, passwordProblem } = require('../../src/auth/passwords');
const { createLoginThrottle } = require('../../src/services/login-throttle');

test('Mật khẩu Admin: băm scrypt có salt, so khớp đúng/sai, từ chối mật khẩu yếu', async () => {
  const a = await hashPassword('mot-mat-khau-dai');
  const b = await hashPassword('mot-mat-khau-dai');
  assert.match(a, /^scrypt\$32768\$8\$1\$[\w-]+\$[\w-]+$/);
  assert.notEqual(a, b); // salt khác nhau
  assert.equal(await verifyPassword('mot-mat-khau-dai', a), true);
  assert.equal(await verifyPassword('mot-mat-khau-dal', a), false);
  assert.equal(await verifyPassword('mot-mat-khau-dai', null), false);
  assert.equal(await verifyPassword('mot-mat-khau-dai', 'hong$dang'), false);
  assert.equal(await verifyPassword('x'.repeat(500), a), false);
  // Unicode dựng sẵn và tổ hợp được coi là một
  const vi = await hashPassword('mật khẩu tiếng Việt');
  assert.equal(await verifyPassword('mật khẩu tiếng Việt'.normalize('NFD'), vi), true);

  assert.match(passwordProblem('ngan'), /ít nhất 10/);
  assert.match(passwordProblem(' '.repeat(12)), /khoảng trắng/);
  assert.equal(passwordProblem('du-dai-roi-nhe'), null);
  await assert.rejects(hashPassword('ngan'), /ít nhất 10/);
});

test('Chặn dò mật khẩu: khóa sau N lần sai trong cửa sổ, hết cửa sổ hoặc reset thì mở', () => {
  let now = 0;
  const th = createLoginThrottle({ maxFailures: 3, windowMs: 60_000, maxEntries: 2, now: () => now });
  th.fail('a');
  th.fail('a');
  assert.equal(th.blockedFor('a'), 0);
  th.fail('a');
  assert.equal(th.blockedFor('a'), 60);
  now = 30_000;
  assert.equal(th.blockedFor('a', 'khac'), 30);
  now = 60_000;
  assert.equal(th.blockedFor('a'), 0);
  th.fail('b');
  th.fail('b');
  th.fail('b');
  th.reset('b');
  assert.equal(th.blockedFor('b'), 0);
  // Giới hạn số khóa (maxEntries = 2): khóa mới đẩy khóa cũ nhất ra
  th.fail('c');
  th.fail('c');
  th.fail('c');
  th.fail('d');
  th.fail('e');
  assert.equal(th.blockedFor('c'), 0);
});
