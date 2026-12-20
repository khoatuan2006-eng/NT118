const express = require('express');
const limits = require('../config/limits');
const { requireUser, limitRequests } = require('../middleware/access');
const { validate, requireJson } = require('../middleware/validate');
const { withTransaction } = require('../config/db');
const { ApiError } = require('../errors');
const schemas = require('../schemas/spaces.schema');
const spaces = require('../services/spaces.service');

/**
 * Phòng ghi chú nhóm (xem spaces.service.js cho quy tắc quyền):
 *
 *   GET, POST  /api/v1/spaces                         danh sách phòng đang tham gia / tạo phòng (sinh joinCode)
 *   POST       /api/v1/spaces/join                    vào phòng bằng mã 6 ký tự (hoặc QR chứa mã)
 *   GET, PATCH, DELETE /api/v1/spaces/:spaceId        chi tiết + thành viên / sửa / lưu trữ phòng
 *   PATCH, DELETE /api/v1/spaces/:spaceId/members/:userUid   đổi vai trò / mời ra (userUid = "me": tự rời)
 *   GET, POST  /api/v1/spaces/:spaceId/sessions       buổi học / cuộc họp
 *   GET, PATCH, DELETE /api/v1/sessions/:sessionId
 *   PATCH      /api/v1/sessions/:sessionId/master     Bản tổng hợp chuẩn (ETag/If-Match theo master.version)
 *   GET, POST  /api/v1/sessions/:sessionId/posts      thẻ ghi chú (?sort=top|new)
 *   PATCH, DELETE /api/v1/posts/:postId
 *   POST       /api/v1/posts/:postId/vote             bật/tắt 👍 (body { voted } để đặt hẳn)
 *   GET, POST  /api/v1/posts/:postId/comments         hỏi đáp dưới thẻ
 *   DELETE     /api/v1/comments/:commentId
 *   POST       /api/v1/posts/:postId/fork             sao thẻ về sổ ghi chú cá nhân
 *   POST       /api/v1/reports                        báo cáo vi phạm
 */
