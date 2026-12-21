const { ApiError } = require('../../errors');
const { decodeCursor, page, likePattern, ms } = require('../paging');
const { PHOTO_NAME, clip, person, audit } = require('./common');

// ======================= 3. Phòng nhóm & kiểm duyệt =======================

const SPACE_COUNTS = `
  (SELECT COUNT(*)::int FROM space_members m WHERE m.space_id = s.id) AS member_count,
  (SELECT COUNT(*)::int FROM space_sessions ss WHERE ss.space_id = s.id) AS session_count,
  (SELECT COUNT(*)::int FROM space_posts p JOIN space_sessions ss ON ss.id = p.session_id
    WHERE ss.space_id = s.id AND p.is_deleted = FALSE) AS post_count,
  (SELECT COUNT(*)::int FROM content_reports r WHERE r.space_id = s.id AND r.status = 'pending') AS pending_reports,
  GREATEST(s.updated_at,
           (SELECT MAX(p.created_at) FROM space_posts p JOIN space_sessions ss ON ss.id = p.session_id
             WHERE ss.space_id = s.id)) AS last_activity_at`;

function adminSpaceOut(r) {
  return {
    id: r.id,
    name: r.name,
    description: r.description,
    joinCode: r.join_code,
    owner: person(r.owner_uid, r.owner_email, r.owner_name),
    isArchived: r.is_archived,
    isLocked: r.is_locked,
    lockedReason: r.locked_reason,
    memberCount: r.member_count,
    sessionCount: r.session_count,
    postCount: r.post_count,
    pendingReports: r.pending_reports,
    lastActivityAt: ms(r.last_activity_at),
    createdAt: ms(r.created_at),
    updatedAt: ms(r.updated_at),
  };
}

async function listSpaces(db, { q, locked, archived, cursor, limit }) {
  const args = [];
  const where = [];
  const arg = (value) => `$${args.push(value)}`;
  if (q) {
    const p = arg(likePattern(q));
    where.push(
      `(lower(public.immutable_unaccent(s.name || ' ' || s.description || ' ' || coalesce(u.email, '')))
          LIKE '%' || lower(public.immutable_unaccent(${p})) || '%' OR s.join_code = upper(${arg(q)}))`,
    );
  }
  if (locked !== undefined) where.push(`s.is_locked = ${arg(locked)}`);
  if (archived !== undefined) where.push(`s.is_archived = ${arg(archived)}`);
  const key = decodeCursor(cursor, 'spaces', 2);
  if (key) where.push(`(s.created_at, s.id) < (${arg(key[0])}::timestamptz, ${arg(key[1])}::uuid)`);
  const res = await db.query(
    `SELECT s.*, s.created_at::text AS k0, u.email AS owner_email, u.display_name AS owner_name, ${SPACE_COUNTS}
       FROM spaces s JOIN users u ON u.uid = s.owner_uid
      ${where.length ? `WHERE ${where.join(' AND ')}` : ''}
      ORDER BY s.created_at DESC, s.id DESC LIMIT ${arg(limit + 1)}`,
    args,
  );
  return page(res.rows, limit, 'spaces', (r) => [r.k0, r.id], adminSpaceOut);
}

async function getSpace(db, spaceId) {
  const found = await db.query(
    `SELECT s.*, u.email AS owner_email, u.display_name AS owner_name, ${SPACE_COUNTS}
       FROM spaces s JOIN users u ON u.uid = s.owner_uid WHERE s.id = $1`,
    [spaceId],
  );
  if (!found.rowCount) throw new ApiError(404, 'SPACE_NOT_FOUND', 'Không tìm thấy phòng.');
  const [members, sessions, reports] = await Promise.all([
    db.query(
      `SELECT m.user_uid, m.role, m.joined_at, u.email, u.display_name, u.is_locked
         FROM space_members m JOIN users u ON u.uid = m.user_uid
        WHERE m.space_id = $1 ORDER BY (m.role = 'host') DESC, m.joined_at LIMIT 500`,
      [spaceId],
    ),
    db.query(
      `SELECT ss.id, ss.title, ss.created_at, ss.master_updated_at,
              (SELECT COUNT(*)::int FROM space_posts p WHERE p.session_id = ss.id AND p.is_deleted = FALSE) AS posts,
              (SELECT COUNT(*)::int FROM space_posts p WHERE p.session_id = ss.id AND p.is_deleted = TRUE) AS removed
         FROM space_sessions ss WHERE ss.space_id = $1 ORDER BY ss.created_at DESC LIMIT 200`,
      [spaceId],
    ),
    db.query(`SELECT status, COUNT(*)::int AS n FROM content_reports WHERE space_id = $1 GROUP BY status`, [
      spaceId,
    ]),
  ]);
  return {
    ...adminSpaceOut(found.rows[0]),
    members: members.rows.map((m) => ({
      uid: m.user_uid,
      email: m.email,
      displayName: m.display_name,
      role: m.role,
      isLocked: m.is_locked,
      joinedAt: ms(m.joined_at),
    })),
    // Chỉ tiêu đề buổi và số thẻ: nội dung thẻ chỉ xem qua báo cáo vi phạm.
    sessions: sessions.rows.map((s) => ({
      id: s.id,
      title: s.title,
      posts: s.posts,
      removedPosts: s.removed,
      masterUpdatedAt: ms(s.master_updated_at),
      createdAt: ms(s.created_at),
    })),
    reports: Object.fromEntries(reports.rows.map((r) => [r.status, r.n])),
  };
}

