const test = require('node:test');
const assert = require('node:assert/strict');
const { buildAppOptions } = require('../../src/index');

test('Chỉ truyền Postgres, dịch vụ token, bộ kiểm tra Google và cấu hình Admin vào app', () => {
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
  };
  const opts = buildAppOptions({ env, pool, tokens, verifyGoogle });
  assert.deepEqual(Object.keys(opts).sort(), [
    'adminEmails',
    'adminWebDir',
    'agentMaxSteps',
    'corsOrigins',
    'pgPool',
    'statsTimezone',
    'tokens',
    'trustProxy',
    'verifyGoogle',
  ]);
  assert.equal(opts.pgPool, pool);
  assert.deepEqual(opts.adminEmails, ['admin@example.com']);
});
