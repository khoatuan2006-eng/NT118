const test = require('node:test');
const assert = require('node:assert/strict');
const { buildAppOptions } = require('../../src/index');

test('Chỉ truyền Postgres, dịch vụ token và bộ kiểm tra Google vào app', () => {
  const pool = { query() {} };
  const tokens = { verifyAccess() {} };
  const verifyGoogle = async () => ({});
  const opts = buildAppOptions({ env: { trustProxy: false }, pool, tokens, verifyGoogle });
  assert.deepEqual(Object.keys(opts).sort(), ['pgPool', 'tokens', 'trustProxy', 'verifyGoogle']);
  assert.equal(opts.pgPool, pool);
});
