const test = require('node:test');
const assert = require('node:assert/strict');
const { buildAppOptions } = require('../../src/index');

test('Chỉ truyền Postgres, dịch vụ token và bộ kiểm tra Google vào app', () => {
  const pool = { query() {} };
  const tokens = { verifyAccess() {} };
  const verifyGoogle = async () => ({});
  const opts = buildAppOptions({
    env: { trustProxy: false, adminEmails: ['admin@uit.edu.vn'], corsOrigins: ['http://localhost:5173'] },
    pool,
    tokens,
    verifyGoogle,
  });
  assert.deepEqual(Object.keys(opts).sort(), [
    'adminEmails',
    'corsOrigins',
    'pgPool',
    'tokens',
    'trustProxy',
    'verifyGoogle',
  ]);
  assert.equal(opts.pgPool, pool);
});
