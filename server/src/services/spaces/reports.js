const { randomUUID } = require('node:crypto');
const { ApiError } = require('../../errors');
const { ms } = require('./common');

const REPORT_TARGET = {
  space: `SELECT s.id AS space_id FROM spaces s
            JOIN space_members sm ON sm.space_id = s.id AND sm.user_uid = $2
           WHERE s.id = $1`,
  post: `SELECT ss.space_id FROM space_posts p
           JOIN space_sessions ss ON ss.id = p.session_id
           JOIN space_members sm ON sm.space_id = ss.space_id AND sm.user_uid = $2
          WHERE p.id = $1 AND NOT p.is_deleted`,
  comment: `SELECT ss.space_id FROM space_post_comments c
              JOIN space_posts p ON p.id = c.post_id
              JOIN space_sessions ss ON ss.id = p.session_id
              JOIN space_members sm ON sm.space_id = ss.space_id AND sm.user_uid = $2
             WHERE c.id = $1 AND NOT c.is_deleted`,
};

async function createReport(client, uid, { targetType, targetId, reason }) {
  const found = await client.query(REPORT_TARGET[targetType], [targetId, uid]);
  if (!found.rowCount) throw new ApiError(404, 'TARGET_NOT_FOUND', 'Không tìm thấy nội dung cần báo cáo.');
  // Mỗi người chỉ có một báo cáo đang chờ cho cùng một nội dung: báo lại thì trả báo cáo cũ.
  const inserted = await client.query(
    `INSERT INTO content_reports (id, reporter_uid, space_id, target_type, target_id, reason)
     VALUES ($1, $2, $3, $4, $5, $6)
     ON CONFLICT (reporter_uid, target_type, target_id) WHERE status = 'pending' DO NOTHING
     RETURNING id, target_type, target_id, status, created_at`,
    [randomUUID(), uid, found.rows[0].space_id, targetType, targetId, reason],
  );
  const r =
    inserted.rows[0] ??
    (
      await client.query(
        `SELECT id, target_type, target_id, status, created_at FROM content_reports
          WHERE reporter_uid = $1 AND target_type = $2 AND target_id = $3 AND status = 'pending'`,
        [uid, targetType, targetId],
      )
    ).rows[0];
  return {
    id: r.id,
    targetType: r.target_type,
    targetId: r.target_id,
    status: r.status,
    createdAt: ms(r.created_at),
  };
}

module.exports = {
  createReport,
};
