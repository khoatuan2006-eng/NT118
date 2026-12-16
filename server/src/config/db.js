const { Pool } = require('pg');

function createPool(connectionString, { ssl = false, max = 10 } = {}) {
  if (!connectionString) throw new Error('Thiếu DATABASE_URL.');
  return new Pool({
    connectionString,
    max,
    idleTimeoutMillis: 30_000,
    connectionTimeoutMillis: 5_000,
    ...(ssl ? { ssl: { rejectUnauthorized: false } } : {}), // TODO(deploy): dùng CA của Supabase
  });
}

/** Chạy fn trong một transaction: COMMIT khi thành công, ROLLBACK khi có lỗi. */
async function withTransaction(fn, pool) {
  if (!pool) throw new Error('withTransaction cần truyền pool.');

  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    const result = await fn(client);
    await client.query('COMMIT');
    return result;
  } catch (err) {
    await client.query('ROLLBACK').catch(() => {});
    throw err;
  } finally {
    client.release();
  }
}

async function pingDb(pool) {
  try {
    const res = await pool.query('SELECT NOW() AS now');
    return { ok: true, serverTime: res.rows[0].now };
  } catch (err) {
    return { ok: false, message: err.message };
  }
}

module.exports = { createPool, withTransaction, pingDb };
