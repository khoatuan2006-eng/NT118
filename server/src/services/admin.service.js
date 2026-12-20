const { randomUUID } = require('node:crypto');
const { ApiError } = require('../errors');
const { withTransaction } = require('../config/db');
const { purgeExpiredTrash, TRASH_DAYS } = require('./notes.service');
const { decodeCursor, page, likePattern, ms } = require('./paging');

/**
 * Nghiệp vụ Web Admin (/api/v1/admin/*).
 *
 * Quyền riêng tư: KHÔNG có hàm nào đọc nội dung ghi chú cá nhân (notes.title/content). Admin chỉ thấy số
 * liệu thống kê của sổ cá nhân; nội dung chỉ hiện với thẻ/bình luận/phòng đang bị báo cáo vi phạm.
 * Mọi thao tác thay đổi dữ liệu đều ghi vào admin_audit_logs.
 */

const PHOTO_PATTERN = '([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg)';
const PHOTO_NAME = /[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.jpg/g;
const num = (value) => Number(value ?? 0);
const clip = (text, max) => (text && text.length > max ? `${text.slice(0, max)}…` : text);
const person = (uid, email, displayName) => (uid ? { uid, email, displayName } : null);

async function audit(db, adminUid, action, targetType, targetId, detail = {}) {
  await db.query(
    `INSERT INTO admin_audit_logs (admin_uid, action, target_type, target_id, detail)
     VALUES ($1, $2, $3, $4, $5::jsonb)`,
    [adminUid, action, targetType, targetId === null ? null : String(targetId), JSON.stringify(detail)],
  );
}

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

// ======================= 2. Người dùng & phiên =======================

function userRowOut(r) {
  return {
    uid: r.uid,
    email: r.email,
    displayName: r.display_name,
    photoUrl: r.photo_url,
    provider: r.provider,
    role: r.role,
    isLocked: r.is_locked,
    lockedReason: r.locked_reason,
    lockedAt: ms(r.locked_at),
    createdAt: ms(r.created_at),
    lastLoginAt: ms(r.last_login_at),
  };
}

async function listUsers(db, { q, role, locked, cursor, limit }) {
  const args = [];
  const where = [];
  const arg = (value) => `$${args.push(value)}`;
  if (q) {
    const p = arg(likePattern(q));
    where.push(
      `(lower(public.immutable_unaccent(coalesce(u.email, '') || ' ' || coalesce(u.display_name, '')))
          LIKE '%' || lower(public.immutable_unaccent(${p})) || '%' OR u.uid = ${arg(q)})`,
    );
  }
  if (role) where.push(`u.role = ${arg(role)}`);
  if (locked !== undefined) where.push(`u.is_locked = ${arg(locked)}`);
  const key = decodeCursor(cursor, 'users', 2);
  if (key) where.push(`(u.created_at, u.uid) < (${arg(key[0])}::timestamptz, ${arg(key[1])})`);
  const res = await db.query(
    `SELECT u.*, u.created_at::text AS k0,
            (SELECT COUNT(*)::int FROM notes n WHERE n.owner_uid = u.uid AND n.is_deleted = FALSE) AS notes,
            (SELECT COUNT(*)::int FROM space_members m WHERE m.user_uid = u.uid) AS spaces,
            (SELECT COALESCE(SUM(p.size_bytes), 0) FROM photos p WHERE p.owner_uid = u.uid)::bigint AS photo_bytes,
            (SELECT COUNT(*)::int FROM ai_usage_logs a
              WHERE a.user_uid = u.uid AND a.created_at >= NOW() - INTERVAL '30 days') AS ai_calls_30d,
            (SELECT COUNT(*)::int FROM sessions s
              WHERE s.owner_uid = u.uid AND s.revoked_at IS NULL AND s.expires_at > NOW()) AS active_devices
       FROM users u
      ${where.length ? `WHERE ${where.join(' AND ')}` : ''}
      ORDER BY u.created_at DESC, u.uid DESC
      LIMIT ${arg(limit + 1)}`,
    args,
  );
  return page(
    res.rows,
    limit,
    'users',
    (r) => [r.k0, r.uid],
    (r) => ({
      ...userRowOut(r),
      usage: {
        notes: r.notes,
        spaces: r.spaces,
        photoBytes: num(r.photo_bytes),
        aiCalls30d: r.ai_calls_30d,
        activeDevices: r.active_devices,
      },
    }),
  );
}

async function getUser(db, uid) {
  const found = await db.query('SELECT * FROM users WHERE uid = $1', [uid]);
  if (!found.rowCount) throw new ApiError(404, 'USER_NOT_FOUND', 'Không tìm thấy tài khoản.');
  const [usage, sessions, aiByAction] = await Promise.all([
    db.query(
      `SELECT
         (SELECT COUNT(*) FROM notes WHERE owner_uid = $1 AND is_deleted = FALSE)::int AS active_notes,
         (SELECT COUNT(*) FROM notes WHERE owner_uid = $1 AND is_deleted = TRUE AND is_purged = FALSE)::int AS trashed_notes,
         (SELECT COUNT(*) FROM folders WHERE owner_uid = $1 AND is_deleted = FALSE)::int AS folders,
         (SELECT COUNT(*) FROM note_shares WHERE owner_uid = $1 AND revoked_at IS NULL)::int AS shares_given,
         (SELECT COUNT(*) FROM note_shares WHERE user_uid = $1 AND revoked_at IS NULL)::int AS shares_received,
         (SELECT COUNT(*) FROM spaces WHERE owner_uid = $1)::int AS spaces_owned,
         (SELECT COUNT(*) FROM space_members WHERE user_uid = $1)::int AS spaces_joined,
         (SELECT COUNT(*) FROM space_posts WHERE author_uid = $1 AND is_deleted = FALSE)::int AS posts,
         (SELECT COUNT(*) FROM space_post_comments WHERE author_uid = $1 AND is_deleted = FALSE)::int AS comments,
         (SELECT COUNT(*) FROM photos WHERE owner_uid = $1)::int AS photos,
         (SELECT COALESCE(SUM(size_bytes), 0) FROM photos WHERE owner_uid = $1)::bigint AS photo_bytes,
         (SELECT COUNT(*) FROM ai_usage_logs WHERE user_uid = $1)::int AS ai_calls_total,
         (SELECT COUNT(*) FROM ai_usage_logs
           WHERE user_uid = $1 AND created_at >= NOW() - INTERVAL '30 days')::int AS ai_calls_30d,
         (SELECT MAX(created_at) FROM ai_usage_logs WHERE user_uid = $1) AS last_ai_at,
         (SELECT COUNT(*) FROM content_reports WHERE reporter_uid = $1)::int AS reports_filed`,
      [uid],
    ),
    db.query(
      // Refresh token xoay vòng: mỗi lần làm mới tạo phiên mới, nên created_at chính là lần hoạt động gần nhất.
      `SELECT id, device_name, GREATEST(created_at, last_used_at) AS active_at, expires_at FROM sessions
        WHERE owner_uid = $1 AND revoked_at IS NULL AND expires_at > NOW()
        ORDER BY active_at DESC LIMIT 50`,
      [uid],
    ),
    db.query(
      `SELECT action, COUNT(*)::int AS calls, COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors
         FROM ai_usage_logs WHERE user_uid = $1 AND created_at >= NOW() - INTERVAL '30 days'
        GROUP BY action ORDER BY calls DESC`,
      [uid],
    ),
  ]);
  const u = usage.rows[0];
  return {
    ...userRowOut(found.rows[0]),
    usage: {
      activeNotes: u.active_notes,
      trashedNotes: u.trashed_notes,
      folders: u.folders,
      sharesGiven: u.shares_given,
      sharesReceived: u.shares_received,
      spacesOwned: u.spaces_owned,
      spacesJoined: u.spaces_joined,
      posts: u.posts,
      comments: u.comments,
      photos: u.photos,
      photoBytes: num(u.photo_bytes),
      aiCallsTotal: u.ai_calls_total,
      aiCalls30d: u.ai_calls_30d,
      lastAiAt: ms(u.last_ai_at),
      reportsFiled: u.reports_filed,
    },
    aiByAction30d: aiByAction.rows,
    sessions: sessions.rows.map((s) => ({
      id: s.id,
      deviceName: s.device_name,
      lastActiveAt: ms(s.active_at),
      expiresAt: ms(s.expires_at),
    })),
  };
}

/**
 * Đổi quyền / khóa / mở khóa. Không tự hạ quyền hoặc tự khóa mình, không để hệ thống mất Admin cuối cùng.
 * Khóa tài khoản thì thu hồi luôn mọi phiên đăng nhập.
 */
async function updateUser(client, adminUid, uid, patch) {
  if (uid === adminUid && ('role' in patch || patch.locked === true)) {
    throw new ApiError(422, 'CANNOT_MODIFY_SELF', 'Không thể tự hạ quyền hoặc tự khóa tài khoản của mình.');
  }
  // Xếp hàng mọi lần đổi quyền/khóa rồi kiểm tra lại người thao tác: hai Admin hạ quyền nhau cùng lúc thì
  // người sau nhận 403 (vừa mất quyền) thay vì cả hai cùng mất quyền; không khóa chéo dòng nên không deadlock.
  await client.query("SELECT pg_advisory_xact_lock(hashtext('notecraft_admin_roles'))");
  const actor = await client.query(
    `SELECT 1 FROM users WHERE uid = $1 AND role = 'admin' AND is_locked = FALSE`,
    [adminUid],
  );
  if (!actor.rowCount) throw new ApiError(403, 'ADMIN_ONLY', 'Bạn không còn quyền quản trị.');
  const found = await client.query('SELECT * FROM users WHERE uid = $1 FOR UPDATE', [uid]);
  const row = found.rows[0];
  if (!row) throw new ApiError(404, 'USER_NOT_FOUND', 'Không tìm thấy tài khoản.');

  const role = patch.role ?? row.role;
  const locked = patch.locked ?? row.is_locked;
  const losesAdmin = row.role === 'admin' && !row.is_locked && (role !== 'admin' || locked);
  if (losesAdmin) {
    const others = await client.query(
      `SELECT 1 FROM users WHERE role = 'admin' AND is_locked = FALSE AND uid <> $1 LIMIT 1`,
      [uid],
    );
    if (!others.rowCount) {
      throw new ApiError(409, 'LAST_ADMIN', 'Đây là quản trị viên cuối cùng, không thể hạ quyền hoặc khóa.');
    }
  }

  const reason = locked ? (patch.lockedReason !== undefined ? patch.lockedReason : row.locked_reason) : null;
  await client.query(
    `UPDATE users SET role = $2::text, is_locked = $3, locked_reason = $4,
            locked_at = CASE WHEN $3 THEN COALESCE(locked_at, NOW()) END,
            -- Mất quyền Admin thì xóa luôn mật khẩu Web Admin (cấp lại quyền phải đặt mật khẩu mới).
            password_hash = CASE WHEN $2::text = 'admin' THEN password_hash END,
            password_updated_at = CASE WHEN $2::text = 'admin' THEN password_updated_at END
      WHERE uid = $1`,
    [uid, role, locked, reason],
  );

  let revokedSessions = 0;
  if (role !== row.role)
    await audit(client, adminUid, 'user.role', 'user', uid, { from: row.role, to: role });
  if (locked && !row.is_locked) {
    const revoked = await client.query(
      'UPDATE sessions SET revoked_at = NOW() WHERE owner_uid = $1 AND revoked_at IS NULL',
      [uid],
    );
    revokedSessions = revoked.rowCount;
    await audit(client, adminUid, 'user.lock', 'user', uid, { reason, revokedSessions });
  } else if (!locked && row.is_locked) {
    await audit(client, adminUid, 'user.unlock', 'user', uid, {});
  } else if (locked && reason !== row.locked_reason) {
    await audit(client, adminUid, 'user.lock_reason', 'user', uid, { reason });
  }
  return { revokedSessions };
}

async function revokeUserSessions(client, adminUid, uid) {
  const found = await client.query('SELECT 1 FROM users WHERE uid = $1', [uid]);
  if (!found.rowCount) throw new ApiError(404, 'USER_NOT_FOUND', 'Không tìm thấy tài khoản.');
  const res = await client.query(
    'UPDATE sessions SET revoked_at = NOW() WHERE owner_uid = $1 AND revoked_at IS NULL',
    [uid],
  );
  await audit(client, adminUid, 'user.sessions_revoke', 'user', uid, { revoked: res.rowCount });
  return { revoked: res.rowCount };
}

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

// ======================= 4. Dung lượng & dọn dẹp =======================

async function storageSummary(db) {
  const [dbSize, tables, photos, topUsers, notes] = await Promise.all([
    db.query('SELECT pg_database_size(current_database())::bigint AS bytes'),
    db.query(
      `SELECT c.relname AS name, pg_total_relation_size(c.oid)::bigint AS bytes, c.reltuples::bigint AS approx_rows
         FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public' AND c.relkind = 'r'
        ORDER BY pg_total_relation_size(c.oid) DESC LIMIT 20`,
    ),
    db.query(
      `SELECT COUNT(*)::int AS count, COALESCE(SUM(size_bytes), 0)::bigint AS bytes,
              COALESCE(MAX(size_bytes), 0)::int AS max_bytes, COALESCE(AVG(size_bytes), 0)::int AS avg_bytes
         FROM photos`,
    ),
    db.query(
      `SELECT p.owner_uid, u.email, u.display_name, COUNT(*)::int AS photos, SUM(p.size_bytes)::bigint AS bytes
         FROM photos p LEFT JOIN users u ON u.uid = p.owner_uid
        GROUP BY p.owner_uid, u.email, u.display_name ORDER BY bytes DESC LIMIT 10`,
    ),
    db.query(
      `SELECT COUNT(*) FILTER (WHERE is_deleted = FALSE)::int AS active,
              COUNT(*) FILTER (WHERE is_deleted AND NOT is_purged)::int AS trashed,
              COUNT(*) FILTER (WHERE is_deleted AND NOT is_purged
                                 AND deleted_at < NOW() - make_interval(days => $1))::int AS expired_trash,
              COUNT(*) FILTER (WHERE is_purged)::int AS tombstones
         FROM notes`,
      [TRASH_DAYS],
    ),
  ]);
  const p = photos.rows[0];
  const nt = notes.rows[0];
  return {
    databaseBytes: num(dbSize.rows[0].bytes),
    tables: tables.rows.map((t) => ({
      name: t.name,
      bytes: num(t.bytes),
      approxRows: Math.max(0, num(t.approx_rows)),
    })),
    photos: { count: p.count, bytes: num(p.bytes), maxBytes: p.max_bytes, avgBytes: p.avg_bytes },
    topUsers: topUsers.rows.map((u) => ({
      uid: u.owner_uid,
      email: u.email,
      displayName: u.display_name,
      photos: u.photos,
      bytes: num(u.bytes),
    })),
    notes: {
      active: nt.active,
      trashed: nt.trashed,
      expiredTrash: nt.expired_trash,
      tombstones: nt.tombstones,
      trashDays: TRASH_DAYS,
    },
  };
}

/**
 * Ảnh mồ côi: không còn ghi chú (chưa xóa vĩnh viễn), thẻ (chưa gỡ) hay Bản tổng hợp chuẩn nào nhắc tới,
 * và đã tải lên quá olderThanDays ngày (chừa thời gian cho máy offline đồng bộ ghi chú lên sau ảnh).
 * dryRun = true chỉ đếm và trả vài ví dụ, không xóa.
 */
async function cleanupOrphanPhotos(db, adminUid, { dryRun, olderThanDays }) {
  const orphans = `
    WITH refs AS (
      SELECT m[1] AS name FROM notes n, regexp_matches(n.content, $2, 'g') AS m WHERE n.is_purged = FALSE
      UNION SELECT m[1] FROM space_posts p, regexp_matches(p.content, $2, 'g') AS m WHERE p.is_deleted = FALSE
      UNION SELECT m[1] FROM space_sessions s, regexp_matches(s.master_markdown, $2, 'g') AS m
    ),
    orphans AS (
      SELECT ph.owner_uid, ph.name, ph.size_bytes, ph.created_at FROM photos ph
       WHERE ph.created_at < NOW() - make_interval(days => $1)
         AND NOT EXISTS (SELECT 1 FROM refs WHERE refs.name = ph.name)
    )`;
  const args = [olderThanDays, PHOTO_PATTERN];
  if (dryRun) {
    const [total, sample] = await Promise.all([
      db.query(
        `${orphans} SELECT COUNT(*)::int AS photos, COALESCE(SUM(size_bytes), 0)::bigint AS bytes FROM orphans`,
        args,
      ),
      db.query(
        `${orphans} SELECT o.owner_uid, u.email, o.name, o.size_bytes, o.created_at
           FROM orphans o LEFT JOIN users u ON u.uid = o.owner_uid ORDER BY o.size_bytes DESC LIMIT 20`,
        args,
      ),
    ]);
    return {
      dryRun: true,
      olderThanDays,
      photos: total.rows[0].photos,
      bytes: num(total.rows[0].bytes),
      sample: sample.rows.map((s) => ({
        ownerUid: s.owner_uid,
        ownerEmail: s.email,
        name: s.name,
        bytes: s.size_bytes,
        createdAt: ms(s.created_at),
      })),
    };
  }
  return withTransaction(async (client) => {
    const res = await client.query(
      `${orphans},
       deleted AS (DELETE FROM photos ph USING orphans o
                    WHERE ph.owner_uid = o.owner_uid AND ph.name = o.name RETURNING ph.size_bytes)
       SELECT COUNT(*)::int AS photos, COALESCE(SUM(size_bytes), 0)::bigint AS bytes FROM deleted`,
      args,
    );
    const result = {
      dryRun: false,
      olderThanDays,
      photos: res.rows[0].photos,
      bytes: num(res.rows[0].bytes),
    };
    await audit(client, adminUid, 'storage.cleanup_orphan_photos', 'storage', null, result);
    return result;
  }, db);
}

async function purgeTrash(db, adminUid) {
  const purged = await purgeExpiredTrash(db, withTransaction);
  await audit(db, adminUid, 'storage.purge_expired_trash', 'storage', null, {
    purged,
    trashDays: TRASH_DAYS,
  });
  return { purged, trashDays: TRASH_DAYS };
}

// ======================= 5. Giám sát AI & @Skill =======================

/**
 * Khoảng ngày [from, to] theo múi giờ thống kê, mặc định 7 ngày gần nhất, tối đa 92 ngày.
 * Ngày trả về dạng chuỗi YYYY-MM-DD (kiểu DATE của node-postgres đổi sang Date giờ địa phương dễ lệch ngày).
 */
async function rangeBounds(db, { from, to, timezone }) {
  const res = await db.query(
    `SELECT to_char(f, 'YYYY-MM-DD') AS from_day, to_char(t, 'YYYY-MM-DD') AS to_day,
            f::timestamp AT TIME ZONE $3::text AS since, (t + 1)::timestamp AT TIME ZONE $3::text AS until
       FROM (SELECT COALESCE($2::date, (NOW() AT TIME ZONE $3::text)::date) AS t) tt,
            LATERAL (SELECT COALESCE($1::date, tt.t - 6) AS f) ff`,
    [from ?? null, to ?? null, timezone],
  );
  const row = res.rows[0];
  const span = (row.until - row.since) / 86_400_000;
  if (span <= 0 || span > 92) {
    throw new ApiError(400, 'VALIDATION_ERROR', 'Khoảng thời gian phải từ 1 đến 92 ngày (from <= to).');
  }
  return row;
}

async function aiUsage(db, { from, to, action, timezone }) {
  const bounds = await rangeBounds(db, { from, to, timezone });
  // Mỗi truy vấn nhận một mảng tham số riêng: pg chỉ đọc mảng khi thật sự gửi truy vấn đi.
  const base = action ? [bounds.since, bounds.until, action] : [bounds.since, bounds.until];
  const args = (...extra) => [...base, ...extra];
  const scope = (t = '') =>
    `${t}created_at >= $1 AND ${t}created_at < $2 ${action ? `AND ${t}action = $3` : ''}`;
  const n = base.length;
  const [totals, byAction, byStatus, series, tools, users, skills, models] = await Promise.all([
    db.query(
      `SELECT COUNT(*)::int AS calls, COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors,
              COALESCE(AVG(latency_ms), 0)::int AS avg_latency,
              COALESCE(percentile_cont(0.95) WITHIN GROUP (ORDER BY latency_ms), 0)::int AS p95_latency,
              COUNT(DISTINCT user_uid)::int AS users
         FROM ai_usage_logs WHERE ${scope()}`,
      args(),
    ),
    db.query(
      `SELECT action, COUNT(*)::int AS calls, COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors,
              COALESCE(AVG(latency_ms), 0)::int AS avg_latency
         FROM ai_usage_logs WHERE ${scope()} GROUP BY action ORDER BY calls DESC`,
      args(),
    ),
    db.query(
      `SELECT status_code, error_code, COUNT(*)::int AS calls
         FROM ai_usage_logs WHERE ${scope()} GROUP BY status_code, error_code ORDER BY calls DESC`,
      args(),
    ),
    db.query(
      `SELECT to_char(d.day, 'YYYY-MM-DD') AS date, COALESCE(a.calls, 0) AS calls, COALESCE(a.errors, 0) AS errors
         FROM generate_series($${n + 1}::date, $${n + 2}::date, INTERVAL '1 day') AS d(day)
         LEFT JOIN (SELECT (created_at AT TIME ZONE $${n + 3}::text)::date AS day, COUNT(*)::int AS calls,
                           COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors
                      FROM ai_usage_logs WHERE ${scope()} GROUP BY 1) a ON a.day = d.day::date
        ORDER BY d.day`,
      args(bounds.from_day, bounds.to_day, timezone),
    ),
    db.query(
      `SELECT step->>'tool' AS tool, COUNT(*)::int AS calls,
              COUNT(*) FILTER (WHERE (step->>'ok')::boolean IS NOT TRUE)::int AS failures,
              COALESCE(AVG((step->>'ms')::int), 0)::int AS avg_ms
         FROM ai_usage_logs, jsonb_array_elements(tool_steps) AS step
        WHERE ${scope()} GROUP BY 1 ORDER BY calls DESC LIMIT 10`,
      args(),
    ),
    db.query(
      `SELECT l.user_uid, u.email, u.display_name, COUNT(*)::int AS calls,
              COUNT(*) FILTER (WHERE l.status_code >= 400)::int AS errors
         FROM ai_usage_logs l LEFT JOIN users u ON u.uid = l.user_uid
        WHERE l.user_uid IS NOT NULL AND ${scope('l.')}
        GROUP BY l.user_uid, u.email, u.display_name ORDER BY calls DESC LIMIT 10`,
      args(),
    ),
    db.query(
      `SELECT skill_slug, COUNT(*)::int AS calls FROM ai_usage_logs
        WHERE ${scope()} AND skill_slug IS NOT NULL GROUP BY 1 ORDER BY calls DESC LIMIT 20`,
      args(),
    ),
    db.query(
      `SELECT COALESCE(model, '(không rõ)') AS model, COUNT(*)::int AS calls FROM ai_usage_logs
        WHERE ${scope()} GROUP BY 1 ORDER BY calls DESC`,
      args(),
    ),
  ]);
  const t = totals.rows[0];
  return {
    from: bounds.from_day,
    to: bounds.to_day,
    timezone,
    totals: { ...t, errorRate: t.calls ? t.errors / t.calls : 0 },
    byAction: byAction.rows,
    byStatus: byStatus.rows.map((r) => ({
      statusCode: r.status_code,
      errorCode: r.error_code,
      calls: r.calls,
    })),
    series: series.rows,
    topTools: tools.rows,
    topUsers: users.rows.map((u) => ({
      uid: u.user_uid,
      email: u.email,
      displayName: u.display_name,
      calls: u.calls,
      errors: u.errors,
    })),
    skills: skills.rows.map((s) => ({ slug: s.skill_slug, calls: s.calls })),
    models: models.rows,
  };
}

async function quotaStatus(db, gemini, checkModel) {
  const [recent, reachable] = await Promise.all([
    db.query(
      `SELECT COUNT(*)::int AS calls,
              COUNT(*) FILTER (WHERE status_code = 429)::int AS quota_429,
              COUNT(*) FILTER (WHERE status_code = 504)::int AS timeout_504,
              COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors,
              COALESCE(AVG(latency_ms), 0)::int AS avg_latency
         FROM ai_usage_logs WHERE created_at >= NOW() - INTERVAL '60 minutes'`,
    ),
    checkModel ? checkModel().catch(() => ({ ok: false })) : Promise.resolve(null),
  ]);
  return {
    gemini: gemini.status?.() ?? { mock: gemini.mock, model: gemini.model, buckets: [] },
    reachable: reachable ? reachable.ok === true : null,
    lastHour: recent.rows[0],
    checkedAt: Date.now(),
  };
}

const skillOut = (r) => ({
  id: r.id,
  slug: r.slug,
  title: r.title,
  description: r.description,
  promptTemplate: r.prompt_template,
  isActive: r.is_active,
  uses30d: r.uses_30d ?? 0,
  createdAt: ms(r.created_at),
  updatedAt: ms(r.updated_at),
});

async function listSkills(db) {
  const res = await db.query(
    `SELECT s.*, (SELECT COUNT(*)::int FROM ai_usage_logs l
                   WHERE l.skill_slug = s.slug AND l.created_at >= NOW() - INTERVAL '30 days') AS uses_30d
       FROM system_skills s ORDER BY s.is_active DESC, s.title`,
  );
  return { skills: res.rows.map(skillOut) };
}

const slugTaken = (err) => {
  if (err.code === '23505' && err.constraint === 'uq_system_skills_slug') {
    throw new ApiError(409, 'SKILL_SLUG_TAKEN', 'Đã có @Skill dùng slug này.');
  }
  throw err;
};

async function createSkill(client, adminUid, body) {
  const res = await client
    .query(
      `INSERT INTO system_skills (id, slug, title, description, prompt_template, is_active)
       VALUES ($1, $2, $3, $4, $5, $6) RETURNING *`,
      [randomUUID(), body.slug, body.title, body.description, body.promptTemplate, body.isActive],
    )
    .catch(slugTaken);
  await audit(client, adminUid, 'skill.create', 'skill', res.rows[0].id, { slug: body.slug });
  return skillOut(res.rows[0]);
}

async function updateSkill(client, adminUid, skillId, patch) {
  const found = await client.query('SELECT * FROM system_skills WHERE id = $1 FOR UPDATE', [skillId]);
  const row = found.rows[0];
  if (!row) throw new ApiError(404, 'SKILL_NOT_FOUND', 'Không tìm thấy @Skill.');
  const res = await client
    .query(
      `UPDATE system_skills SET slug = $2, title = $3, description = $4, prompt_template = $5, is_active = $6,
              updated_at = NOW()
        WHERE id = $1 RETURNING *`,
      [
        skillId,
        patch.slug ?? row.slug,
        patch.title ?? row.title,
        patch.description ?? row.description,
        patch.promptTemplate ?? row.prompt_template,
        patch.isActive ?? row.is_active,
      ],
    )
    .catch(slugTaken);
  await audit(client, adminUid, 'skill.update', 'skill', skillId, { fields: Object.keys(patch) });
  return skillOut(res.rows[0]);
}

async function deleteSkill(client, adminUid, skillId) {
  const res = await client.query('DELETE FROM system_skills WHERE id = $1 RETURNING slug', [skillId]);
  if (!res.rowCount) throw new ApiError(404, 'SKILL_NOT_FOUND', 'Không tìm thấy @Skill.');
  await audit(client, adminUid, 'skill.delete', 'skill', skillId, { slug: res.rows[0].slug });
}

// ======================= Nhật ký quản trị =======================

async function listAudit(db, { cursor, limit }) {
  const args = [];
  let after = '';
  const key = decodeCursor(cursor, 'audit', 2);
  if (key)
    after = `WHERE (a.created_at, a.id) < ($${args.push(key[0])}::timestamptz, $${args.push(key[1])}::bigint)`;
  const res = await db.query(
    `SELECT a.*, a.created_at::text AS k0, u.email AS admin_email, u.display_name AS admin_name
       FROM admin_audit_logs a LEFT JOIN users u ON u.uid = a.admin_uid
      ${after} ORDER BY a.created_at DESC, a.id DESC LIMIT $${args.push(limit + 1)}`,
    args,
  );
  return page(
    res.rows,
    limit,
    'audit',
    (r) => [r.k0, String(r.id)],
    (r) => ({
      id: String(r.id),
      admin: person(r.admin_uid, r.admin_email, r.admin_name),
      action: r.action,
      targetType: r.target_type,
      targetId: r.target_id,
      detail: r.detail,
      createdAt: ms(r.created_at),
    }),
  );
}

module.exports = {
  audit,
  overview,
  listUsers,
  getUser,
  updateUser,
  revokeUserSessions,
  listSpaces,
  getSpace,
  updateSpace,
  listReports,
  resolveReport,
  reportPhoto,
  storageSummary,
  cleanupOrphanPhotos,
  purgeTrash,
  aiUsage,
  quotaStatus,
  listSkills,
  createSkill,
  updateSkill,
  deleteSkill,
  listAudit,
};
