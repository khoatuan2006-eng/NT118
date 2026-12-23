const { randomUUID } = require('node:crypto');
const { displayEmail, emailKey } = require('../auth/email-code');

const USER_COLUMNS = `uid,
       email,
       display_name AS "displayName",
       photo_url AS "photoUrl",
       role,
       is_locked AS "isLocked",
       created_at AS "createdAt",
       last_login_at AS "lastLoginAt"`;

async function findUidByIdentity(db, provider, subject) {
  const res = await db.query('SELECT uid FROM user_identities WHERE provider = $1 AND subject = $2', [
    provider,
    subject,
  ]);
  return res.rows[0]?.uid ?? null;
}

async function findUidByEmailKey(db, key) {
  if (!key) return null;
  const res = await db.query('SELECT uid FROM users WHERE email_key = $1', [key]);
  return res.rows[0]?.uid ?? null;
}

async function linkIdentity(db, uid, provider, subject) {
  await db.query(
    `INSERT INTO user_identities (provider, subject, uid) VALUES ($1, $2, $3)
     ON CONFLICT (provider, subject) DO NOTHING`,
    [provider, subject, uid],
  );
}

/** Các cách đăng nhập của tài khoản, vd. ['email', 'google']. */
async function listProviders(db, uid) {
  const res = await db.query('SELECT provider FROM user_identities WHERE uid = $1 ORDER BY provider', [uid]);
  return res.rows.map((r) => r.provider);
}

/**
 * Đăng nhập Google (gọi trong transaction). Tìm tài khoản theo thứ tự:
 *   1. identity Google (mã "sub") đã gắn với tài khoản;
 *   2. tài khoản có cùng email (chỉ khi Google xác nhận email_verified) → gắn thêm Google vào đó;
 *   3. không có thì tạo tài khoản mới uid = 'google:<sub>'.
 * Trùng email_key do hai request cùng lúc → lỗi 23505, route chạy lại một lần.
 */
async function signInWithGoogle(client, identity) {
  const sub = identity.uid.slice('google:'.length);
  const email = displayEmail(identity.email);
  const key = identity.emailVerified === true ? emailKey(email) : null;

  let uid = await findUidByIdentity(client, 'google', sub);
  if (!uid) uid = await findUidByEmailKey(client, key);
  let isNewUser = false;
  if (!uid) {
    uid = identity.uid;
    const inserted = await client.query(
      `INSERT INTO users (uid, provider, email, email_key, display_name, photo_url, last_login_at)
       VALUES ($1, 'google', $2, $3, $4, $5, NOW())
       ON CONFLICT (uid) DO NOTHING`,
      [uid, email, key, identity.displayName ?? null, identity.photoUrl ?? null],
    );
    isNewUser = inserted.rowCount === 1;
  }
  await linkIdentity(client, uid, 'google', sub);

  // Tài khoản tạo bằng Google: email theo Google (như trước). Tài khoản gộp từ email: giữ email
  // người dùng đã gõ. Tên người dùng tự đặt luôn được giữ; tên/ảnh Google chỉ điền chỗ còn trống.
  const native = uid === identity.uid;
  const res = await client.query(
    `UPDATE users SET
       email = CASE WHEN $2 THEN COALESCE($3, email) ELSE COALESCE(email, $3) END,
       display_name = COALESCE(display_name, $4),
       photo_url = COALESCE($5, photo_url),
       last_login_at = NOW()
     WHERE uid = $1
     RETURNING ${USER_COLUMNS}`,
    [uid, native, email, identity.displayName ?? null, identity.photoUrl ?? null],
  );
  // Email Google đổi: cập nhật email_key nếu chưa tài khoản nào khác dùng email đó.
  if (key) {
    await client.query(
      `UPDATE users SET email_key = lower(btrim(email))
        WHERE uid = $1 AND email IS NOT NULL
          AND email_key IS DISTINCT FROM lower(btrim(email))
          AND NOT EXISTS (SELECT 1 FROM users o WHERE o.email_key = lower(btrim(users.email)) AND o.uid <> users.uid)`,
      [uid],
    );
  }
  return { user: res.rows[0], isNewUser };
}

/**
 * Đăng nhập bằng mã email (gọi trong transaction, sau khi mã đúng). Email đã có tài khoản
 * (kể cả tài khoản Google) thì vào tài khoản đó; chưa có thì tạo uid = 'email:<uuid>'.
 */
async function signInWithEmail(client, email) {
  const key = emailKey(email);
  let uid = await findUidByEmailKey(client, key);
  let isNewUser = false;
  if (!uid) {
    uid = 'email:' + randomUUID();
    await client.query(
      `INSERT INTO users (uid, provider, email, email_key, last_login_at) VALUES ($1, 'email', $2, $3, NOW())`,
      [uid, displayEmail(email), key],
    );
    isNewUser = true;
  }
  await linkIdentity(client, uid, 'email', key);
  const res = await client.query(
    `UPDATE users SET last_login_at = NOW() WHERE uid = $1 RETURNING ${USER_COLUMNS}`,
    [uid],
  );
  return { user: res.rows[0], isNewUser };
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
       ARRAY(SELECT provider FROM user_identities WHERE uid = u.uid ORDER BY provider) AS "providers",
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
    providers: row.providers,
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
  signInWithGoogle,
  signInWithEmail,
  listProviders,
  promoteIfAdminEmail,
  isLockedByRefreshHash,
  getLatestSyncSeq,
  getUserWithStats,
  updateDisplayName,
};
