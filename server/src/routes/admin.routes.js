const express = require('express');
const limits = require('../config/limits');
const { requireUser, limitRequests } = require('../middleware/access');
const { requireAdmin } = require('../middleware/admin');
const { validate, requireJson } = require('../middleware/validate');
const { withTransaction } = require('../config/db');
const { ApiError } = require('../errors');
const schemas = require('../schemas/admin.schema');
const admin = require('../services/admin.service');

/**
 * API Web Admin (mọi đường dẫn yêu cầu role = 'admin', tài khoản không bị khóa):
 *
 *   GET    /api/v1/admin/me                                   Admin đang đăng nhập (Web kiểm tra quyền)
 *   GET    /api/v1/admin/stats/overview?days=7|30             KPI + chuỗi theo ngày cho biểu đồ
 *   GET    /api/v1/admin/users?q=&role=&locked=&cursor=&limit=
 *   GET    /api/v1/admin/users/:uid                           mức dùng tài nguyên + thiết bị đang đăng nhập
 *   PATCH  /api/v1/admin/users/:uid                           { role?, locked?, lockedReason? }
 *   DELETE /api/v1/admin/users/:uid/sessions                  thu hồi mọi phiên đăng nhập
 *   GET    /api/v1/admin/spaces?q=&locked=&archived=&cursor=&limit=
 *   GET    /api/v1/admin/spaces/:spaceId
 *   PATCH  /api/v1/admin/spaces/:spaceId                      { locked?, lockedReason?, archived? }
 *   GET    /api/v1/admin/reports?status=pending&targetType=&spaceId=&cursor=&limit=
 *   PATCH  /api/v1/admin/reports/:reportId                    { status, action?, note? }
 *   GET    /api/v1/admin/reports/:reportId/photos/:name       ảnh trong thẻ bị báo cáo
 *   GET    /api/v1/admin/storage/summary
 *   POST   /api/v1/admin/storage/cleanup-orphan-photos        { dryRun = true, olderThanDays = 7 }
 *   POST   /api/v1/admin/storage/purge-expired-trash
 *   GET    /api/v1/admin/ai/usage?from=&to=&action=
 *   GET    /api/v1/admin/ai/quota-status?check=true
 *   GET, POST     /api/v1/admin/skills
 *   PATCH, DELETE /api/v1/admin/skills/:skillId
 *   GET    /api/v1/admin/audit-logs?cursor=&limit=            nhật ký thao tác của Admin
 *
 * Quyền riêng tư: không có API nào trả nội dung ghi chú cá nhân (xem admin.service.js).
 */
