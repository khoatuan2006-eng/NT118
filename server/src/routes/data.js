const express = require('express');
const { z } = require('zod');
const { requireUser, limitRequests } = require('../middleware/access');
const { ApiError } = require('../middleware/errors');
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
} = require('../services/notes');

const profile = z.strictObject({ name: z.string().trim().min(1).max(100) });
const imageName = z.string().regex(/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.jpg$/);
const invalid = () => new ApiError(400, 'INVALID_INPUT', 'Dữ liệu không hợp lệ.');
const unavailable = () =>
  new ApiError(
    503,
    'DATA_UNAVAILABLE',
    'Máy chủ chưa kết nối được Firestore. Hãy kiểm tra cấu hình Firebase Admin.',
  );

function parse(schema, data) {
  const result = schema.safeParse(data);
  if (!result.success) throw invalid();
  return result.data;
}

function dataRoutes({ verify, db, ready, dataPerMinute = 240 } = {}) {
  const routes = express.Router();
  const guard = [
    limitRequests(480),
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
  const json = express.json({ limit: '2mb', inflate: false });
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
    const { name } = parse(profile, req.body);
    await req.account.set({ name }, { merge: true });
    res.json(user(req, name));
  });

  routes.get('/notes', guard, async (req, res) => {
    res.json(await listNotes(req.notes, parse(pageSchema, req.query)));
  });
  routes.get('/notes/:id', guard, async (req, res) => {
    const note = fromDoc(await req.notes.doc(parse(id, req.params.id)).get());
    if (!note) throw new ApiError(404, 'NOT_FOUND', 'Không tìm thấy ghi chú.');
    res.json({ note, baseHash: fingerprint(note) });
  });
  routes.post('/sync', guard, json, async (req, res) => {
    const change = parse(syncSchema, req.body);
    res.json(await changeNote(req.notes, change.note.id, { operation: 'sync', ...change }));
  });
  routes.post('/notes', guard, json, async (req, res) => {
    const note = parse(noteSchema, req.body);
    await changeNote(req.notes, note.id, { operation: 'create', note });
    res.status(201).json({ note, baseHash: fingerprint(note) });
  });
  function mutate(operation) {
    return async (req, res) => {
      const noteId = parse(id, req.params.id);
      const baseHash = parse(hash, req.get('If-Match')?.replace(/^"([a-f0-9]{64})"$/, '$1'));
      const update = operation === 'update' ? { ...parse(fields, req.body), id: noteId } : null;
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
    express.raw({ type: 'image/jpeg', limit: 819200, inflate: false }),
    async (req, res) => {
      const name = parse(imageName, req.get('X-Image-Name'));
      const jpeg = req.body;
      if (
        !Buffer.isBuffer(jpeg) ||
        jpeg.length < 5 ||
        jpeg.readUIntBE(0, 3) !== 0xffd8ff ||
        jpeg.readUInt16BE(jpeg.length - 2) !== 0xffd9
      )
        throw invalid();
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
    const doc = await req.account.collection('photos').doc(parse(imageName, req.params.name)).get();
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
