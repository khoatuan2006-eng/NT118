const test = require('node:test');
const assert = require('node:assert/strict');
const { buildAppOptions } = require('../../src/index');

test('Postgres chỉ vào pgPool, Firestore chỉ vào db', () => {
  const pool = { query() {} };
  const firestore = { collection() {} };
  const opts = buildAppOptions({
    env: { trustProxy: false },
    pool,
    fbAuth: { verify() {} },
    legacy: { db: firestore, ready() {} },
  });
  assert.equal(opts.pgPool, pool);
  assert.equal(opts.db, firestore);
  assert.notEqual(opts.db, pool);
});
