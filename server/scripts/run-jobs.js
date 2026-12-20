// Chạy dọn dẹp định kỳ MỘT lần rồi thoát: npm run jobs:once
// Dùng khi BACKGROUND_JOBS=false và hạ tầng tự lên lịch (cron, Cloud Scheduler, Kubernetes CronJob...).
const { loadEnv } = require('../src/config/env');
const { createPool } = require('../src/config/db');
const { runMaintenance } = require('../src/services/jobs');

async function main() {
  const env = loadEnv();
  if (!env.databaseUrl) throw new Error('Thiếu DATABASE_URL');
  const pool = createPool(env.databaseUrl, { ssl: env.dbSsl, max: 3 });
  try {
    const result = await runMaintenance(pool, { aiLogRetentionDays: env.aiLogRetentionDays });
    console.log(
      result.skipped
        ? '[i] Một bản khác đang dọn dẹp, bỏ qua lần này.'
        : `[OK] Thùng rác: ${result.trashPurged} ghi chú, phiên hết hạn: ${result.sessionsDeleted}, nhật ký AI cũ: ${result.aiLogsDeleted}`,
    );
  } finally {
    await pool.end();
  }
}

main().catch((err) => {
  console.error('[!]', err.message);
  process.exitCode = 1;
});