function spacesRoutes({ db, tokens } = {}) {
  const router = express.Router();
  const ready = (req, res, next) => {
    if (!db) return next(new ApiError(503, 'DB_UNAVAILABLE', 'Cơ sở dữ liệu chưa sẵn sàng.'));
    next();
  };
  const guard = [
    limitRequests(limits.spaces.perIp),
    ready,
    requireUser(tokens?.verifyAccess),
    limitRequests(limits.spaces.perUidPerMinute, (req) => req.uid),
  ];
  // Vào phòng bằng mã: giới hạn riêng để không dò được mã của phòng khác.
  const joinGuard = limitRequests(limits.spaces.joinPerUidPerMinute, (req) => req.uid);
  const json = [express.json({ limit: limits.spaces.bodyLimit, inflate: false }), requireJson];
  const tx = (fn) => withTransaction(fn, db);

  const space = validate(schemas.spaceParams, 'params');
  const member = validate(schemas.memberParams, 'params');
  const session = validate(schemas.sessionParams, 'params');
  const post = validate(schemas.postParams, 'params');
  const comment = validate(schemas.commentParams, 'params');
  const body = (schema) => [...json, validate(schema)];
  const page = validate(schemas.pageQuery, 'query');

  /** If-Match: "<version>" (không bắt buộc). */
  function ifMatch(req) {
    const header = req.get('if-match');
    if (!header) return null;
    const match = /^(?:W\/)?"?(\d{1,9})"?$/.exec(header.trim());
    if (!match) throw new ApiError(400, 'VALIDATION_ERROR', 'If-Match phải có dạng "<version>".');
    return Number(match[1]);
  }

  // ----- Phòng -----
  router.get('/spaces', guard, validate(schemas.listSpacesQuery, 'query'), async (req, res) => {
    res.json(await spaces.listSpaces(db, req.uid, req.valid.query));
  });

  router.post('/spaces', guard, body(schemas.createSpaceSchema), async (req, res) => {
    const created = await tx((c) => spaces.createSpace(c, req.uid, req.valid.body));
    res.status(201).location(`/api/v1/spaces/${created.id}`).json(created);
  });

  router.post('/spaces/join', guard, joinGuard, body(schemas.joinSchema), async (req, res) => {
    const { spaceId, joined } = await tx((c) => spaces.joinSpace(c, req.uid, req.valid.body.joinCode));
    res.status(joined ? 201 : 200).json(await spaces.getSpace(db, req.uid, spaceId));
  });

  router.get('/spaces/:spaceId', guard, space, async (req, res) => {
    res.json(await spaces.getSpace(db, req.uid, req.valid.params.spaceId));
  });

  router.patch('/spaces/:spaceId', guard, space, body(schemas.updateSpaceSchema), async (req, res) => {
    res.json(await tx((c) => spaces.updateSpace(c, req.uid, req.valid.params.spaceId, req.valid.body)));
  });

  router.delete('/spaces/:spaceId', guard, space, async (req, res) => {
    res.json(await tx((c) => spaces.archiveSpace(c, req.uid, req.valid.params.spaceId)));
  });

  router.patch(
    '/spaces/:spaceId/members/:userUid',
    guard,
    member,
    body(schemas.memberRoleSchema),
    async (req, res) => {
      const { spaceId, userUid } = req.valid.params;
      res.json(await tx((c) => spaces.setMemberRole(c, req.uid, spaceId, userUid, req.valid.body.role)));
    },
  );

  router.delete('/spaces/:spaceId/members/:userUid', guard, member, async (req, res) => {
    const { spaceId, userUid } = req.valid.params;
    await tx((c) => spaces.removeMember(c, req.uid, spaceId, userUid === 'me' ? req.uid : userUid));
    res.status(204).end();
  });

  // ----- Buổi học / họp -----
  router.get('/spaces/:spaceId/sessions', guard, space, page, async (req, res) => {
    res.json(await spaces.listSessions(db, req.uid, req.valid.params.spaceId, req.valid.query));
  });

  router.post('/spaces/:spaceId/sessions', guard, space, body(schemas.sessionSchema), async (req, res) => {
    const created = await tx((c) =>
      spaces.createSession(c, req.uid, req.valid.params.spaceId, req.valid.body),
    );
    res.status(201).location(`/api/v1/sessions/${created.id}`).json(created);
  });

  router.get('/sessions/:sessionId', guard, session, async (req, res) => {
    const found = await spaces.getSession(db, req.uid, req.valid.params.sessionId);
    res.set('ETag', `"${found.master.version}"`).json(found);
  });

  router.patch('/sessions/:sessionId', guard, session, body(schemas.sessionSchema), async (req, res) => {
    res.json(await tx((c) => spaces.updateSession(c, req.uid, req.valid.params.sessionId, req.valid.body)));
  });

  router.delete('/sessions/:sessionId', guard, session, async (req, res) => {
    await tx((c) => spaces.deleteSession(c, req.uid, req.valid.params.sessionId));
    res.status(204).end();
  });

  router.patch(
    '/sessions/:sessionId/master',
    guard,
    session,
    body(schemas.masterSchema),
    async (req, res) => {
      const expected = ifMatch(req);
      const master = await tx((c) =>
        spaces.updateMaster(c, req.uid, req.valid.params.sessionId, expected, req.valid.body),
      );
      res.set('ETag', `"${master.version}"`).json(master);
    },
  );

  // ----- Thẻ ghi chú -----
  router.get(
    '/sessions/:sessionId/posts',
    guard,
    session,
    validate(schemas.listPostsQuery, 'query'),
    async (req, res) => {
      res.json(await spaces.listPosts(db, req.uid, req.valid.params.sessionId, req.valid.query));
    },
  );

  router.post(
    '/sessions/:sessionId/posts',
    guard,
    session,
    body(schemas.createPostSchema),
    async (req, res) => {
      const created = await tx((c) =>
        spaces.createPost(c, req.uid, req.valid.params.sessionId, req.valid.body),
      );
      res.status(201).json(created);
    },
  );

  router.patch('/posts/:postId', guard, post, body(schemas.updatePostSchema), async (req, res) => {
    res.json(await tx((c) => spaces.updatePost(c, req.uid, req.valid.params.postId, req.valid.body)));
  });

  router.delete('/posts/:postId', guard, post, async (req, res) => {
    await tx((c) => spaces.deletePost(c, req.uid, req.valid.params.postId));
    res.status(204).end();
  });

  router.post('/posts/:postId/vote', guard, post, body(schemas.voteSchema), async (req, res) => {
    res.json(await tx((c) => spaces.votePost(c, req.uid, req.valid.params.postId, req.valid.body.voted)));
  });

  router.get('/posts/:postId/comments', guard, post, page, async (req, res) => {
    res.json(await spaces.listComments(db, req.uid, req.valid.params.postId, req.valid.query));
  });

  router.post('/posts/:postId/comments', guard, post, body(schemas.commentSchema), async (req, res) => {
    const created = await tx((c) =>
      spaces.createComment(c, req.uid, req.valid.params.postId, req.valid.body),
    );
    res.status(201).json(created);
  });

  router.delete('/comments/:commentId', guard, comment, async (req, res) => {
    await tx((c) => spaces.deleteComment(c, req.uid, req.valid.params.commentId));
    res.status(204).end();
  });

  router.post('/posts/:postId/fork', guard, post, body(schemas.forkSchema), async (req, res) => {
    const note = await tx((c) => spaces.forkPost(c, req.uid, req.valid.params.postId, req.valid.body));
    res.status(201).location(`/api/v1/notes/${note.id}`).set('ETag', `"${note.version}"`).json(note);
  });

  // ----- Báo cáo vi phạm -----
  router.post('/reports', guard, body(schemas.reportSchema), async (req, res) => {
    const { report, created } = await tx((c) => spaces.createReport(c, req.uid, req.valid.body));
    res.status(created ? 201 : 200).json(report);
  });

  return router;
}

module.exports = { spacesRoutes };