function adminRoutes(
  gemini,
  { db, tokens, statsTimezone = 'Asia/Ho_Chi_Minh', accountGuard, checkModel } = {},
) {
  const router = express.Router();
  const ready = (req, res, next) => {
    if (!db) return next(new ApiError(503, 'DB_UNAVAILABLE', 'Cơ sở dữ liệu chưa sẵn sàng.'));
    next();
  };
  // Chặn cả nhánh /admin (kể cả đường dẫn không tồn tại) để người ngoài không dò được API quản trị.
  router.use(
    '/admin',
    limitRequests(limits.admin.perIp),
    ready,
    requireUser(tokens?.verifyAccess),
    requireAdmin(db),
    limitRequests(limits.admin.perUidPerMinute, (req) => req.uid),
  );

  const json = [express.json({ limit: limits.admin.bodyLimit, inflate: false }), requireJson];
  const body = (schema) => [...json, validate(schema)];
  const query = (schema) => validate(schema, 'query');
  const params = (schema) => validate(schema, 'params');
  const tx = (fn) => withTransaction(fn, db);

  router.get('/admin/me', (req, res) => {
    res.json({ ...req.admin, timezone: statsTimezone });
  });

  // ----- 1. Tổng quan -----
  router.get('/admin/stats/overview', query(schemas.overviewQuery), async (req, res) => {
    res.json(await admin.overview(db, { days: req.valid.query.days, timezone: statsTimezone }));
  });

  // ----- 2. Người dùng & phiên -----
  router.get('/admin/users', query(schemas.listUsersQuery), async (req, res) => {
    res.json(await admin.listUsers(db, req.valid.query));
  });

  router.get('/admin/users/:uid', params(schemas.userParams), async (req, res) => {
    res.json(await admin.getUser(db, req.valid.params.uid));
  });

  router.patch(
    '/admin/users/:uid',
    params(schemas.userParams),
    body(schemas.updateUserSchema),
    async (req, res) => {
      const { uid } = req.valid.params;
      const { revokedSessions } = await tx((c) => admin.updateUser(c, req.uid, uid, req.valid.body));
      accountGuard?.forget(uid); // khóa có hiệu lực ngay trên máy chủ này, không chờ hết bộ nhớ đệm
      res.json({ ...(await admin.getUser(db, uid)), revokedSessions });
    },
  );

  router.delete('/admin/users/:uid/sessions', params(schemas.userParams), async (req, res) => {
    res.json(await tx((c) => admin.revokeUserSessions(c, req.uid, req.valid.params.uid)));
  });

  // ----- 3. Phòng nhóm & kiểm duyệt -----
  router.get('/admin/spaces', query(schemas.listSpacesQuery), async (req, res) => {
    res.json(await admin.listSpaces(db, req.valid.query));
  });

  router.get('/admin/spaces/:spaceId', params(schemas.spaceParams), async (req, res) => {
    res.json(await admin.getSpace(db, req.valid.params.spaceId));
  });

  router.patch(
    '/admin/spaces/:spaceId',
    params(schemas.spaceParams),
    body(schemas.updateSpaceSchema),
    async (req, res) => {
      const { spaceId } = req.valid.params;
      await tx((c) => admin.updateSpace(c, req.uid, spaceId, req.valid.body));
      res.json(await admin.getSpace(db, spaceId));
    },
  );

  router.get('/admin/reports', query(schemas.listReportsQuery), async (req, res) => {
    res.json(await admin.listReports(db, req.valid.query));
  });

  router.patch(
    '/admin/reports/:reportId',
    params(schemas.reportParams),
    body(schemas.resolveReportSchema),
    async (req, res) => {
      res.json(await tx((c) => admin.resolveReport(c, req.uid, req.valid.params.reportId, req.valid.body)));
    },
  );

  router.get('/admin/reports/:reportId/photos/:name', params(schemas.reportPhotoParams), async (req, res) => {
    const { reportId, name } = req.valid.params;
    const bytes = await admin.reportPhoto(db, reportId, name);
    res.set('Cache-Control', 'private, max-age=300').type('image/jpeg').send(bytes);
  });

  // ----- 4. Dung lượng & dọn dẹp -----
  router.get('/admin/storage/summary', async (req, res) => {
    res.json(await admin.storageSummary(db));
  });

  router.post('/admin/storage/cleanup-orphan-photos', body(schemas.cleanupSchema), async (req, res) => {
    res.json(await admin.cleanupOrphanPhotos(db, req.uid, req.valid.body));
  });

  router.post('/admin/storage/purge-expired-trash', async (req, res) => {
    res.json(await admin.purgeTrash(db, req.uid));
  });

  // ----- 5. Giám sát AI & @Skill -----
  router.get('/admin/ai/usage', query(schemas.aiUsageQuery), async (req, res) => {
    res.json(await admin.aiUsage(db, { ...req.valid.query, timezone: statsTimezone }));
  });

  router.get('/admin/ai/quota-status', query(schemas.quotaQuery), async (req, res) => {
    // ?check=true mới gọi thử Google (có bộ nhớ đệm 30 giây), mặc định chỉ đọc số liệu tại chỗ.
    res.json(await admin.quotaStatus(db, gemini, req.valid.query.check ? checkModel : null));
  });

  router.get('/admin/skills', async (req, res) => {
    res.json(await admin.listSkills(db));
  });

  router.post('/admin/skills', body(schemas.createSkillSchema), async (req, res) => {
    const skill = await tx((c) => admin.createSkill(c, req.uid, req.valid.body));
    res.status(201).location(`/api/v1/admin/skills/${skill.id}`).json(skill);
  });

  router.patch(
    '/admin/skills/:skillId',
    params(schemas.skillParams),
    body(schemas.updateSkillSchema),
    async (req, res) => {
      res.json(await tx((c) => admin.updateSkill(c, req.uid, req.valid.params.skillId, req.valid.body)));
    },
  );

  router.delete('/admin/skills/:skillId', params(schemas.skillParams), async (req, res) => {
    await tx((c) => admin.deleteSkill(c, req.uid, req.valid.params.skillId));
    res.status(204).end();
  });

  // ----- Nhật ký quản trị -----
  router.get('/admin/audit-logs', query(schemas.pageQuery), async (req, res) => {
    res.json(await admin.listAudit(db, req.valid.query));
  });

  return router;
}

module.exports = { adminRoutes };
