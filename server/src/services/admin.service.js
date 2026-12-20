const { randomUUID } = require('node:crypto');
const { ApiError } = require('../errors');

/**
 * Nghiệp vụ quản trị Web Admin.
 * Quy tắc quyền riêng tư: KHÔNG đọc/trả trường notes.content của người dùng cá nhân.
 */

const ms = (d) => (d ? d.getTime() : null);

async function getOverview(db) {
  const res = await db.query(`
    SELECT
      (SELECT COUNT(*)::int FROM users) AS total_users,
      (SELECT COUNT(*)::int FROM sessions WHERE revoked_at IS NULL AND expires_at > NOW()) AS active_sessions,
      (SELECT COUNT(*)::int FROM notes WHERE is_deleted = FALSE AND is_purged = FALSE) AS active_notes,
      (SELECT COUNT(*)::int FROM notes WHERE is_deleted = TRUE AND is_purged = FALSE) AS trashed_notes,
      (SELECT COUNT(*)::int FROM spaces WHERE is_archived = FALSE) AS active_spaces,
      (SELECT COUNT(*)::int FROM content_reports WHERE status = 'pending') AS pending_reports,
      (SELECT COALESCE(SUM(size_bytes), 0)::bigint FROM photos) AS photo_bytes,
      (SELECT COUNT(*)::int FROM ai_usage_logs WHERE created_at >= NOW() - INTERVAL '7 days') AS ai_calls_7d,
      (SELECT COUNT(*)::int FROM ai_usage_logs WHERE created_at >= NOW() - INTERVAL '7 days' AND status_code >= 400) AS ai_errors_7d
  `);
  const r = res.rows[0];
  return {
    totalUsers: r.total_users,
    activeSessions: r.active_sessions,
    activeNotes: r.active_notes,
    trashedNotes: r.trashed_notes,
    activeSpaces: r.active_spaces,
    pendingReports: r.pending_reports,
    photoBytes: Number(r.photo_bytes),
    aiCalls7d: r.ai_calls_7d,
    aiErrors7d: r.ai_errors_7d,
  };
}

async function listUsers(db, { q, limit }) {
  const args = [];
  let where = '';
  if (q) {
    const p = args.push(`%${q.toLowerCase()}%`);
    where = `WHERE lower(COALESCE(u.email, '')) LIKE $${p} OR lower(COALESCE(u.display_name, '')) LIKE $${p}`;
  }
  const limIdx = args.push(limit);
  const res = await db.query(
    `SELECT u.uid, u.email, u.display_name, u.role, u.is_locked, u.created_at, u.last_login_at,
            (SELECT COUNT(*)::int FROM notes n WHERE n.owner_uid = u.uid AND n.is_deleted = FALSE AND n.is_purged = FALSE) AS note_count,
            (SELECT COALESCE(SUM(p.size_bytes), 0)::bigint FROM photos p WHERE p.owner_uid = u.uid) AS photo_bytes
       FROM users u ${where}
      ORDER BY u.last_login_at DESC
      LIMIT $${limIdx}`,
    args,
  );
  return {
    users: res.rows.map((u) => ({
      uid: u.uid,
      email: u.email,
      displayName: u.display_name,
      role: u.role,
      isLocked: u.is_locked,
      noteCount: u.note_count,
      photoBytes: Number(u.photo_bytes),
      createdAt: ms(u.created_at),
      lastLoginAt: ms(u.last_login_at),
    })),
  };
}

async function updateUser(db, uid, patch) {
  const cur = await db.query('SELECT uid, role, is_locked FROM users WHERE uid = $1', [uid]);
  if (!cur.rowCount) throw new ApiError(404, 'USER_NOT_FOUND', 'Không tìm thấy người dùng.');
  const role = patch.role ?? cur.rows[0].role;
  const isLocked = patch.isLocked ?? cur.rows[0].is_locked;
  const res = await db.query(
    `UPDATE users SET role = $2, is_locked = $3 WHERE uid = $1
     RETURNING uid, email, display_name AS "displayName", role, is_locked AS "isLocked"`,
    [uid, role, isLocked],
  );
  return res.rows[0];
}

async function revokeUserSessions(db, uid) {
  const res = await db.query(
    'UPDATE sessions SET revoked_at = NOW() WHERE owner_uid = $1 AND revoked_at IS NULL',
    [uid],
  );
  return { revoked: res.rowCount };
}

