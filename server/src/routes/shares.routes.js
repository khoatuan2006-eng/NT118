const express = require('express');
const limits = require('../config/limits');
const { requireUser, limitRequests } = require('../middleware/access');
const { validate, requireJson } = require('../middleware/validate');
const { withTransaction } = require('../config/db');
const { ApiError } = require('../errors');
const schemas = require('../schemas/shares.schema');
const shares = require('../services/shares.service');

/**
 * Chia sẻ ghi chú:
 * - GET    /api/v1/notes/:noteId/shares           (chủ) danh sách người được chia sẻ
 * - PUT    /api/v1/notes/:noteId/shares           (chủ) mời theo email hoặc đổi quyền { email, role }
 * - DELETE /api/v1/notes/:noteId/shares/:userUid  (chủ) thu hồi; userUid = "me": người nhận tự rời
 */
function sharesRoutes({ db, tokens } = {}) {
  const router = express.Router();
  const ready = (req, res, next) => {
    if (!db) return next(new ApiError(503, 'DB_UNAVAILABLE', 'Cơ sở dữ liệu chưa sẵn sàng.'));
    next();
  };
  const guard = [
    limitRequests(limits.rest.perIp),
    ready,
    requireUser(tokens?.verifyAccess),
    limitRequests(limits.rest.perUidPerMinute, (req) => req.uid),
  ];
  const tx = (fn) => withTransaction(fn, db);

  router.get('/notes/:noteId/shares', guard, validate(schemas.noteParams, 'params'), async (req, res) => {
    res.json(await shares.listShares(db, req.uid, req.valid.params.noteId));
  });

  router.put(
    '/notes/:noteId/shares',
    guard,
    validate(schemas.noteParams, 'params'),
    express.json({ limit: '4kb', inflate: false }),
    requireJson,
    validate(schemas.shareBody),
    async (req, res) => {
      const { share, created } = await tx((c) =>
        shares.shareNote(c, req.uid, req.valid.params.noteId, req.valid.body),
      );
      res.status(created ? 201 : 200).json(share);
    },
  );

  router.delete(
    '/notes/:noteId/shares/:userUid',
    guard,
    validate(schemas.shareParams, 'params'),
    async (req, res) => {
      const { noteId, userUid } = req.valid.params;
      await tx((c) => shares.removeShare(c, req.uid, noteId, userUid === 'me' ? req.uid : userUid));
      res.status(204).end();
    },
  );

  return router;
}

module.exports = { sharesRoutes };
