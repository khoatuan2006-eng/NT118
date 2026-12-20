const express = require('express');
const limits = require('../config/limits');
const {
  googleLoginSchema,
  adminLoginSchema,
  refreshSchema,
  logoutBodySchema,
  profileSchema,
} = require('../schemas/auth.schema');
const { requireUser, limitRequests } = require('../middleware/access');
const { ApiError } = require('../errors');
const { validate, requireJson } = require('../middleware/validate');
const { withTransaction } = require('../config/db');
const usersRepo = require('../repositories/users.repo');
const sessionsRepo = require('../repositories/sessions.repo');
const { accountLocked } = require('../services/accounts');
const { verifyPassword } = require('../auth/passwords');
const { createLoginThrottle } = require('../services/login-throttle');

/**
 * Đăng nhập không dùng Firebase:
 *   app lấy Google ID token (Credential Manager) → POST /auth/google → server kiểm tra với Google,
 *   tạo/cập nhật users, cấp access token (JWT 15 phút) + refresh token (30 ngày, xoay vòng).
 */
function authRoutes({
  db,
  tokens,
  verifyGoogle,
  adminEmails = [],
  loginThrottles,
  perIp = limits.auth.perIp,
  perMinute = limits.auth.perUidPerMinute,
} = {}) {
  const router = express.Router();
  const parseJson = express.json({ limit: limits.auth.bodyLimit, inflate: false });
  const ipGuard = limitRequests(perIp);
  const uidGuard = limitRequests(perMinute, (req) => req.uid);
  const auth = requireUser(tokens?.verifyAccess);
  const throttles = loginThrottles ?? {
    email: createLoginThrottle({
      maxFailures: limits.adminLogin.maxFailuresPerEmail,
      windowMs: limits.adminLogin.windowMs,
    }),
    ip: createLoginThrottle({
      maxFailures: limits.adminLogin.maxFailuresPerIp,
      windowMs: limits.adminLogin.windowMs,
    }),
  };

  const ready = (req, res, next) => {
    if (!db) return next(new ApiError(503, 'DB_UNAVAILABLE', 'Cơ sở dữ liệu chưa sẵn sàng.'));
    if (!tokens) return next(new ApiError(503, 'AUTH_UNAVAILABLE', 'Máy chủ chưa cấu hình JWT_SECRET.'));
    next();
  };

  async function issue(uid, deviceName, client = db) {
    const refresh = tokens.newRefreshToken();
    const sessionId = await sessionsRepo.createSession(client, { uid, deviceName, ...refresh });
    return {
      ...(await tokens.signAccess(uid, sessionId)),
      refreshToken: refresh.refreshToken,
      refreshExpiresAt: refresh.refreshExpiresAt,
    };
  }

  // POST /api/v1/auth/google — đổi Google ID token lấy phiên NoteCraft
  router.post(
    '/auth/google',
    ipGuard,
    ready,
    parseJson,
    requireJson,
    validate(googleLoginSchema),
    async (req, res) => {
      if (!verifyGoogle)
        throw new ApiError(503, 'AUTH_UNAVAILABLE', 'Máy chủ chưa cấu hình GOOGLE_CLIENT_IDS.');
      const identity = await verifyGoogle(req.valid.body.idToken);
      const saved = await usersRepo.upsertUser(db, identity);
      if (saved.isLocked) throw accountLocked();
      // ADMIN_EMAILS chỉ áp cho email Google đã xác minh (email_verified = true trong ID token).
      const { isLocked: _locked, ...user } = await usersRepo.promoteIfAdminEmail(
        db,
        saved,
        identity.emailVerified === true ? adminEmails : [],
      );
      const session = await issue(user.uid, req.valid.body.deviceName ?? null);
      res.json({ ...session, user, latestSyncSeq: await usersRepo.getLatestSyncSeq(db, user.uid) });
    },
  );

  // POST /api/v1/auth/admin-login — Web Admin đăng nhập bằng email + mật khẩu (không qua Google).
  // Chỉ tài khoản role = 'admin' đã đặt mật khẩu (npm run admin -- password <email>).
  // Mọi trường hợp sai (không có email, không phải Admin, chưa đặt mật khẩu, sai mật khẩu) trả cùng một lỗi.
  router.post(
    '/auth/admin-login',
    limitRequests(limits.adminLogin.perIp),
    ready,
    parseJson,
    requireJson,
    validate(adminLoginSchema),
    async (req, res) => {
      const { email, password, deviceName } = req.valid.body;
      const emailKey = email.toLowerCase();
      const wait = throttles.email.blockedFor(emailKey) || throttles.ip.blockedFor(req.ip);
      if (wait) {
        const err = new ApiError(
          429,
          'LOGIN_THROTTLED',
          `Sai mật khẩu quá nhiều lần. Hãy thử lại sau ${Math.ceil(wait / 60)} phút.`,
        );
        err.headers = { 'Retry-After': String(wait) };
        throw err;
      }

      const found = await db.query(
        `SELECT uid, password_hash, is_locked FROM users
          WHERE lower(email) = $1 AND role = 'admin' AND password_hash IS NOT NULL
          ORDER BY created_at LIMIT 1`,
        [emailKey],
      );
      const user = found.rows[0];
      // verifyPassword vẫn băm khi không có tài khoản để thời gian trả lời không lộ email nào là Admin.
      if (!(await verifyPassword(password, user?.password_hash ?? null))) {
        throttles.email.fail(emailKey);
        throttles.ip.fail(req.ip);
        throw new ApiError(401, 'INVALID_CREDENTIALS', 'Email hoặc mật khẩu không đúng.');
      }
      throttles.email.reset(emailKey);
      if (user.is_locked) throw accountLocked();

      await db.query('UPDATE users SET last_login_at = NOW() WHERE uid = $1', [user.uid]);
      await db.query(
        `INSERT INTO admin_audit_logs (admin_uid, action, target_type, target_id, detail)
         VALUES ($1, 'admin.login', 'user', $1, $2::jsonb)`,
        [user.uid, JSON.stringify({ method: 'password', ip: req.ip })],
      );
      const session = await issue(user.uid, deviceName ?? 'Web Admin');
      res.json(session);
    },
  );

  // POST /api/v1/auth/refresh — xoay vòng refresh token, cấp access token mới
  router.post(
    '/auth/refresh',
    ipGuard,
    ready,
    parseJson,
    requireJson,
    validate(refreshSchema),
    async (req, res) => {
      // Tài khoản bị khóa: báo rõ ACCOUNT_LOCKED (thay vì "phiên hết hạn") để app hiện đúng thông báo.
      if (await usersRepo.isLockedByRefreshHash(db, tokens.hashRefresh(req.valid.body.refreshToken))) {
        throw accountLocked();
      }
      const next = tokens.newRefreshToken();
      const rotated = await withTransaction(
        (client) =>
          sessionsRepo.rotateSession(client, {
            oldHash: tokens.hashRefresh(req.valid.body.refreshToken),
            newHash: next.refreshHash,
            newExpiresAt: next.refreshExpiresAt,
          }),
        db,
      );
      if (rotated.error) {
        throw new ApiError(
          401,
          rotated.error,
          'Phiên đăng nhập đã hết hạn hoặc bị thu hồi. Hãy đăng nhập lại.',
        );
      }
      res.json({
        ...(await tokens.signAccess(rotated.uid, rotated.sessionId)),
        refreshToken: next.refreshToken,
        refreshExpiresAt: next.refreshExpiresAt,
      });
    },
  );

  // POST /api/v1/auth/logout — thu hồi phiên hiện tại hoặc mọi thiết bị
  router.post(
    '/auth/logout',
    ipGuard,
    ready,
    auth,
    uidGuard,
    parseJson,
    requireJson,
    validate(logoutBodySchema),
    async (req, res) => {
      await sessionsRepo.revokeSessions(db, {
        uid: req.uid,
        sessionId: req.identity.sid,
        all: req.valid.body.allDevices,
      });
      res.status(204).end();
    },
  );

  // GET /api/v1/users/me — hồ sơ và thống kê
  router.get('/users/me', ipGuard, ready, auth, uidGuard, async (req, res) => {
    const profile = await usersRepo.getUserWithStats(db, req.uid);
    if (!profile) throw new ApiError(404, 'USER_NOT_FOUND', 'Tài khoản không còn tồn tại.');
    res.json(profile);
  });

  // PATCH /api/v1/users/me — đổi tên hiển thị
  router.patch(
    '/users/me',
    ipGuard,
    ready,
    auth,
    uidGuard,
    parseJson,
    requireJson,
    validate(profileSchema),
    async (req, res) => {
      await usersRepo.updateDisplayName(db, req.uid, req.valid.body.displayName);
      res.json(await usersRepo.getUserWithStats(db, req.uid));
    },
  );

  return router;
}

module.exports = { authRoutes };
