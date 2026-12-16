const express = require('express');
const { z } = require('zod');
const { requireUser, limitRequests } = require('../middleware/access');
const { ApiError } = require('../middleware/errors');
const { validate, requireJson } = require('../middleware/validate');
const usersRepo = require('../repositories/users.repo');

const sessionBodySchema = z.strictObject({
  deviceId: z.string().trim().min(1).max(128).optional(),
});

const logoutBodySchema = z.strictObject({
  revokeAllSessions: z.boolean().default(false),
});

function authRoutes({ db, verify, revokeRefreshTokens, perIp = 120, perMinute = 60 } = {}) {
  const router = express.Router();
  const parseJson = express.json({ limit: '16kb', inflate: false });
  const ipGuard = limitRequests(perIp);
  const uidGuard = limitRequests(perMinute, (req) => req.uid);

  const ensureDb = (req, res, next) => {
    if (!db) return next(new ApiError(503, 'DB_UNAVAILABLE', 'Cơ sở dữ liệu chưa sẵn sàng.'));
    next();
  };

  // POST /api/v1/auth/session — Đồng bộ hồ sơ người dùng và trả latestSyncSeq
  router.post(
    '/auth/session',
    ipGuard,
    requireUser(verify, { checkRevoked: true }),
    uidGuard,
    ensureDb,
    parseJson,
    requireJson,
    validate(sessionBodySchema),
    async (req, res) => {
      const user = await usersRepo.upsertUser(db, req.auth);
      const latestSyncSeq = await usersRepo.getLatestSyncSeq(db, req.auth.uid);
      res.status(200).json({
        user,
        serverTime: new Date().toISOString(),
        latestSyncSeq,
      });
    },
  );

  // GET /api/v1/users/me — Hồ sơ người dùng và thống kê ghi chú/thư mục
  router.get('/users/me', ipGuard, requireUser(verify), uidGuard, ensureDb, async (req, res) => {
    const profile = await usersRepo.getUserWithStats(db, req.auth.uid);
    if (!profile) {
      throw new ApiError(
        404,
        'USER_NOT_FOUND',
        'Chưa khởi tạo hồ sơ. Hãy gọi POST /api/v1/auth/session trước.',
      );
    }
    res.status(200).json(profile);
  });

  // POST /api/v1/auth/logout — Đăng xuất (tùy chọn thu hồi mọi thiết bị khi có Service Account)
  router.post(
    '/auth/logout',
    ipGuard,
    requireUser(verify, { checkRevoked: true }),
    uidGuard,
    parseJson,
    requireJson,
    validate(logoutBodySchema),
    async (req, res) => {
      if (req.valid.body.revokeAllSessions && typeof revokeRefreshTokens === 'function') {
        await revokeRefreshTokens(req.auth.uid);
      }
      res.status(204).end();
    },
  );

  return router;
}

module.exports = { authRoutes };
