// TẠM THỜI: Firestore cho /api/* cũ. Xóa ở Chặng 5.
const express = require('express');
const limits = require('../config/limits');
const { parseOrThrow } = require('../middleware/validate');
const { z } = require('zod');
const { requireUser, limitRequests } = require('../middleware/access');
const { ApiError } = require('../errors');
const {
  id,
  hash,
  fields,
  noteSchema,
  syncSchema,
  pageSchema,
  fingerprint,
  fromDoc,
  listNotes,
  changeNote,
} = require('../services/legacyNotes.service');

const profile = z.strictObject({ name: z.string().trim().min(1).max(100) });
const imageName = z.string().regex(/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.jpg$/);
const unavailable = () =>
  new ApiError(
    503,
    'DATA_UNAVAILABLE',
    'Máy chủ chưa kết nối được Firestore. Hãy kiểm tra cấu hình Firebase Admin.',
  );

function dataRoutes({ verify, db, ready, dataPerMinute = limits.legacyData.perUidPerMinute } = {}) {
  const routes = express.Router();
  const guard = [
    limitRequests(limits.legacyData.perIp),
    (req, res, next) => {
      if (!db || !verify) throw unavailable();
      next();
    },
    requireUser(verify),
    limitRequests(dataPerMinute, (req) => req.uid),
    async (req, res, next) => {
      // All data paths originate here. Never take a user ID or document path from the client.
      await ready?.();
      req.account = db.collection('users').doc(req.uid);
      req.notes = req.account.collection('notes');
      next();
    },
  ];
  const json = express.json({ limit: limits.legacyData.bodyLimit, inflate: false });
  function user(req, name) {
    const { email, picture } = req.identity;
    return {
      uid: req.uid,
      name: name ?? req.identity.name ?? null,
      email: email ?? null,
      photoUrl: picture ?? null,
    };
  }
  routes.get('/users/me', guard, async (req, res) => {
    const doc = await req.account.get();
    res.json(user(req, doc.get('name')));
  });
  routes.put('/users/me', guard, json, async (req, res) => {
    const { name } = parseOrThrow(profile, req.body);
    await req.account.set({ name }, { merge: true });
    res.json(user(req, name));
  });

  routes.get('/notes', guard, async (req, res) => {
    res.json(await listNotes(req.notes, parseOrThrow(pageSchema, req.query)));
  });
  routes.get('/notes/:id', guard, async (req, res) => {
    const note = fromDoc(await req.notes.doc(parseOrThrow(id, req.params.id)).get());
    if (!note) throw new ApiError(404, 'NOT_FOUND', 'Không tìm thấy ghi chú.');
    res.json({ note, baseHash: fingerprint(note) });
  });
  routes.post('/sync', guard, json, async (req, res) => {
    const change = parseOrThrow(syncSchema, req.body);
    res.json(await changeNote(req.notes, change.note.id, { operation: 'sync', ...change }));
  });
  routes.post('/notes', guard, json, async (req, res) => {
    const note = parseOrThrow(noteSchema, req.body);
    await changeNote(req.notes, note.id, { operation: 'create', note });
    res.status(201).json({ note, baseHash: fingerprint(note) });
  });
  function mutate(operation) {
    return async (req, res) => {
      const noteId = parseOrThrow(id, req.params.id);
      const baseHash = parseOrThrow(hash, req.get('If-Match')?.replace(/^"([a-f0-9]{64})"$/, '$1'));
      const update = operation === 'update' ? { ...parseOrThrow(fields, req.body), id: noteId } : null;
      const { note } = await changeNote(req.notes, noteId, { operation, baseHash, note: update });
      res.json({ note, baseHash: fingerprint(note) });
    };
  }
  routes.put('/notes/:id', guard, json, mutate('update'));
  routes.delete('/notes/:id', guard, mutate('delete'));
  routes.post('/notes/:id/restore', guard, mutate('restore'));

  routes.post(
    '/images',
    guard,
    express.raw({ type: 'image/jpeg', limit: limits.legacyData.imageBytes, inflate: false }),
    async (req, res) => {
      const name = parseOrThrow(imageName, req.get('X-Image-Name'));
      const jpeg = req.body;
      if (
        !Buffer.isBuffer(jpeg) ||
        jpeg.length < 5 ||
        jpeg.readUIntBE(0, 3) !== 0xffd8ff ||
        jpeg.readUInt16BE(jpeg.length - 2) !== 0xffd9
      )
        throw new ApiError(400, 'VALIDATION_ERROR', 'Ảnh phải là JPEG hợp lệ.');
      try {
        await req.account.collection('photos').doc(name).create({ jpeg });
      } catch (err) {
        if (err.code === 6) throw new ApiError(409, 'IMAGE_EXISTS', 'Ảnh đã tồn tại.');
        throw err;
      }
      res.status(201).json({ name });
    },
  );
  routes.get('/images/:name', guard, async (req, res) => {
    const doc = await req.account.collection('photos').doc(parseOrThrow(imageName, req.params.name)).get();
    if (!doc.exists) throw new ApiError(404, 'IMAGE_MISSING', 'Chưa có ảnh.');
    res.type('image/jpeg').send(doc.get('jpeg'));
  });

  routes.use((err, req, res, next) => {
    if (err instanceof ApiError || err.type) return next(err);
    if (err.code === 8) return next(new ApiError(429, 'DATA_QUOTA', 'Đã đạt hạn mức Firestore.'));
    console.error('Data API', req.id, err.name, err.code);
    next(unavailable());
  });
  return routes;
}

module.exports = { dataRoutes };
