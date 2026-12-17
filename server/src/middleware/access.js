const { rateLimit } = require('express-rate-limit');
const { ApiError } = require('../errors');

/**
 * Yêu cầu access token NoteCraft (Authorization: Bearer <jwt>).
 * verify(token) trả { uid, sid } hoặc ném ApiError 401; lỗi khác coi là máy chủ xác thực đang lỗi.
 */
function requireUser(verify) {
  return async (req, res, next) => {
    if (typeof verify !== 'function') {
      throw new ApiError(503, 'AUTH_UNAVAILABLE', 'Máy chủ chưa cấu hình đăng nhập (JWT_SECRET).');
    }
    const match = /^Bearer ([^\s]+)$/i.exec(req.get('authorization') || '');
    if (!match) throw new ApiError(401, 'AUTH_REQUIRED', 'Vui lòng đăng nhập Google để tiếp tục.');
    let identity;
    try {
      identity = await verify(match[1]);
    } catch (err) {
      if (err instanceof ApiError) throw err;
      throw new ApiError(503, 'AUTH_UNAVAILABLE', 'Tạm thời không xác thực được. Hãy thử lại.');
    }
    if (typeof identity?.uid !== 'string' || !identity.uid || identity.uid.length > 128) {
      throw new ApiError(401, 'INVALID_TOKEN', 'Vui lòng đăng nhập lại.');
    }
    req.uid = identity.uid;
    req.identity = identity;
    next();
  };
}

function limitRequests(limit, keyGenerator) {
  return rateLimit({
    windowMs: 60_000,
    limit,
    standardHeaders: 'draft-7',
    legacyHeaders: false,
    ...(keyGenerator && { keyGenerator }),
    handler: (req, res, next) =>
      next(new ApiError(429, 'RATE_LIMIT', 'Gửi quá nhiều yêu cầu. Hãy thử lại sau một phút.')),
  });
}

module.exports = { requireUser, limitRequests };
