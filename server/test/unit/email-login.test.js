const test = require('node:test');
const assert = require('node:assert/strict');
const { startTestServer } = require('../helpers/server');
const { createTokenService } = require('../../src/auth/tokens');
const {
  displayEmail,
  emailKey,
  newCode,
  hashCode,
  codeSecret,
  sameHash,
} = require('../../src/auth/email-code');
const { createMailer, loginCodeMessage } = require('../../src/services/mailer');

test('Email: hiển thị giữ nguyên hoa thường, chỉ so khớp không phân biệt hoa thường', () => {
  assert.equal(displayEmail('  An.Nguyen+hoc@Gmail.com '), 'An.Nguyen+hoc@Gmail.com');
  assert.equal(emailKey('  An.Nguyen+hoc@Gmail.com '), 'an.nguyen+hoc@gmail.com');
  // Không chuẩn hóa dấu chấm / phần "+" của Gmail.
  assert.notEqual(emailKey('a.n@gmail.com'), emailKey('an@gmail.com'));
  assert.equal(displayEmail('   '), null);
  assert.equal(emailKey(undefined), null);
});

test('Mã 6 số ngẫu nhiên, chỉ lưu HMAC gắn với email', () => {
  for (let i = 0; i < 200; i++) assert.match(newCode(), /^\d{6}$/);
  const secret = 's'.repeat(40);
  const hash = hashCode(secret, 'a@b.vn', '012345');
  assert.match(hash, /^[0-9a-f]{64}$/);
  assert.ok(sameHash(hash, hashCode(secret, 'a@b.vn', '012345')));
  assert.ok(!sameHash(hash, hashCode(secret, 'c@b.vn', '012345')), 'cùng mã khác email thì khác hash');
  assert.ok(!sameHash(hash, hashCode('k'.repeat(40), 'a@b.vn', '012345')));
  assert.ok(!sameHash(hash, 'ngan'));
});

test('Khóa HMAC: ưu tiên EMAIL_CODE_SECRET, không thì suy ra từ JWT_SECRET', () => {
  assert.equal(codeSecret({ emailCodeSecret: 'riêng', jwtSecret: 'j'.repeat(40) }), 'riêng');
  const derived = codeSecret({ jwtSecret: 'j'.repeat(40) });
  assert.match(derived, /^[0-9a-f]{64}$/);
  assert.equal(derived, codeSecret({ jwtSecret: 'j'.repeat(40) }));
  assert.equal(codeSecret({}), null);
});

test('Mailer: dev in ra console, production thiếu SMTP thì tắt', async () => {
  assert.equal(createMailer({ production: true }), null);
  const lines = [];
  const mailer = createMailer({ log: { log: (line) => lines.push(line) } });
  assert.equal(mailer.kind, 'console');
  await mailer.send(loginCodeMessage({ to: 'An@uit.edu.vn', code: '048213', minutes: 10 }));
  assert.match(lines[0], /An@uit\.edu\.vn: 048213 là mã đăng nhập NoteCraft/);
  assert.equal(createMailer({ host: 'smtp.example.com', user: 'u', pass: 'p' }).kind, 'smtp');
});

test('Thư mã đăng nhập: mã ở đầu tiêu đề, có thời hạn', () => {
  const message = loginCodeMessage({ to: 'a@b.vn', code: '123456', minutes: 10 });
  assert.match(message.subject, /^123456 /);
  assert.match(message.text, /10 phút/);
  assert.match(message.html, /123456/);
});

test('API email: thiếu mailer báo 503, dữ liệu sai báo 400 trước khi chạm DB', async (t) => {
  const tokens = createTokenService({ secret: 's'.repeat(40) });
  const db = {
    query: async () => {
      throw new Error('không được gọi DB');
    },
  };
  const post = (base, path, body) =>
    fetch(base + path, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    }).then(async (res) => ({ status: res.status, data: await res.json() }));

  const off = await startTestServer(t, { tokens, pgPool: db });
  const disabled = await post(off, '/api/v1/auth/email/start', { email: 'a@b.vn' });
  assert.equal(disabled.status, 503);
  assert.equal(disabled.data.code, 'EMAIL_UNAVAILABLE');

  const on = await startTestServer(t, {
    tokens,
    pgPool: db,
    mailer: { kind: 'test', send: async () => {} },
    emailCodeSecret: 'x'.repeat(40),
  });
  for (const [path, body] of [
    ['/api/v1/auth/email/start', { email: 'khong-phai-email' }],
    ['/api/v1/auth/email/start', { email: 'a@b.vn', extra: 1 }],
    ['/api/v1/auth/email/verify', { email: 'a@b.vn', code: '12345' }],
    ['/api/v1/auth/email/verify', { email: 'a@b.vn', code: 'abcdef' }],
  ]) {
    const res = await post(on, path, body);
    assert.equal(res.status, 400, JSON.stringify(body));
    assert.equal(res.data.code, 'VALIDATION_ERROR');
  }
});
