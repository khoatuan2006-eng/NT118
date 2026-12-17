const { randomUUID } = require('node:crypto');

/** Tạo phiên mới cho một thiết bị. */
async function createSession(db, { uid, refreshHash, refreshExpiresAt, deviceName = null }) {
  const id = randomUUID();
  await db.query(
    `INSERT INTO sessions (id, owner_uid, refresh_hash, device_name, expires_at)
     VALUES ($1, $2, $3, $4, to_timestamp($5 / 1000.0))`,
    [id, uid, refreshHash, deviceName, refreshExpiresAt],
  );
  return id;
}

/**
 * Xoay vòng refresh token trong một transaction:
 * - token hợp lệ: thu hồi phiên cũ, tạo phiên mới (trả { uid, sessionId }).
 * - token đã bị thu hồi mà vẫn được dùng lại (có thể bị đánh cắp): thu hồi MỌI phiên của tài khoản.
 * - không tìm thấy / hết hạn: trả { error }.
 */
async function rotateSession(client, { oldHash, newHash, newExpiresAt }) {
  const found = await client.query(
    `SELECT id, owner_uid, device_name, revoked_at, expires_at < NOW() AS expired
       FROM sessions WHERE refresh_hash = $1 FOR UPDATE`,
    [oldHash],
  );
  const row = found.rows[0];
  if (!row) return { error: 'INVALID_REFRESH' };
  if (row.revoked_at) {
    await client.query('UPDATE sessions SET revoked_at = NOW() WHERE owner_uid = $1 AND revoked_at IS NULL', [
      row.owner_uid,
    ]);
    return { error: 'REFRESH_REUSED' };
  }
  if (row.expired) return { error: 'INVALID_REFRESH' };
  const sessionId = await createSession(client, {
    uid: row.owner_uid,
    refreshHash: newHash,
    refreshExpiresAt: newExpiresAt,
    deviceName: row.device_name,
  });
  await client.query(
    'UPDATE sessions SET revoked_at = NOW(), replaced_by = $2, last_used_at = NOW() WHERE id = $1',
    [row.id, sessionId],
  );
  return { uid: row.owner_uid, sessionId };
}

/** Đăng xuất một phiên (sid lấy từ access token) hoặc mọi phiên của tài khoản. */
async function revokeSessions(db, { uid, sessionId = null, all = false }) {
  if (all) {
    await db.query('UPDATE sessions SET revoked_at = NOW() WHERE owner_uid = $1 AND revoked_at IS NULL', [
      uid,
    ]);
  } else if (sessionId) {
    await db.query(
      'UPDATE sessions SET revoked_at = NOW() WHERE id = $1 AND owner_uid = $2 AND revoked_at IS NULL',
      [sessionId, uid],
    );
  }
}

module.exports = { createSession, rotateSession, revokeSessions };
