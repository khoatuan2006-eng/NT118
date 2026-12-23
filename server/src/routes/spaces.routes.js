const express = require('express');
const limits = require('../config/limits');
const { requireUser, limitRequests } = require('../middleware/access');
const { validate, requireJson } = require('../middleware/validate');
const { withTransaction } = require('../config/db');
const { ApiError } = require('../errors');
const schemas = require('../schemas/spaces.schema');
const spaces = require('../services/spaces.service');

/**
 * API Phòng học / Phòng họp (Space -> Session -> Post -> Vote / Comment / Fork / Report):
 * - GET    /api/v1/spaces
 * - POST   /api/v1/spaces
 * - POST   /api/v1/spaces/join
 * - GET    /api/v1/spaces/:spaceId
 * - PATCH  /api/v1/spaces/:spaceId
 * - DELETE /api/v1/spaces/:spaceId/members/:userUid  (userUid = "me": tự rời)
 * - POST   /api/v1/spaces/:spaceId/sessions
 * - GET    /api/v1/sessions/:sessionId
 * - PATCH  /api/v1/sessions/:sessionId
 * - PATCH  /api/v1/sessions/:sessionId/master
 * - POST   /api/v1/sessions/:sessionId/fork-master
 * - POST   /api/v1/sessions/:sessionId/posts
 * - DELETE /api/v1/posts/:postId
 * - POST   /api/v1/posts/:postId/vote
 * - POST   /api/v1/posts/:postId/fork
 * - GET    /api/v1/posts/:postId/comments
 * - POST   /api/v1/posts/:postId/comments
 * - POST   /api/v1/reports
 */
