const { rateLimit } = require('express-rate-limit');
const { createFirebaseAuth } = require('../config/firebaseAdmin');
const { ApiError } = require('../errors');

function firebaseVerifier(projectId) {
  if (!projectId || process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    throw new Error('Cần Firebase project ID thật và phải tắt Auth Emulator.');
  }
  const fb = createFirebaseAuth({ projectId });
  return (token, opts) => fb.verify(token, opts);
}

// Giữ tạm cho tương thích data.test.js trước khi chuyển hẳn sang PostgreSQL ở Chặng 2
function firebaseServices(projectId) {
  if (!projectId || process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    throw new Error('Cần Firebase project ID thật và phải tắt Auth Emulator.');
  }
  const { initializeApp, getApps } = require('firebase-admin/app');
  const { getAuth } = require('firebase-admin/auth');
  const { getFirestore } = require('firebase-admin/firestore');
  const appName = `notecraft-legacy-${projectId}`;
  const app = getApps().find((a) => a.name === appName) || initializeApp({ projectId }, appName);
  const auth = getAuth(app);
  let credentialsReady;
  function ready() {
    if (process.env.FIRESTORE_EMULATOR_HOST) return;
    credentialsReady ??= app.options.credential
      .getAccessToken()
      .then(() => true)
      .catch((error) => {
        credentialsReady = undefined;
        throw error;
      });
    return credentialsReady;
  }
  return { verify: (token) => auth.verifyIdToken(token), db: getFirestore(app), ready };
}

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

module.exports = { requireUser, firebaseVerifier, firebaseServices, limitRequests };
