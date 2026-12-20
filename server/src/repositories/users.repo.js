async function upsertUser(
  db,
  { uid, provider = 'google', email = null, displayName = null, photoUrl = null },
  { adminEmails = [] } = {},
) {
  const isAdminEmail = Boolean(email && adminEmails.includes(String(email).trim().toLowerCase()));
  const res = await db.query(
    `INSERT INTO users (uid, provider, email, display_name, photo_url, role, last_login_at)
     VALUES ($1, $5, $2, $3, $4, CASE WHEN $6 THEN 'admin' ELSE 'user' END, NOW())
     ON CONFLICT (uid) DO UPDATE SET
       email = COALESCE(EXCLUDED.email, users.email),
       display_name = COALESCE(users.display_name, EXCLUDED.display_name), -- giữ tên người dùng đã tự đặt
       photo_url = COALESCE(EXCLUDED.photo_url, users.photo_url),
       role = CASE WHEN $6 THEN 'admin' ELSE users.role END,
       last_login_at = NOW()
     RETURNING uid,
               email,
               display_name AS "displayName",
               photo_url AS "photoUrl",
               role,
               is_locked AS "isLocked",
               created_at AS "createdAt",
               last_login_at AS "lastLoginAt"`,
    [uid, email, displayName, photoUrl, provider, isAdminEmail],
  );
  return res.rows[0];
}

/** Email nằm trong ADMIN_EMAILS thì nâng lên admin (chỉ nâng, không bao giờ hạ quyền). */
async function promoteIfAdminEmail(db, user, adminEmails = []) {
  const email = user.email?.toLowerCase();
  if (user.role === 'admin' || !email || !adminEmails.some((e) => e.toLowerCase() === email)) return user;
  await db.query(`UPDATE users SET role = 'admin' WHERE uid = $1`, [user.uid]);
  return { ...user, role: 'admin' };
}

/** Tài khoản sở hữu refresh token này có đang bị khóa không (null nếu không tìm thấy phiên). */
async function isLockedByRefreshHash(db, refreshHash) {
  const res = await db.query(
    `SELECT u.is_locked FROM sessions s JOIN users u ON u.uid = s.owner_uid WHERE s.refresh_hash = $1`,
    [refreshHash],
  );
  return res.rows[0]?.is_locked ?? null;
}

async function getLatestSyncSeq(db, uid) {
  const res = await db.query(
    `SELECT GREATEST(
       COALESCE((SELECT MAX(server_seq) FROM notes WHERE owner_uid = $1), 0),
       COALESCE((SELECT MAX(server_seq) FROM folders WHERE owner_uid = $1), 0)
     )::bigint AS "latestSyncSeq"`,
    [uid],
  );
  return Number(res.rows[0]?.latestSyncSeq || 0);
}

async function getUserWithStats(db, uid) {
  const res = await db.query(
    `SELECT
       u.uid,
       u.email,
       u.display_name AS "displayName",
       u.photo_url AS "photoUrl",
       u.role,
       u.created_at AS "createdAt",
       u.last_login_at AS "lastLoginAt",
       (SELECT COUNT(*)::int FROM notes WHERE owner_uid = u.uid AND is_deleted = FALSE AND is_purged = FALSE) AS "activeNotes",
       (SELECT COUNT(*)::int FROM notes WHERE owner_uid = u.uid AND is_deleted = TRUE AND is_purged = FALSE) AS "trashedNotes",
       (SELECT COUNT(*)::int FROM folders WHERE owner_uid = u.uid AND is_deleted = FALSE) AS "folders"
     FROM users u
     WHERE u.uid = $1`,
    [uid],
  );
  const row = res.rows[0];
  if (!row) return null;
  return {
    uid: row.uid,
    email: row.email,
    displayName: row.displayName,
    photoUrl: row.photoUrl,
    role: row.role,
    createdAt: row.createdAt,
    lastLoginAt: row.lastLoginAt,
    stats: {
      activeNotes: row.activeNotes,
      trashedNotes: row.trashedNotes,
      folders: row.folders,
    },
  };
}

/** Đổi tên hiển thị (người dùng tự đặt trong app). */
async function updateDisplayName(db, uid, displayName) {
  await db.query('UPDATE users SET display_name = $2 WHERE uid = $1', [uid, displayName]);
}

module.exports = {
  upsertUser,
  promoteIfAdminEmail,
  isLockedByRefreshHash,
  getLatestSyncSeq,
  getUserWithStats,
  updateDisplayName,
};