async function updateSpace(client, adminUid, spaceId, patch) {
  const found = await client.query('SELECT * FROM spaces WHERE id = $1 FOR UPDATE', [spaceId]);
  const row = found.rows[0];
  if (!row) throw new ApiError(404, 'SPACE_NOT_FOUND', 'Không tìm thấy phòng.');
  const locked = patch.locked ?? row.is_locked;
  const archived = patch.archived ?? row.is_archived;
  const reason = locked ? (patch.lockedReason !== undefined ? patch.lockedReason : row.locked_reason) : null;
  await client.query(
    `UPDATE spaces SET is_locked = $2, locked_reason = $3, is_archived = $4, updated_at = NOW() WHERE id = $1`,
    [spaceId, locked, reason, archived],
  );
  if (locked !== row.is_locked) {
    await audit(client, adminUid, locked ? 'space.lock' : 'space.unlock', 'space', spaceId, { reason });
  }
  if (archived !== row.is_archived) {
    await audit(client, adminUid, archived ? 'space.archive' : 'space.unarchive', 'space', spaceId, {});
  }
}

const REPORT_SELECT = `
  SELECT r.*, r.created_at::text AS k0,
         ru.email AS reporter_email, ru.display_name AS reporter_name,
         rb.email AS resolver_email, rb.display_name AS resolver_name,
         sp.name AS space_name, sp.description AS space_description, sp.is_locked AS space_locked,
         p.title AS post_title, p.content AS post_content, p.is_deleted AS post_deleted,
         c.content AS comment_content, c.is_deleted AS comment_deleted, cp.title AS comment_post_title,
         au.uid AS author_uid, au.email AS author_email, au.display_name AS author_name,
         (SELECT COUNT(*)::int FROM content_reports x
           WHERE x.target_type = r.target_type AND x.target_id = r.target_id AND x.status = 'pending') AS pending_same_target
    FROM content_reports r
    LEFT JOIN users ru ON ru.uid = r.reporter_uid
    LEFT JOIN users rb ON rb.uid = r.resolved_by
    LEFT JOIN spaces sp ON sp.id = r.space_id
    LEFT JOIN space_posts p ON r.target_type = 'post' AND p.id = r.target_id
    LEFT JOIN space_post_comments c ON r.target_type = 'comment' AND c.id = r.target_id
    LEFT JOIN space_posts cp ON cp.id = c.post_id
    LEFT JOIN users au ON au.uid = CASE r.target_type WHEN 'post' THEN p.author_uid
                                                      WHEN 'comment' THEN c.author_uid
                                                      ELSE sp.owner_uid END`;

function reportOut(r) {
  const type = r.target_type;
  const content =
    type === 'post' ? r.post_content : type === 'comment' ? r.comment_content : r.space_description;
  const exists =
    type === 'post'
      ? r.post_title !== null
      : type === 'comment'
        ? r.comment_content !== null
        : r.space_name !== null;
  return {
    id: r.id,
    status: r.status,
    reason: r.reason,
    action: r.action,
    resolutionNote: r.resolution_note,
    createdAt: ms(r.created_at),
    resolvedAt: ms(r.resolved_at),
    reporter: person(r.reporter_uid, r.reporter_email, r.reporter_name),
    resolvedBy: person(r.resolved_by, r.resolver_email, r.resolver_name),
    space: r.space_id ? { id: r.space_id, name: r.space_name, isLocked: r.space_locked } : null,
    pendingSameTarget: r.pending_same_target,
    target: {
      type,
      id: r.target_id,
      exists,
      title: type === 'post' ? r.post_title : type === 'comment' ? r.comment_post_title : r.space_name,
      content: clip(content ?? '', 4000),
      removed: type === 'post' ? r.post_deleted : type === 'comment' ? r.comment_deleted : r.space_locked,
      author: person(r.author_uid, r.author_email, r.author_name),
      photos: type === 'post' ? [...new Set((r.post_content ?? '').match(PHOTO_NAME) || [])] : [],
    },
  };
}

