const test = require('node:test');
const assert = require('node:assert/strict');
const { buildAppOptions } = require('../../src/index');

test('Chỉ truyền Postgres, dịch vụ token, bộ kiểm tra Google, gửi email và cấu hình Admin vào app', () => {
  const pool = { query() {} };
  const tokens = { verifyAccess() {} };
  const verifyGoogle = async () => ({});
  const env = {
    trustProxy: false,
    googleClientIds: ['web.apps.googleusercontent.com'],
    adminEmails: ['admin@example.com'],
    corsOrigins: [],
    adminWebDir: 'off',
    statsTimezone: 'Asia/Ho_Chi_Minh',
    agentMaxSteps: 5,
    geminiApiKey: 'không được lọt vào app',
    jwtSecret: 'j'.repeat(40),
    emailCodeSecret: null,
    smtp: { host: 'smtp.example.com', pass: 'không được lọt vào app' },
  };
  const mailer = { kind: 'smtp', send: async () => {} };
  const opts = buildAppOptions({ env, pool, tokens, verifyGoogle, mailer });
  assert.deepEqual(Object.keys(opts).sort(), [
    'adminEmails',
    'adminWebDir',
    'agentMaxSteps',
    'corsOrigins',
    'emailCodeSecret',
    'mailer',
    'pgPool',
    'statsTimezone',
    'tokens',
    'trustProxy',
    'verifyGoogle',
  ]);
  assert.equal(opts.pgPool, pool);
  assert.deepEqual(opts.adminEmails, ['admin@example.com']);
  assert.equal(opts.mailer, mailer);
  // Khóa HMAC suy ra từ JWT_SECRET nhưng không trùng JWT_SECRET.
  assert.match(opts.emailCodeSecret, /^[0-9a-f]{64}$/);
  assert.notEqual(opts.emailCodeSecret, env.jwtSecret);
});
