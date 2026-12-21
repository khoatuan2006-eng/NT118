const { ApiError } = require('../../errors');
const { decodeCursor, page, likePattern, ms } = require('../paging');
const { num, audit } = require('./common');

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

module.exports = {
  listUsers,
  getUser,
  updateUser,
  revokeUserSessions,
};