function spacesRoutes({ db, tokens } = {}) {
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
  const json = [express.json({ limit: limits.rest.bodyLimit, inflate: false }), requireJson];
  const tx = (fn) => withTransaction(fn, db);

  const spaceId = validate(schemas.spaceParams, 'params');
  const memberParams = validate(schemas.memberParams, 'params');
  const sessionId = validate(schemas.sessionParams, 'params');
  const postId = validate(schemas.postParams, 'params');

  // ----- Phòng -----
  router.get('/spaces', guard, async (req, res) => {
    res.json(await spaces.listSpaces(db, req.uid));
  });

  router.post('/spaces', guard, json, validate(schemas.createSpaceBody), async (req, res) => {
    const space = await tx((c) => spaces.createSpace(c, req.uid, req.valid.body));
    res.status(201).location(`/api/v1/spaces/${space.id}`).json(space);
  });

  router.post('/spaces/preview-invite', guard, json, validate(schemas.joinSpaceBody), async (req, res) => {
    res.set('Cache-Control', 'no-store').json(await spaces.previewInvite(db, req.valid.body));
  });

  router.post('/spaces/join', guard, json, validate(schemas.joinSpaceBody), async (req, res) => {
    res.json(await tx((c) => spaces.joinSpace(c, req.uid, req.valid.body)));
  });

  router.get('/spaces/:spaceId', guard, spaceId, async (req, res) => {
    res.json(await spaces.getSpace(db, req.uid, req.valid.params.spaceId));
  });

  router.patch(
    '/spaces/:spaceId',
    guard,
    spaceId,
    json,
    validate(schemas.updateSpaceBody),
    async (req, res) => {
      res.json(await tx((c) => spaces.updateSpace(c, req.uid, req.valid.params.spaceId, req.valid.body)));
    },
  );

  router.delete('/spaces/:spaceId/members/:userUid', guard, memberParams, async (req, res) => {
    const { spaceId: id, userUid } = req.valid.params;
    await tx((c) => spaces.removeMember(c, req.uid, id, userUid === 'me' ? req.uid : userUid));
    res.status(204).end();
  });

  router.get('/space-folder-links', guard, async (req, res) => {
    res.json(await spaces.listSpaceFolderLinks(db, req.uid));
  });

  router.put(
    '/spaces/:spaceId/folder',
    guard,
    spaceId,
    json,
    validate(schemas.spaceFolderBody),
    async (req, res) => {
      res.json(
        await tx((c) => spaces.setSpaceFolderLink(c, req.uid, req.valid.params.spaceId, req.valid.body)),
      );
    },
  );

  // ----- Buổi học / Cuộc họp -----
  router.post(
    '/spaces/:spaceId/sessions',
    guard,
    spaceId,
    json,
    validate(schemas.createSessionBody),
    async (req, res) => {
      const session = await tx((c) =>
        spaces.createSession(c, req.uid, req.valid.params.spaceId, req.valid.body),
      );
      res.status(201).json(session);
    },
  );

  router.get('/sessions/:sessionId', guard, sessionId, async (req, res) => {
    res.json(await spaces.getSession(db, req.uid, req.valid.params.sessionId));
  });

  router.patch(
    '/sessions/:sessionId',
    guard,
    sessionId,
    json,
    validate(schemas.updateSessionBody),
    async (req, res) => {
      res.json(await tx((c) => spaces.updateSession(c, req.uid, req.valid.params.sessionId, req.valid.body)));
    },
  );

  router.patch(
    '/sessions/:sessionId/master',
    guard,
    sessionId,
    json,
    validate(schemas.updateMasterBody),
    async (req, res) => {
      res.json(
        await tx((c) => spaces.updateSessionMaster(c, req.uid, req.valid.params.sessionId, req.valid.body)),
      );
    },
  );

  router.post('/sessions/:sessionId/fork-master', guard, sessionId, async (req, res) => {
    res.status(201).json(await tx((c) => spaces.forkSessionMaster(c, req.uid, req.valid.params.sessionId)));
  });

  router.get('/notebook-links', guard, async (req, res) => {
    res.json(await spaces.noteRooms(db, req.uid));
  });

  router.get('/notebook-links/:noteId', guard, validate(schemas.noteParams, 'params'), async (req, res) => {
    res.json(await spaces.noteSessions(db, req.uid, req.valid.params.noteId));
  });

  router.put(
    '/sessions/:sessionId/notebook',
    guard,
    sessionId,
    json,
    validate(schemas.notebookBody),
    async (req, res) => {
      res.json(await tx((c) => spaces.setNotebook(c, req.uid, req.valid.params.sessionId, req.valid.body)));
    },
  );

  // ----- Thẻ ghi chú -----
  router.post(
    '/sessions/:sessionId/posts',
    guard,
    sessionId,
    json,
    validate(schemas.createPostBody),
    async (req, res) => {
      const post = await tx((c) => spaces.createPost(c, req.uid, req.valid.params.sessionId, req.valid.body));
      res.status(201).json(post);
    },
  );

  router.delete('/posts/:postId', guard, postId, async (req, res) => {
    await tx((c) => spaces.deletePost(c, req.uid, req.valid.params.postId));
    res.status(204).end();
  });

  router.post('/posts/:postId/vote', guard, postId, async (req, res) => {
    res.json(await tx((c) => spaces.toggleVote(c, req.uid, req.valid.params.postId)));
  });

  router.post('/posts/:postId/fork', guard, postId, async (req, res) => {
    res.status(201).json(await tx((c) => spaces.forkPost(c, req.uid, req.valid.params.postId)));
  });

  router.get('/posts/:postId/comments', guard, postId, async (req, res) => {
    res.json(await spaces.listComments(db, req.uid, req.valid.params.postId));
  });

  router.post(
    '/posts/:postId/comments',
    guard,
    postId,
    json,
    validate(schemas.createCommentBody),
    async (req, res) => {
      const comment = await tx((c) =>
        spaces.createComment(c, req.uid, req.valid.params.postId, req.valid.body),
      );
      res.status(201).json(comment);
    },
  );

  // ----- Báo cáo vi phạm -----
  router.post('/reports', guard, json, validate(schemas.createReportBody), async (req, res) => {
    res.status(201).json(await tx((c) => spaces.createReport(c, req.uid, req.valid.body)));
  });

  return router;
}

module.exports = { spacesRoutes };
