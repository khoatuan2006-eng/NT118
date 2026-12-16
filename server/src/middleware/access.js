const { rateLimit } = require('express-rate-limit');
const { ApiError } = require('../errors');

function requireUser(verify, { checkRevoked = false } = {}) {
  return async (req, res, next) => {
    if (typeof verify !== 'function') {
      throw new ApiError(503, 'AUTH_UNAVAILABLE', 'Máy chủ chưa cấu hình xác thực Firebase.');
    }
    const match = /^Bearer ([^\s]+)$/i.exec(req.get('authorization') || '');
    if (!match) {
      throw new ApiError(401, 'AUTH_REQUIRED', 'Vui lòng đăng nhập Google để tiếp tục.');
    }
    try {
      const decoded = await verify(match[1], { checkRevoked });
      if (
        typeof decoded?.uid !== 'string' ||
        !decoded.uid ||
        decoded.uid.includes('/') ||
        ['.', '..'].includes(decoded.uid)
      ) {
        throw new ApiError(401, 'INVALID_TOKEN', 'Vui lòng đăng nhập lại.');
      }
      req.uid = decoded.uid;
      req.identity = decoded;
      req.auth = {
        uid: decoded.uid,
        email: typeof decoded.email === 'string' ? decoded.email : null,
        displayName: typeof decoded.name === 'string' ? decoded.name : null,
        photoUrl: typeof decoded.picture === 'string' ? decoded.picture : null,
      };
    } catch (err) {
      if (err instanceof ApiError) throw err;
      if (
        [
          'auth/argument-error',
          'auth/id-token-expired',
          'auth/invalid-id-token',
          'auth/id-token-revoked',
          'auth/user-disabled',
        ].includes(err.code)
      ) {
        throw new ApiError(401, 'INVALID_TOKEN', 'Phiên đăng nhập không hợp lệ. Hãy đăng nhập lại.');
      }
      throw new ApiError(503, 'AUTH_UNAVAILABLE', 'Tạm thời không xác thực được. Hãy thử lại.');
    }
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
