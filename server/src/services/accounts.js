const { ApiError } = require('../errors');

/**
 * Kiểm tra tài khoản bị khóa ở MỌI API cần đăng nhập (không chỉ lúc đăng nhập).
 *
 * Access token là JWT tự chứa nên vẫn hợp lệ tới 15 phút sau khi Admin khóa tài khoản. Bọc hàm
 * verifyAccess để mỗi request đọc thêm users.is_locked; kết quả được nhớ ttlMs (mặc định 30 giây)
 * để không tốn thêm một truy vấn cho mỗi request. Admin khóa thì gọi forget(uid) để có hiệu lực ngay
 * trên máy chủ này.
 *
 * TODO(infra): khi chạy nhiều bản server, bản khác chỉ thấy thay đổi sau tối đa ttlMs. Nếu cần tức thì,
 * phát sự kiện "account-locked" qua Redis pub/sub hoặc PostgreSQL LISTEN/NOTIFY rồi gọi forget(uid).
 */
function createAccountGuard(db, { ttlMs = 30_000, maxEntries = 10_000, now = Date.now } = {}) {
  const cache = new Map();

  async function status(uid) {
    const hit = cache.get(uid);
    if (hit && now() - hit.at < ttlMs) return hit;
    const res = await db.query('SELECT role, is_locked FROM users WHERE uid = $1', [uid]);
    const row = res.rows[0];
    if (!row) {
      cache.delete(uid);
      return null;
    }
    const entry = { at: now(), role: row.role, locked: row.is_locked };
    if (cache.size >= maxEntries) cache.delete(cache.keys().next().value);
    cache.set(uid, entry);
    return entry;
  }

  /** Bọc verifyAccess(token) → { uid, sid, role } và chặn tài khoản bị khóa / đã bị xóa. */
  function wrap(verifyAccess) {
    if (typeof verifyAccess !== 'function') return verifyAccess;
    return async (token) => {
      const identity = await verifyAccess(token);
      const account = await status(identity.uid);
      if (!account)
        throw new ApiError(401, 'INVALID_TOKEN', 'Tài khoản không còn tồn tại. Hãy đăng nhập lại.');
      if (account.locked) throw accountLocked();
      return { ...identity, role: account.role };
    };
  }

  return { wrap, status, forget: (uid) => cache.delete(uid) };
}

const accountLocked = () =>
  new ApiError(403, 'ACCOUNT_LOCKED', 'Tài khoản đã bị khóa. Hãy liên hệ quản trị viên NoteCraft.');

module.exports = { createAccountGuard, accountLocked };
