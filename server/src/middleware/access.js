const { rateLimit } = require('express-rate-limit');
const { ApiError } = require('./errors');

function firebaseServices(projectId) {
  if (!projectId || process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    throw new Error('Cần Firebase project ID thật và phải tắt Auth Emulator.');
  }
  const { initializeApp } = require('firebase-admin/app');
  const { getAuth } = require('firebase-admin/auth');
  const { getFirestore } = require('firebase-admin/firestore');
  const app = initializeApp({ projectId });
  const auth = getAuth(app);
  // Fail fast before Firestore starts retrying RPCs on an unconfigured laptop.
  let credentialsReady;
  function ready() {
    if (process.env.FIRESTORE_EMULATOR_HOST) return;
    credentialsReady ??= app.options.credential.getAccessToken().then(() => true).catch(error => {
      credentialsReady = undefined;
      throw error;
    });
    return credentialsReady;
  }
  return { verify: token => auth.verifyIdToken(token), db: getFirestore(app), ready };
}

const firebaseVerifier = projectId => firebaseServices(projectId).verify;

function requireUser(verify) {
  return async (req, res, next) => {
    const match = /^Bearer ([^\s]+)$/i.exec(req.get('authorization') || '');
    if (!match) throw new ApiError(401, 'AUTH_REQUIRED', 'Vui lòng đăng nhập Google.');
    try {
      const decoded = await verify(match[1]);
      if (typeof decoded?.uid !== 'string' || !decoded.uid || decoded.uid.includes('/') ||
          ['.', '..'].includes(decoded.uid)) throw new ApiError(401, 'INVALID_TOKEN', 'Vui lòng đăng nhập lại.');
      req.uid = decoded.uid;
      req.identity = decoded;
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

module.exports = { requireUser, firebaseVerifier, firebaseServices, limitRequests };
