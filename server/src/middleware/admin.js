const { ApiError } = require('../errors');

/**
 * Chặn toàn bộ nhánh /api/v1/admin/* cho người không phải Admin. Đặt sau requireUser.
 * Đọc thẳng DB (không dùng bộ nhớ đệm) để hạ quyền một Admin có hiệu lực ngay lập tức.
 */
function requireAdmin(db) {
  return async (req, res, next) => {
    const found = await db.query('SELECT role, is_locked, email, display_name FROM users WHERE uid = $1', [
      req.uid,
    ]);
    const me = found.rows[0];
    if (!me || me.is_locked || me.role !== 'admin') {
      throw new ApiError(403, 'ADMIN_ONLY', 'Chỉ quản trị viên NoteCraft mới dùng được chức năng này.');
    }
    req.admin = { uid: req.uid, email: me.email, displayName: me.display_name };
    next();
  };
}

module.exports = { requireAdmin };
