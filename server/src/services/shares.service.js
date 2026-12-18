const { ApiError } = require('../errors');
const { lockSharing } = require('./locks');

/**
 * Chia sẻ ghi chú. Chỉ chủ ghi chú mời, đổi quyền hoặc thu hồi; người nhận chỉ tự rời đi.
 * Người nhận phải đã đăng nhập NoteCraft ít nhất một lần (để có tài khoản trên máy chủ).
 * Mỗi thao tác cấp server_seq mới cho dòng chia sẻ, người nhận thấy thay đổi ở lần /sync kế tiếp.
 */

const noteNotFound = () => new ApiError(404, 'NOTE_NOT_FOUND', 'Không tìm thấy ghi chú.');

const shareOut = (r) => ({
  uid: r.user_uid,
  email: r.email,
  displayName: r.display_name,
  role: r.role,
  createdAt: r.created_at.getTime(),
  updatedAt: r.updated_at.getTime(),
});

/** Ghi chú còn dùng được và uid là chủ. Người nhận hoặc người lạ đều nhận 404 (không lộ ghi chú). */
async function ownedNote(db, uid, noteId) {
  const res = await db.query('SELECT owner_uid, is_deleted FROM notes WHERE id = $1', [noteId]);
  const row = res.rows[0];
  if (!row || row.owner_uid !== uid || row.is_deleted) throw noteNotFound();
  return row;
}

async function listShares(db, uid, noteId) {
  await ownedNote(db, uid, noteId);
  const res = await db.query(
    `SELECT s.user_uid, s.role, s.created_at, s.updated_at, u.email, u.display_name
       FROM note_shares s JOIN users u ON u.uid = s.user_uid
      WHERE s.note_id = $1 AND s.revoked_at IS NULL
      ORDER BY s.created_at`,
    [noteId],
  );
  return { shares: res.rows.map(shareOut) };
}

/** Mời theo email hoặc đổi quyền người đã được mời. Trả về { share, created }. */
async function shareNote(client, uid, noteId, { email, role }) {
  await lockSharing(client);
  await ownedNote(client, uid, noteId);
  const found = await client.query(
    'SELECT uid FROM users WHERE lower(email) = lower($1) ORDER BY last_login_at DESC LIMIT 1',
    [email],
  );
  const target = found.rows[0]?.uid;
  if (!target) {
    throw new ApiError(
      404,
      'USER_NOT_FOUND',
      'Email này chưa đăng nhập NoteCraft. Người nhận cần đăng nhập ứng dụng một lần trước.',
    );
  }
  if (target === uid) throw new ApiError(422, 'CANNOT_SHARE_SELF', 'Không thể chia sẻ cho chính mình.');

  const before = await client.query(
    'SELECT role, revoked_at FROM note_shares WHERE note_id = $1 AND user_uid = $2',
    [noteId, target],
  );
  const old = before.rows[0];
  const active = old && !old.revoked_at;
  if (!active || old.role !== role) {
    await client.query(
      `INSERT INTO note_shares (note_id, owner_uid, user_uid, role) VALUES ($1, $2, $3, $4)
       ON CONFLICT (note_id, user_uid) DO UPDATE SET
         role = EXCLUDED.role, revoked_at = NULL, updated_at = NOW(),
         server_seq = nextval('sync_seq_global')`,
      [noteId, uid, target, role],
    );
  }
  const res = await client.query(
    `SELECT s.user_uid, s.role, s.created_at, s.updated_at, u.email, u.display_name
       FROM note_shares s JOIN users u ON u.uid = s.user_uid
      WHERE s.note_id = $1 AND s.user_uid = $2`,
    [noteId, target],
  );
  return { share: shareOut(res.rows[0]), created: !active };
}

/** Chủ thu hồi quyền của userUid, hoặc người nhận tự rời (userUid = chính mình). */
async function removeShare(client, uid, noteId, userUid) {
  await lockSharing(client);
  const res = await client.query(
    `SELECT s.owner_uid FROM note_shares s
      WHERE s.note_id = $1 AND s.user_uid = $2 AND s.revoked_at IS NULL`,
    [noteId, userUid],
  );
  const share = res.rows[0];
  if (!share || (share.owner_uid !== uid && userUid !== uid)) {
    throw new ApiError(404, 'SHARE_NOT_FOUND', 'Không tìm thấy lượt chia sẻ này.');
  }
  await client.query(
    `UPDATE note_shares SET revoked_at = NOW(), updated_at = NOW(), server_seq = nextval('sync_seq_global')
      WHERE note_id = $1 AND user_uid = $2`,
    [noteId, userUid],
  );
}

module.exports = { listShares, shareNote, removeShare };
