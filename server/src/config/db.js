const { Pool } = require('pg');

function createPool(connectionString = process.env.DATABASE_URL) {
  if (!connectionString) {
    throw new Error('Thiếu biến môi trường DATABASE_URL.');
  }
  const useSsl = process.env.DB_SSL === 'true';
  return new Pool({
    connectionString,
    max: Number(process.env.DB_POOL_MAX) || 10,
    idleTimeoutMillis: 30_000,
    connectionTimeoutMillis: 5_000,
    ...(useSsl ? { ssl: { rejectUnauthorized: false } } : {}),
  });
}

let defaultPool = null;

function getPool() {
  if (!defaultPool) {
    defaultPool = createPool();
  }
  return defaultPool;
}

async function query(text, params, pool = getPool()) {
  return pool.query(text, params);
}

/**
 * Chạy một khối thao tác SQL trong cùng giao dịch ACID.
 * Tự động COMMIT khi thành công và ROLLBACK nếu có ngoại lệ.
 */
async function withTransaction(fn, pool = getPool()) {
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

async function pingDb(pool = getPool()) {
  try {
    const res = await pool.query('SELECT NOW() AS now');
    return { ok: true, serverTime: res.rows[0].now };
  } catch (err) {
    return { ok: false, message: err.message };
  }
}

async function closePool() {
  if (defaultPool) {
    const p = defaultPool;
    defaultPool = null;
    await p.end();
  }
}

module.exports = { createPool, getPool, query, withTransaction, pingDb, closePool };
