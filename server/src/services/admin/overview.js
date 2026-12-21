const { num } = require('./common');

// ======================= 1. Tổng quan =======================

async function overview(db, { days, timezone }) {
  const kpi = await db.query(
    `SELECT
       (SELECT COUNT(*) FROM users)::int AS total_users,
       (SELECT COUNT(*) FROM users WHERE created_at >= NOW() - make_interval(days => $1))::int AS new_users,
       (SELECT COUNT(*) FROM users WHERE is_locked)::int AS locked_users,
       (SELECT COUNT(*) FROM users WHERE role = 'admin')::int AS admin_users,
       (SELECT COUNT(DISTINCT owner_uid) FROM sessions
         WHERE created_at >= NOW() - make_interval(days => $1))::int AS active_users,
       (SELECT COUNT(*) FROM sessions WHERE revoked_at IS NULL AND expires_at > NOW())::int AS active_devices,
       (SELECT COUNT(*) FROM notes WHERE is_deleted = FALSE)::int AS total_notes,
       (SELECT COUNT(*) FROM notes WHERE is_deleted = TRUE AND is_purged = FALSE)::int AS trashed_notes,
       (SELECT COUNT(*) FROM spaces)::int AS total_spaces,
       (SELECT COUNT(*) FROM spaces WHERE is_archived = FALSE AND is_locked = FALSE)::int AS active_spaces,
       (SELECT COUNT(*) FROM space_posts WHERE is_deleted = FALSE)::int AS total_posts,
       (SELECT COALESCE(SUM(size_bytes), 0) FROM photos)::bigint AS photo_bytes,
       (SELECT COUNT(*) FROM photos)::int AS photo_count,
       (SELECT COUNT(*) FROM ai_usage_logs WHERE created_at >= NOW() - make_interval(days => $1))::int AS ai_calls,
       (SELECT COUNT(*) FROM ai_usage_logs
         WHERE created_at >= NOW() - make_interval(days => $1) AND status_code >= 400)::int AS ai_errors,
       (SELECT COUNT(*) FROM content_reports WHERE status = 'pending')::int AS pending_reports`,
    [days],
  );
  const series = await db.query(
    `WITH bounds AS (SELECT (NOW() AT TIME ZONE $2::text)::date - ($1::int - 1) AS first_day),
          since AS (SELECT first_day::timestamp AT TIME ZONE $2::text AS ts FROM bounds),
          days AS (
            SELECT generate_series(b.first_day, (NOW() AT TIME ZONE $2::text)::date, INTERVAL '1 day')::date AS day
              FROM bounds b),
          nu AS (SELECT (created_at AT TIME ZONE $2::text)::date AS day, COUNT(*)::int AS n
                   FROM users, since WHERE created_at >= since.ts GROUP BY 1),
          au AS (SELECT (created_at AT TIME ZONE $2::text)::date AS day, COUNT(DISTINCT owner_uid)::int AS n
                   FROM sessions, since WHERE created_at >= since.ts GROUP BY 1),
          nn AS (SELECT (created_at AT TIME ZONE $2::text)::date AS day, COUNT(*)::int AS n
                   FROM notes, since WHERE created_at >= since.ts GROUP BY 1),
          np AS (SELECT (created_at AT TIME ZONE $2::text)::date AS day, COUNT(*)::int AS n
                   FROM space_posts, since WHERE created_at >= since.ts GROUP BY 1),
          ai AS (SELECT (created_at AT TIME ZONE $2::text)::date AS day, COUNT(*)::int AS calls,
                        COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors
                   FROM ai_usage_logs, since WHERE created_at >= since.ts GROUP BY 1)
     SELECT to_char(d.day, 'YYYY-MM-DD') AS date,
            COALESCE(nu.n, 0) AS new_users, COALESCE(au.n, 0) AS active_users,
            COALESCE(nn.n, 0) AS notes_created, COALESCE(np.n, 0) AS posts_created,
            COALESCE(ai.calls, 0) AS ai_calls, COALESCE(ai.errors, 0) AS ai_errors
       FROM days d
       LEFT JOIN nu ON nu.day = d.day LEFT JOIN au ON au.day = d.day LEFT JOIN nn ON nn.day = d.day
       LEFT JOIN np ON np.day = d.day LEFT JOIN ai ON ai.day = d.day
      ORDER BY d.day`,
    [days, timezone],
  );
  const k = kpi.rows[0];
  return {
    days,
    timezone,
    generatedAt: Date.now(),
    kpis: {
      totalUsers: k.total_users,
      newUsers: k.new_users,
      lockedUsers: k.locked_users,
      adminUsers: k.admin_users,
      activeUsers: k.active_users,
      activeDevices: k.active_devices,
      totalNotes: k.total_notes,
      trashedNotes: k.trashed_notes,
      totalSpaces: k.total_spaces,
      activeSpaces: k.active_spaces,
      totalPosts: k.total_posts,
      photoBytes: num(k.photo_bytes),
      photoCount: k.photo_count,
      aiCalls: k.ai_calls,
      aiErrors: k.ai_errors,
      aiErrorRate: k.ai_calls ? k.ai_errors / k.ai_calls : 0,
      pendingReports: k.pending_reports,
    },
    series: series.rows.map((r) => ({
      date: r.date,
      newUsers: r.new_users,
      activeUsers: r.active_users,
      notesCreated: r.notes_created,
      postsCreated: r.posts_created,
      aiCalls: r.ai_calls,
      aiErrors: r.ai_errors,
    })),
  };
}

module.exports = {
  overview,
};
