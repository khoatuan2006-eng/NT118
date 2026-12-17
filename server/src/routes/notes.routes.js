const express = require('express');
const limits = require('../config/limits');
const { requireUser, limitRequests } = require('../middleware/access');
const { validate, requireJson } = require('../middleware/validate');
const { withTransaction } = require('../config/db');
const { ApiError } = require('../errors');
const schemas = require('../schemas/rest.schema');
const notes = require('../services/notes.service');

/**
 * API REST cho thư mục, ghi chú, thùng rác: /api/v1/folders, /api/v1/notes, /api/v1/trash/notes.
 * App Android vẫn đọc/ghi Room và đồng bộ qua /sync; các API này cho Postman, web hoặc công cụ khác.
 * Thay đổi qua REST cũng tăng server_seq nên điện thoại nhận được ở lần /sync kế tiếp.
 *
 * Phiên bản: ETag "<version>". PATCH bắt buộc If-Match; DELETE nhận If-Match nếu có.
 */
function notesRoutes({ db, tokens } = {}) {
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

  const etag = (version) => `"${version}"`;
  const sendWithTag = (res, status, body) => res.status(status).set('ETag', etag(body.version)).json(body);

  /** Đọc If-Match: "<version>". required=true thì thiếu header trả 428. */
  function ifMatch(req, required) {
    const header = req.get('if-match');
    if (!header) {
      if (required) {
        throw new ApiError(428, 'PRECONDITION_REQUIRED', 'Cần header If-Match: "<version>" lấy từ ETag.');
      }
      return null;
    }
    const match = /^(?:W\/)?"?(\d{1,15})"?$/.exec(header.trim());
    if (!match) throw new ApiError(400, 'VALIDATION_ERROR', 'If-Match phải có dạng "<version>".');
    return Number(match[1]);
  }

  const folderId = validate(schemas.folderParams, 'params');
  const noteId = validate(schemas.noteParams, 'params');

  // ----- Thư mục -----
  router.get('/folders', guard, async (req, res) => {
    res.json(await notes.listFolders(db, req.uid));
  });

  router.post('/folders', guard, json, validate(schemas.createFolderSchema), async (req, res) => {
    const { folder, created } = await tx((c) => notes.createFolder(c, req.uid, req.valid.body));
    res.location(`/api/v1/folders/${folder.id}`);
    sendWithTag(res, created ? 201 : 200, folder);
  });

  router.patch(
    '/folders/:folderId',
    guard,
    folderId,
    json,
    validate(schemas.updateFolderSchema),
    async (req, res) => {
      const expected = ifMatch(req, true);
      const folder = await tx((c) =>
        notes.updateFolder(c, req.uid, req.valid.params.folderId, expected, req.valid.body),
      );
      sendWithTag(res, 200, folder);
    },
  );

  router.delete(
    '/folders/:folderId',
    guard,
    folderId,
    validate(schemas.deleteFolderQuery, 'query'),
    async (req, res) => {
      const expected = ifMatch(req, false);
      res.json(
        await tx((c) =>
          notes.deleteFolder(c, req.uid, req.valid.params.folderId, expected, req.valid.query.notePolicy),
        ),
      );
    },
  );

  // ----- Ghi chú -----
  router.get('/notes', guard, validate(schemas.listNotesQuery, 'query'), async (req, res) => {
    res.json(await notes.listNotes(db, req.uid, req.valid.query));
  });

  router.post('/notes', guard, json, validate(schemas.createNoteSchema), async (req, res) => {
    const { note, created } = await tx((c) => notes.createNote(c, req.uid, req.valid.body));
    res.location(`/api/v1/notes/${note.id}`);
    sendWithTag(res, created ? 201 : 200, note);
  });

  router.get('/notes/:noteId', guard, noteId, async (req, res) => {
    const note = await notes.getNote(db, req.uid, req.valid.params.noteId);
    const tag = etag(note.version);
    // Không dùng Cache-Control no-store chung ở đây: cho phép hỏi lại bằng If-None-Match.
    res.set({ ETag: tag, 'Cache-Control': 'private, no-cache' });
    const seen = (req.get('if-none-match') || '').split(',').map((s) => s.trim().replace(/^W\//, ''));
    if (seen.includes(tag)) return res.status(304).end();
    res.json(note);
  });

  router.patch(
    '/notes/:noteId',
    guard,
    noteId,
    json,
    validate(schemas.updateNoteSchema),
    async (req, res) => {
      const expected = ifMatch(req, true);
      const note = await tx((c) =>
        notes.updateNote(c, req.uid, req.valid.params.noteId, expected, req.valid.body),
      );
      sendWithTag(res, 200, note);
    },
  );

  router.delete('/notes/:noteId', guard, noteId, async (req, res) => {
    const expected = ifMatch(req, false);
    const note = await tx((c) => notes.trashNote(c, req.uid, req.valid.params.noteId, expected));
    sendWithTag(res, 200, note);
  });

  // ----- Thùng rác -----
  router.get('/trash/notes', guard, validate(schemas.trashQuery, 'query'), async (req, res) => {
    res.json(await notes.listTrash(db, req.uid, req.valid.query));
  });

  router.post('/trash/notes/:noteId/restore', guard, noteId, async (req, res) => {
    const note = await tx((c) => notes.restoreNote(c, req.uid, req.valid.params.noteId));
    sendWithTag(res, 200, note);
  });

  router.delete('/trash/notes/:noteId', guard, noteId, async (req, res) => {
    await tx((c) => notes.purgeNote(c, req.uid, req.valid.params.noteId));
    res.status(204).end();
  });

  router.delete('/trash/notes', guard, async (req, res) => {
    res.json(await tx((c) => notes.emptyTrash(c, req.uid)));
  });

  return router;
}

module.exports = { notesRoutes };