async function listSpaces(db, { q, limit }) {
  const args = [];
  let where = '';
  if (q) {
    const p = args.push(`%${q.toLowerCase()}%`);
    where = `WHERE lower(s.name) LIKE $${p} OR lower(s.join_code) LIKE $${p}`;
  }
  const limIdx = args.push(limit);
  const res = await db.query(
    `SELECT s.id, s.name, s.join_code, s.is_archived, s.is_locked, s.created_at, s.updated_at,
            (SELECT COUNT(*)::int FROM space_members m WHERE m.space_id = s.id) AS member_count,
            (SELECT COUNT(*)::int FROM space_sessions ss WHERE ss.space_id = s.id) AS session_count
       FROM spaces s ${where}
      ORDER BY s.updated_at DESC
      LIMIT $${limIdx}`,
    args,
  );
  return {
    spaces: res.rows.map((s) => ({
      id: s.id,
      name: s.name,
      joinCode: s.join_code,
      isArchived: s.is_archived,
      isLocked: s.is_locked,
      memberCount: s.member_count,
      sessionCount: s.session_count,
      createdAt: ms(s.created_at),
      updatedAt: ms(s.updated_at),
    })),
  };
}

async function updateSpace(db, spaceId, patch) {
  const cur = await db.query('SELECT id, is_locked, is_archived FROM spaces WHERE id = $1', [spaceId]);
  if (!cur.rowCount) throw new ApiError(404, 'SPACE_NOT_FOUND', 'Không tìm thấy phòng.');
  const isLocked = patch.isLocked ?? cur.rows[0].is_locked;
  const isArchived = patch.isArchived ?? cur.rows[0].is_archived;
  const res = await db.query(
    `UPDATE spaces SET is_locked = $2, is_archived = $3, updated_at = NOW()
      WHERE id = $1
      RETURNING id, name, join_code AS "joinCode", is_locked AS "isLocked", is_archived AS "isArchived"`,
    [spaceId, isLocked, isArchived],
  );
  return res.rows[0];
}

async function listReports(db, { status, limit }) {
  const res = await db.query(
    `SELECT r.*, u.email AS reporter_email, u.display_name AS reporter_name
       FROM content_reports r
       JOIN users u ON u.uid = r.reporter_uid
      WHERE r.status = $1
      ORDER BY r.created_at DESC
      LIMIT $2`,
    [status, limit],
  );
  return {
    reports: res.rows.map((r) => ({
      id: r.id,
      reporterUid: r.reporter_uid,
      reporterName: r.reporter_name || r.reporter_email,
      targetType: r.target_type,
      targetId: r.target_id,
      reason: r.reason,
      status: r.status,
      resolvedBy: r.resolved_by,
      createdAt: ms(r.created_at),
      resolvedAt: ms(r.resolved_at),
    })),
  };
}

async function resolveReport(client, adminUid, reportId, { status, deleteTarget }) {
  const cur = await client.query('SELECT * FROM content_reports WHERE id = $1 FOR UPDATE', [reportId]);
  if (!cur.rowCount) throw new ApiError(404, 'REPORT_NOT_FOUND', 'Không tìm thấy báo cáo.');
  const report = cur.rows[0];
  let deleted = false;
  if (deleteTarget) {
    if (report.target_type === 'post') {
      const r = await client.query(
        'UPDATE space_posts SET is_deleted = TRUE, updated_at = NOW() WHERE id = $1',
        [report.target_id],
      );
      deleted = r.rowCount > 0;
    } else if (report.target_type === 'comment') {
      const r = await client.query('DELETE FROM space_post_comments WHERE id = $1', [report.target_id]);
      deleted = r.rowCount > 0;
    } else if (report.target_type === 'space') {
      const r = await client.query('UPDATE spaces SET is_locked = TRUE, updated_at = NOW() WHERE id = $1', [
        report.target_id,
      ]);
      deleted = r.rowCount > 0;
    }
  }
  const updated = await client.query(
    `UPDATE content_reports SET status = $2, resolved_by = $3, resolved_at = NOW()
      WHERE id = $1
      RETURNING id, status, resolved_by AS "resolvedBy", resolved_at AS "resolvedAt"`,
    [reportId, status, adminUid],
  );
  return { ...updated.rows[0], targetDeleted: deleted };
}

async function getStorageSummary(db) {
  const [totals, topUsers] = await Promise.all([
    db.query(
      `SELECT COUNT(*)::int AS photo_count, COALESCE(SUM(size_bytes), 0)::bigint AS photo_bytes FROM photos`,
    ),
    db.query(
      `SELECT u.uid, u.email, u.display_name, COUNT(p.name)::int AS photo_count,
              COALESCE(SUM(p.size_bytes), 0)::bigint AS photo_bytes
         FROM photos p JOIN users u ON u.uid = p.owner_uid
        GROUP BY u.uid, u.email, u.display_name
        ORDER BY photo_bytes DESC
        LIMIT 10`,
    ),
  ]);
  return {
    photoCount: totals.rows[0].photo_count,
    photoBytes: Number(totals.rows[0].photo_bytes),
    topUsers: topUsers.rows.map((u) => ({
      uid: u.uid,
      email: u.email,
      displayName: u.display_name,
      photoCount: u.photo_count,
      photoBytes: Number(u.photo_bytes),
    })),
  };
}