/** Hàng đợi chờ duyệt xếp cũ trước (xử lý lần lượt); đã xử lý thì mới trước. */
async function listReports(db, { status, targetType, spaceId, cursor, limit }) {
  const args = [status];
  const where = ['r.status = $1'];
  const arg = (value) => `$${args.push(value)}`;
  if (targetType) where.push(`r.target_type = ${arg(targetType)}`);
  if (spaceId) where.push(`r.space_id = ${arg(spaceId)}`);
  const asc = status === 'pending';
  const sort = asc ? 'reports-asc' : 'reports-desc';
  const key = decodeCursor(cursor, sort, 2);
  if (key) {
    where.push(`(r.created_at, r.id) ${asc ? '>' : '<'} (${arg(key[0])}::timestamptz, ${arg(key[1])}::uuid)`);
  }
  const dir = asc ? 'ASC' : 'DESC';
  const res = await db.query(
    `${REPORT_SELECT} WHERE ${where.join(' AND ')}
      ORDER BY r.created_at ${dir}, r.id ${dir} LIMIT ${arg(limit + 1)}`,
    args,
  );
  return page(res.rows, limit, sort, (r) => [r.k0, r.id], reportOut);
}

/**
 * Xử lý báo cáo. Một quyết định áp cho MỌI báo cáo đang chờ của cùng nội dung đó.
 * action: none | remove_content (gỡ thẻ/bình luận) | lock_space (khóa phòng chứa nội dung).
 */
async function resolveReport(client, adminUid, reportId, { status, action, note }) {
  const found = await client.query('SELECT * FROM content_reports WHERE id = $1 FOR UPDATE', [reportId]);
  const report = found.rows[0];
  if (!report) throw new ApiError(404, 'REPORT_NOT_FOUND', 'Không tìm thấy báo cáo.');
  if (report.status !== 'pending') {
    throw new ApiError(409, 'REPORT_ALREADY_HANDLED', 'Báo cáo này đã được xử lý trước đó.');
  }
  const decided = status === 'dismissed' ? 'none' : (action ?? 'none');

  if (decided === 'remove_content') {
    const table = { post: 'space_posts', comment: 'space_post_comments' }[report.target_type];
    if (!table) {
      throw new ApiError(422, 'INVALID_ACTION', 'Báo cáo phòng không gỡ nội dung được, hãy chọn khóa phòng.');
    }
    await client.query(
      `UPDATE ${table} SET is_deleted = TRUE, deleted_at = COALESCE(deleted_at, NOW()), deleted_by = $2
        WHERE id = $1`,
      [report.target_id, adminUid],
    );
  } else if (decided === 'lock_space') {
    if (!report.space_id)
      throw new ApiError(422, 'INVALID_ACTION', 'Nội dung này không còn thuộc phòng nào.');
    await client.query(
      `UPDATE spaces SET is_locked = TRUE, locked_reason = $2, updated_at = NOW() WHERE id = $1`,
      [report.space_id, note || `Vi phạm: ${report.reason}`.slice(0, 1000)],
    );
  }

  const updated = await client.query(
    `UPDATE content_reports
        SET status = $3, action = $4, resolution_note = $5, resolved_by = $6, resolved_at = NOW()
      WHERE target_type = $1 AND target_id = $2 AND status = 'pending'
      RETURNING id`,
    [report.target_type, report.target_id, status, decided, note ?? null, adminUid],
  );
  await audit(
    client,
    adminUid,
    status === 'resolved' ? 'report.resolve' : 'report.dismiss',
    'report',
    reportId,
    {
      action: decided,
      targetType: report.target_type,
      targetId: report.target_id,
      affectedReports: updated.rowCount,
    },
  );
  const fresh = await client.query(`${REPORT_SELECT} WHERE r.id = $1`, [reportId]);
  return { report: reportOut(fresh.rows[0]), affected: updated.rowCount };
}

/** Ảnh nằm trong thẻ đang bị báo cáo (Admin xem để kiểm duyệt). */
async function reportPhoto(db, reportId, name) {
  const res = await db.query(
    `SELECT ph.bytes FROM content_reports r
       JOIN space_posts p ON r.target_type = 'post' AND p.id = r.target_id
       JOIN photos ph ON ph.owner_uid = p.author_uid AND ph.name = $2
      WHERE r.id = $1 AND strpos(p.content, $2) > 0`,
    [reportId, name],
  );
  if (!res.rowCount) throw new ApiError(404, 'PHOTO_MISSING', 'Không có ảnh này trong nội dung bị báo cáo.');
  return res.rows[0].bytes;
}

module.exports = {
  listSpaces,
  getSpace,
  updateSpace,
  listReports,
  resolveReport,
  reportPhoto,
};
