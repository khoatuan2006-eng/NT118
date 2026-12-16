const fs = require('node:fs');
const path = require('node:path');
const { createPool } = require('../src/config/db');

const MIGRATIONS_DIR = path.join(__dirname, '../migrations');

async function runMigrations(connectionString, { ssl = false } = {}) {
  const pool = createPool(connectionString, { ssl });
  const client = await pool.connect();
  try {
    // Chỉ một tiến trình được chạy migration tại một thời điểm (vd. 2 container khởi động cùng lúc)
    await client.query("SELECT pg_advisory_lock(hashtext('notecraft_migrations'))");
    await client.query(`
      CREATE TABLE IF NOT EXISTS schema_migrations (
        version    VARCHAR(120) PRIMARY KEY,
        applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
      )
    `);

    const applied = new Set(
      (await client.query('SELECT version FROM schema_migrations')).rows.map((r) => r.version),
    );

    const files = fs
      .readdirSync(MIGRATIONS_DIR)
      .filter((f) => f.endsWith('.sql'))
      .sort();

    let count = 0;
    for (const file of files) {
      if (applied.has(file)) continue;
      const sql = fs.readFileSync(path.join(MIGRATIONS_DIR, file), 'utf8');
      await client.query('BEGIN');
      try {
        await client.query(sql);
        await client.query('INSERT INTO schema_migrations (version) VALUES ($1)', [file]);
        await client.query('COMMIT');
        console.log('[MIGRATE] Applied:', file);
        count++;
      } catch (err) {
        await client.query('ROLLBACK');
        throw new Error(`Migration ${file} thất bại: ${err.message}`, { cause: err });
      }
    }

    if (count === 0) console.log('[MIGRATE] Cơ sở dữ liệu đã ở phiên bản mới nhất.');
  } finally {
    await client.query("SELECT pg_advisory_unlock(hashtext('notecraft_migrations'))").catch(() => {});
    client.release();
    await pool.end();
  }
}

if (require.main === module) {
  const { loadEnv } = require('../src/config/env');
  const env = loadEnv();
  runMigrations(env.databaseUrl, { ssl: env.dbSsl }).catch((err) => {
    console.error(err.message);
    process.exit(1);
  });
}

module.exports = { runMigrations };