async function cleanupOrphanPhotos(db) {
  const res = await db.query(`
    DELETE FROM photos p
     WHERE NOT EXISTS (SELECT 1 FROM notes n WHERE n.is_purged = FALSE AND strpos(n.content, p.name) > 0)
       AND NOT EXISTS (SELECT 1 FROM space_posts sp WHERE sp.is_deleted = FALSE AND strpos(sp.content, p.name) > 0)
       AND NOT EXISTS (SELECT 1 FROM space_sessions ss WHERE ss.master_markdown IS NOT NULL AND strpos(ss.master_markdown, p.name) > 0)
    RETURNING size_bytes
  `);
  const freedBytes = res.rows.reduce((sum, r) => sum + Number(r.size_bytes), 0);
  return { deletedCount: res.rowCount, freedBytes };
}

async function getAiUsage(db, { days }) {
  const [byDay, byAction] = await Promise.all([
    db.query(
      `SELECT to_char(date_trunc('day', created_at), 'YYYY-MM-DD') AS day,
              COUNT(*)::int AS calls,
              COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors,
              COALESCE(AVG(latency_ms), 0)::int AS avg_latency_ms
         FROM ai_usage_logs
        WHERE created_at >= NOW() - make_interval(days => $1)
        GROUP BY 1
        ORDER BY 1 ASC`,
      [days],
    ),
    db.query(
      `SELECT action, agent_id AS "agentId", COUNT(*)::int AS calls,
              COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors
         FROM ai_usage_logs
        WHERE created_at >= NOW() - make_interval(days => $1)
        GROUP BY action, agent_id
        ORDER BY calls DESC`,
      [days],
    ),
  ]);
  return { days, byDay: byDay.rows, byAction: byAction.rows };
}

const skillOut = (s) => ({
  id: s.id,
  slug: s.slug,
  title: s.title,
  description: s.description,
  promptTemplate: s.prompt_template,
  targetAgent: s.target_agent,
  isActive: s.is_active,
  createdAt: ms(s.created_at),
  updatedAt: ms(s.updated_at),
});

async function listSkills(db) {
  const res = await db.query('SELECT * FROM system_skills ORDER BY title ASC');
  return { skills: res.rows.map(skillOut) };
}

async function createSkill(db, body) {
  const id = randomUUID();
  const res = await db
    .query(
      `INSERT INTO system_skills (id, slug, title, description, prompt_template, target_agent, is_active)
       VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING *`,
      [id, body.slug, body.title, body.description, body.promptTemplate, body.targetAgent, body.isActive],
    )
    .catch((err) => {
      if (err.code === '23505') throw new ApiError(409, 'SKILL_SLUG_TAKEN', 'Slug của Skill đã tồn tại.');
      throw err;
    });
  return skillOut(res.rows[0]);
}

async function updateSkill(db, skillId, patch) {
  const cur = await db.query('SELECT * FROM system_skills WHERE id = $1', [skillId]);
  if (!cur.rowCount) throw new ApiError(404, 'SKILL_NOT_FOUND', 'Không tìm thấy Skill.');
  const old = cur.rows[0];
  const res = await db.query(
    `UPDATE system_skills
        SET title = $2, description = $3, prompt_template = $4, target_agent = $5,
            is_active = $6, updated_at = NOW()
      WHERE id = $1 RETURNING *`,
    [
      skillId,
      patch.title ?? old.title,
      patch.description ?? old.description,
      patch.promptTemplate ?? old.prompt_template,
      patch.targetAgent ?? old.target_agent,
      patch.isActive ?? old.is_active,
    ],
  );
  return skillOut(res.rows[0]);
}

async function deleteSkill(db, skillId) {
  const res = await db.query('DELETE FROM system_skills WHERE id = $1', [skillId]);
  if (!res.rowCount) throw new ApiError(404, 'SKILL_NOT_FOUND', 'Không tìm thấy Skill.');
}

module.exports = {
  getOverview,
  listUsers,
  updateUser,
  revokeUserSessions,
  listSpaces,
  updateSpace,
  listReports,
  resolveReport,
  getStorageSummary,
  cleanupOrphanPhotos,
  getAiUsage,
  listSkills,
  createSkill,
  updateSkill,
  deleteSkill,
};
