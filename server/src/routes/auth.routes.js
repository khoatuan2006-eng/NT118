const express = require('express');
const limits = require('../config/limits');
const {
  googleLoginSchema,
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
  perIp = limits.auth.perIp,
  perMinute = limits.auth.perUidPerMinute,
} = {}) {
  const router = express.Router();
  const parseJson = express.json({ limit: limits.auth.bodyLimit, inflate: false });
  const ipGuard = limitRequests(perIp);
  const uidGuard = limitRequests(perMinute, (req) => req.uid);
  const auth = requireUser(tokens?.verifyAccess);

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
      const user = await usersRepo.upsertUser(db, identity, { adminEmails });
      if (user.isLocked) {
        throw new ApiError(403, 'ACCOUNT_LOCKED', 'Tài khoản đã bị tạm khóa bởi quản trị viên.');
      }
      const session = await issue(user.uid, req.valid.body.deviceName ?? null);
      res.json({ ...session, user, latestSyncSeq: await usersRepo.getLatestSyncSeq(db, user.uid) });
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
