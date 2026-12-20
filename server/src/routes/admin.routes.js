const express = require('express');
const limits = require('../config/limits');
const { requireUser, requireAdmin, limitRequests } = require('../middleware/access');
const { validate, requireJson } = require('../middleware/validate');
const { withTransaction } = require('../config/db');
const { ApiError } = require('../errors');
const schemas = require('../schemas/admin.schema');
const admin = require('../services/admin.service');

/** API quản trị dành riêng cho Web Admin (mọi route đều yêu cầu JWT + role = 'admin'). */
function adminRoutes({ db, tokens } = {}) {
  const router = express.Router();
  const ready = (req, res, next) => {
    if (!db) return next(new ApiError(503, 'DB_UNAVAILABLE', 'Cơ sở dữ liệu chưa sẵn sàng.'));
    next();
  };
  const guard = [
    limitRequests(limits.rest.perIp),
    ready,
    requireUser(tokens?.verifyAccess),
    requireAdmin(db),
  ];
  const json = [express.json({ limit: '64kb', inflate: false }), requireJson];

  router.get('/stats/overview', guard, async (req, res) => {
    res.json(await admin.getOverview(db));
  });

  router.get('/users', guard, validate(schemas.listQuery, 'query'), async (req, res) => {
    res.json(await admin.listUsers(db, req.valid.query));
  });

  router.patch(
    '/users/:uid',
    guard,
    validate(schemas.uidParams, 'params'),
    json,
    validate(schemas.patchUserBody),
    async (req, res) => {
      res.json(await admin.updateUser(db, req.valid.params.uid, req.valid.body));
    },
  );

  router.delete('/users/:uid/sessions', guard, validate(schemas.uidParams, 'params'), async (req, res) => {
    res.json(await admin.revokeUserSessions(db, req.valid.params.uid));
  });

  router.get('/spaces', guard, validate(schemas.listQuery, 'query'), async (req, res) => {
    res.json(await admin.listSpaces(db, req.valid.query));
  });

  router.patch(
    '/spaces/:spaceId',
    guard,
    validate(schemas.spaceParams, 'params'),
    json,
    validate(schemas.patchSpaceBody),
    async (req, res) => {
      res.json(await admin.updateSpace(db, req.valid.params.spaceId, req.valid.body));
    },
  );

  router.get('/reports', guard, validate(schemas.reportsQuery, 'query'), async (req, res) => {
    res.json(await admin.listReports(db, req.valid.query));
  });

  router.patch(
    '/reports/:reportId',
    guard,
    validate(schemas.reportParams, 'params'),
    json,
    validate(schemas.patchReportBody),
    async (req, res) => {
      res.json(
        await withTransaction(
          (c) => admin.resolveReport(c, req.uid, req.valid.params.reportId, req.valid.body),
          db,
        ),
      );
    },
  );

  router.get('/storage/summary', guard, async (req, res) => {
    res.json(await admin.getStorageSummary(db));
  });

  router.post('/storage/cleanup-orphan-photos', guard, async (req, res) => {
    res.json(await admin.cleanupOrphanPhotos(db));
  });

  router.get('/ai/usage', guard, validate(schemas.usageQuery, 'query'), async (req, res) => {
    res.json(await admin.getAiUsage(db, req.valid.query));
  });

  router.get('/skills', guard, async (req, res) => {
    res.json(await admin.listSkills(db));
  });

  router.post('/skills', guard, json, validate(schemas.createSkillBody), async (req, res) => {
    res.status(201).json(await admin.createSkill(db, req.valid.body));
  });

  router.patch(
    '/skills/:skillId',
    guard,
    validate(schemas.skillParams, 'params'),
    json,
    validate(schemas.patchSkillBody),
    async (req, res) => {
      res.json(await admin.updateSkill(db, req.valid.params.skillId, req.valid.body));
    },
  );

  router.delete('/skills/:skillId', guard, validate(schemas.skillParams, 'params'), async (req, res) => {
    await admin.deleteSkill(db, req.valid.params.skillId);
    res.status(204).end();
  });

  return router;
}

module.exports = { adminRoutes };
