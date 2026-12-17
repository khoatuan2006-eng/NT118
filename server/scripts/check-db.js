// Kiểm tra kết nối PostgreSQL và phiên bản schema: npm run check:db
const { loadEnv } = require('../src/config/env');
const { createPool, pingDb } = require('../src/config/db');

async function main() {
  const env = loadEnv();
  if (!env.databaseUrl) throw new Error('Thiếu DATABASE_URL trong .env');
  const pool = createPool(env.databaseUrl, { ssl: env.dbSsl });
  try {
    const status = await pingDb(pool);
    if (!status.ok) throw new Error(status.message);
    const applied = await pool
      .query('SELECT version FROM schema_migrations ORDER BY version')
      .catch(() => ({ rows: [] }));
    console.log(
      '[OK] PostgreSQL. Migration đã chạy:',
      applied.rows.map((r) => r.version).join(', ') || '(chưa có, chạy npm run db:migrate)',
    );
  } finally {
    await pool.end();
  }
}
main().catch((err) => {
  console.error('[!]', err.message);
  process.exitCode = 1;
});
