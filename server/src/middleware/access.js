const { rateLimit } = require('express-rate-limit');
const { ApiError } = require('./errors');

function firebaseVerifier(projectId) {
  if (!projectId || process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    throw new Error('Cần Firebase project ID thật và phải tắt Auth Emulator.');
  }
  const { initializeApp } = require('firebase-admin/app');
  const { getAuth } = require('firebase-admin/auth');
  const auth = getAuth(initializeApp({ projectId }));
  return token => auth.verifyIdToken(token);
}

function requireUser(verify) {
  return async (req, res, next) => {
    const match = /^Bearer ([^\s]+)$/i.exec(req.get('authorization') || '');
    if (!match) throw new ApiError(401, 'AUTH_REQUIRED', 'Đăng nhập Google để dùng trợ lý AI.');
    try {
      const decoded = await verify(match[1]);
      if (!decoded?.uid) throw new ApiError(401, 'INVALID_TOKEN', 'Vui lòng đăng nhập lại.');
      req.uid = decoded.uid;
    } catch (err) {
      if (err instanceof ApiError) throw err;
      if (['auth/argument-error', 'auth/id-token-expired', 'auth/invalid-id-token',
        'auth/id-token-revoked', 'auth/user-disabled'].includes(err.code)) {
        throw new ApiError(401, 'INVALID_TOKEN', 'Phiên đăng nhập không hợp lệ. Hãy đăng nhập lại.');
      }
      throw new ApiError(503, 'AUTH_UNAVAILABLE', 'Tạm thời không xác thực được. Hãy thử lại.');
    }
    next();
  };
}

function limitRequests(limit, keyGenerator) {
  return rateLimit({
    windowMs: 60_000, limit, standardHeaders: 'draft-7', legacyHeaders: false,
    ...(keyGenerator && { keyGenerator }),
    handler: (req, res, next) => next(new ApiError(429, 'RATE_LIMIT', 'Gửi quá nhiều yêu cầu. Hãy thử lại sau một phút.')),
  });
}

module.exports = { requireUser, firebaseVerifier, limitRequests };
