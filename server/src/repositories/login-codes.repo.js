/**
 * Mã đăng nhập qua email (bảng email_login_codes). Mọi hàm chạy trong transaction của route và khóa
 * theo email (pg_advisory_xact_lock) để hai request cùng lúc cho một email không chen nhau.
 */

async function lockEmail(client, key) {
  await client.query('SELECT pg_advisory_xact_lock(hashtext($1))', ['email-code:' + key]);
}

/**
 * Tạo mã mới cho email, sau khi kiểm tra giới hạn:
 * - mỗi email phải chờ resendSec giây giữa hai lần xin mã;
 * - mỗi email tối đa maxPerHour mã, mỗi IP tối đa maxPerIpPerHour mã trong 1 giờ.
 * Mã cũ còn hiệu lực bị vô hiệu hóa (chỉ mã mới nhất dùng được).
 * Trả { id } hoặc { retryAfterSec } nếu phải chờ.
 */
async function createCode(client, { key, codeHash, ip, ttlSec, resendSec, maxPerHour, maxPerIpPerHour }) {
  await lockEmail(client, key);
  const recent = await client.query(
    `SELECT COUNT(*)::int AS count,
            CEIL(EXTRACT(EPOCH FROM (MAX(created_at) + make_interval(secs => $2) - NOW())))::int AS cooldown,
            CEIL(EXTRACT(EPOCH FROM (MIN(created_at) + interval '1 hour' - NOW())))::int AS hour_wait
       FROM email_login_codes
      WHERE email_key = $1 AND created_at > NOW() - interval '1 hour'`,
    [key, resendSec],
  );
  const { count, cooldown, hour_wait: hourWait } = recent.rows[0];
  if (cooldown > 0) return { retryAfterSec: cooldown };
  if (count >= maxPerHour) return { retryAfterSec: Math.max(1, hourWait) };

  if (ip) {
    const byIp = await client.query(
      `SELECT COUNT(*)::int AS count,
              CEIL(EXTRACT(EPOCH FROM (MIN(created_at) + interval '1 hour' - NOW())))::int AS hour_wait
         FROM email_login_codes WHERE ip = $1 AND created_at > NOW() - interval '1 hour'`,
      [ip],
    );
    if (byIp.rows[0].count >= maxPerIpPerHour) return { retryAfterSec: Math.max(1, byIp.rows[0].hour_wait) };
  }

  await client.query(
    `UPDATE email_login_codes SET consumed_at = NOW() WHERE email_key = $1 AND consumed_at IS NULL`,
    [key],
  );
  // Dọn mã cũ của email này (giữ 1 ngày để còn đếm giới hạn theo giờ).
  await client.query(
    `DELETE FROM email_login_codes WHERE email_key = $1 AND created_at < NOW() - interval '1 day'`,
    [key],
  );
  const inserted = await client.query(
    `INSERT INTO email_login_codes (email_key, code_hash, expires_at, ip)
     VALUES ($1, $2, NOW() + make_interval(secs => $3), $4)
     RETURNING id`,
    [key, codeHash, ttlSec, ip ?? null],
  );
  return { id: inserted.rows[0].id };
}

/** Gửi email thất bại: xóa mã vừa tạo để người dùng xin lại ngay, không phải chờ resendSec. */
async function deleteCode(db, id) {
  await db.query('DELETE FROM email_login_codes WHERE id = $1', [id]);
}

/**
 * Kiểm tra mã mới nhất của email. Không ném lỗi để transaction vẫn lưu số lần sai.
 * Trả { status: 'ok' | 'wrong' | 'locked' | 'expired', attemptsLeft? }.
 */
async function checkCode(client, { key, matches, maxAttempts }) {
  await lockEmail(client, key);
  const found = await client.query(
    `SELECT id, code_hash, attempts, consumed_at, expires_at <= NOW() AS expired
       FROM email_login_codes WHERE email_key = $1
      ORDER BY created_at DESC, id DESC LIMIT 1`,
    [key],
  );
  const row = found.rows[0];
  if (!row || row.consumed_at) return { status: 'expired' };
  if (row.attempts >= maxAttempts) return { status: 'locked' };
  if (row.expired) return { status: 'expired' };

  if (!matches(row.code_hash)) {
    const attempts = row.attempts + 1;
    await client.query('UPDATE email_login_codes SET attempts = $2 WHERE id = $1', [row.id, attempts]);
    if (attempts >= maxAttempts) return { status: 'locked' };
    return { status: 'wrong', attemptsLeft: maxAttempts - attempts };
  }
  await client.query('UPDATE email_login_codes SET consumed_at = NOW() WHERE id = $1', [row.id]);
  return { status: 'ok' };
}

module.exports = { createCode, deleteCode, checkCode };
