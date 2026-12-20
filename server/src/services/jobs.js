const { withTransaction } = require('../config/db');
const { purgeExpiredTrash, TRASH_DAYS } = require('./notes.service');

const EVERY_6_HOURS = 6 * 60 * 60 * 1000;
const SESSION_GRACE_DAYS = 7;
const BATCH = 5000;

/**
 * Việc dọn dẹp định kỳ:
 * - Thùng rác quá 30 ngày: xóa vĩnh viễn (giữ tombstone cho đồng bộ).
 * - Phiên đăng nhập hết hạn quá 7 ngày. Phiên đã thu hồi nhưng CHƯA hết hạn được giữ lại để còn
 *   phát hiện refresh token bị dùng lại (xem rotateSession).
 * - Nhật ký gọi AI cũ hơn AI_LOG_RETENTION_DAYS (xóa theo lô để không khóa bảng lâu).
 *
 * Dùng pg_try_advisory_lock nên chạy nhiều bản server cùng lúc vẫn chỉ một bản làm.
 */
async function runMaintenance(pool, { aiLogRetentionDays = 180 } = {}) {
  const lock = await pool.connect();
  try {
    const got = await lock.query("SELECT pg_try_advisory_lock(hashtext('notecraft_maintenance')) AS ok");
    if (!got.rows[0].ok) return { skipped: true };
    try {
      const trashPurged = await purgeExpiredTrash(pool, withTransaction);
      const sessions = await pool.query(
        'DELETE FROM sessions WHERE expires_at < NOW() - make_interval(days => $1)',
        [SESSION_GRACE_DAYS],
      );
      let aiLogsDeleted = 0;
      for (;;) {
        const res = await pool.query(
          `DELETE FROM ai_usage_logs WHERE id IN (
             SELECT id FROM ai_usage_logs WHERE created_at < NOW() - make_interval(days => $1) LIMIT $2)`,
          [aiLogRetentionDays, BATCH],
        );
        aiLogsDeleted += res.rowCount;
        if (res.rowCount < BATCH) break;
      }
      return { skipped: false, trashPurged, sessionsDeleted: sessions.rowCount, aiLogsDeleted };
    } finally {
      await lock.query("SELECT pg_advisory_unlock(hashtext('notecraft_maintenance'))");
    }
  } finally {
    lock.release();
  }
}

/**
 * Chạy lúc khởi động rồi mỗi 6 giờ trong chính tiến trình server. Lỗi chỉ ghi log.
 *
 * TODO(infra): nếu muốn tách khỏi server (Cloud Run thu nhỏ về 0, Kubernetes...), đặt BACKGROUND_JOBS=false
 * rồi cho cron của hạ tầng gọi "npm run jobs:once" (scripts/run-jobs.js) vài giờ một lần.
 */
function scheduleMaintenance(pool, options = {}) {
  const run = () =>
    runMaintenance(pool, options)
      .then((r) => {
        if (r.skipped) return;
        const parts = [
          r.trashPurged && `${r.trashPurged} ghi chú quá ${TRASH_DAYS} ngày trong Thùng rác`,
          r.sessionsDeleted && `${r.sessionsDeleted} phiên hết hạn`,
          r.aiLogsDeleted && `${r.aiLogsDeleted} nhật ký AI cũ`,
        ].filter(Boolean);
        if (parts.length) console.log(`[Dọn dẹp] Đã xóa ${parts.join(', ')}`);
      })
      .catch((err) => console.error('[Dọn dẹp] Lỗi:', err.message));
  run();
  return setInterval(run, EVERY_6_HOURS).unref();
}

module.exports = { runMaintenance, scheduleMaintenance };
