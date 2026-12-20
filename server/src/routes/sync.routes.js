const express = require('express');
const limits = require('../config/limits');
const { requireUser, limitRequests } = require('../middleware/access');
const { validate, requireJson, parseOrThrow } = require('../middleware/validate');
const { withTransaction } = require('../config/db');
const { ApiError } = require('../errors');
const { syncBodySchema, photoName, audioName } = require('../schemas/sync.schema');
const { syncChanges } = require('../services/sync.service');

/** POST /api/v1/sync, ảnh /api/v1/photos/:name và ghi âm /api/v1/audio/:name — mọi truy vấn đều lọc theo uid lấy từ token. */
function syncRoutes({ db, tokens } = {}) {
  const router = express.Router();
  const ready = (req, res, next) => {
    if (!db) return next(new ApiError(503, 'DB_UNAVAILABLE', 'Cơ sở dữ liệu chưa sẵn sàng.'));
    next();
  };
  const auth = requireUser(tokens?.verifyAccess);
  const guard = (cfg) => [
    limitRequests(cfg.perIp),
    ready,
    auth,
    limitRequests(cfg.perUidPerMinute, (req) => req.uid),
  ];

  router.post(
    '/sync',
    guard(limits.sync),
    express.json({ limit: limits.sync.bodyLimit, inflate: false }),
    requireJson,
    validate(syncBodySchema),
    async (req, res) => {
      res.json(await withTransaction((client) => syncChanges(client, req.uid, req.valid.body), db));
    },
  );

  router.put(
    '/photos/:name',
    guard(limits.photos),
    express.raw({ type: 'image/jpeg', limit: limits.photos.maxBytes, inflate: false }),
    async (req, res) => {
      const name = parseOrThrow(photoName, req.params.name);
      const jpeg = req.body;
      if (
        !Buffer.isBuffer(jpeg) ||
        jpeg.length < 5 ||
        jpeg.readUIntBE(0, 3) !== 0xffd8ff ||
        jpeg.readUInt16BE(jpeg.length - 2) !== 0xffd9
      ) {
        throw new ApiError(400, 'VALIDATION_ERROR', 'Ảnh phải là JPEG hợp lệ (Content-Type: image/jpeg).');
      }
      const saved = await db.query(
        `INSERT INTO photos (owner_uid, name, bytes, size_bytes) VALUES ($1, $2, $3, $4)
         ON CONFLICT DO NOTHING`,
        [req.uid, name, jpeg, jpeg.length],
      );
      res.status(saved.rowCount ? 201 : 200).json({ name, size: jpeg.length });
    },
  );

  // Ảnh của chính mình, hoặc ảnh nằm trong một ghi chú mình thấy được (được chia sẻ, hay người
  // được chia sẻ quyền sửa chèn vào ghi chú của mình). Chủ ảnh phải là chủ hoặc người nhận của ghi chú đó.
  // Phòng nhóm: thành viên xem được ảnh trong thẻ (của người viết thẻ) và trong Bản tổng hợp chuẩn
  // (của host phòng đó).
  router.get('/photos/:name', guard(limits.photos), async (req, res) => {
    const name = parseOrThrow(photoName, req.params.name);
    const found = await db.query(
      `SELECT p.bytes FROM photos p
        WHERE p.name = $2 AND (p.owner_uid = $1 OR EXISTS (
          SELECT 1 FROM notes n
           WHERE n.is_deleted = FALSE AND strpos(n.content, $2) > 0
             AND (n.owner_uid = $1 OR EXISTS (SELECT 1 FROM note_shares s
                    WHERE s.note_id = n.id AND s.user_uid = $1 AND s.revoked_at IS NULL))
             AND (p.owner_uid = n.owner_uid OR EXISTS (SELECT 1 FROM note_shares s
                    WHERE s.note_id = n.id AND s.user_uid = p.owner_uid AND s.revoked_at IS NULL)))
          OR EXISTS (
            SELECT 1 FROM session_sources sp
              JOIN space_sessions ss ON ss.id = sp.session_id
              JOIN space_members sm_me ON sm_me.space_id = ss.space_id AND sm_me.user_uid = $1
             WHERE sp.visibility IS DISTINCT FROM 'ai' AND sp.author_uid=p.owner_uid AND strpos(sp.content, $2) > 0)
          OR EXISTS (
            SELECT 1 FROM space_sessions ss
              JOIN space_members m ON m.space_id = ss.space_id AND m.user_uid = $1
              JOIN space_members h ON h.space_id = ss.space_id AND h.user_uid = p.owner_uid AND h.role = 'host'
             WHERE strpos(ss.master_markdown, $2) > 0))
        ORDER BY p.owner_uid = $1 DESC
        LIMIT 1`,
      [req.uid, name],
    );
    if (!found.rowCount) throw new ApiError(404, 'PHOTO_MISSING', 'Chưa có ảnh này trên máy chủ.');
    res
      .set('Cache-Control', 'private, max-age=31536000, immutable')
      .type('image/jpeg')
      .send(found.rows[0].bytes);
  });

  // Xóa ảnh khi người dùng gỡ khỏi ghi chú, để thu hồi dung lượng.
  router.delete('/photos/:name', guard(limits.photos), async (req, res) => {
    const name = parseOrThrow(photoName, req.params.name);
    const removed = await db.query('DELETE FROM photos WHERE owner_uid = $1 AND name = $2', [req.uid, name]);
    if (!removed.rowCount) throw new ApiError(404, 'PHOTO_MISSING', 'Chưa có ảnh này trên máy chủ.');
    res.status(204).end();
  });

  // Ghi âm: file MPEG-4 (.m4a), nhận diện qua hộp 'ftyp' ở byte 4..7.
  router.put(
    '/audio/:name',
    guard(limits.audio),
    express.raw({ type: 'audio/mp4', limit: limits.audio.maxBytes, inflate: false }),
    async (req, res) => {
      const name = parseOrThrow(audioName, req.params.name);
      const audio = req.body;
      if (!Buffer.isBuffer(audio) || audio.length < 12 || audio.toString('latin1', 4, 8) !== 'ftyp') {
        throw new ApiError(
          400,
          'VALIDATION_ERROR',
          'Ghi âm phải là file M4A hợp lệ (Content-Type: audio/mp4).',
        );
      }
      const saved = await db.query(
        `INSERT INTO audio_files (owner_uid, name, bytes, size_bytes) VALUES ($1, $2, $3, $4)
         ON CONFLICT DO NOTHING`,
        [req.uid, name, audio, audio.length],
      );
      res.status(saved.rowCount ? 201 : 200).json({ name, size: audio.length });
    },
  );

  // Bản ghi âm của chính mình, hoặc nằm trong ghi chú được chia sẻ, thẻ/bản chốt của phòng mình tham gia.
  router.get('/audio/:name', guard(limits.audio), async (req, res) => {
    const name = parseOrThrow(audioName, req.params.name);
    const found = await db.query(
      `SELECT a.bytes FROM audio_files a
        WHERE a.name = $2 AND (a.owner_uid = $1 OR EXISTS (
          SELECT 1 FROM notes n
           WHERE n.is_deleted = FALSE AND strpos(n.content, $2) > 0
             AND (n.owner_uid = $1 OR EXISTS (SELECT 1 FROM note_shares s
                    WHERE s.note_id = n.id AND s.user_uid = $1 AND s.revoked_at IS NULL))
             AND (a.owner_uid = n.owner_uid OR EXISTS (SELECT 1 FROM note_shares s
                    WHERE s.note_id = n.id AND s.user_uid = a.owner_uid AND s.revoked_at IS NULL)))
          OR EXISTS (
            SELECT 1 FROM session_sources sp
              JOIN space_sessions ss ON ss.id = sp.session_id
              JOIN space_members sm_me ON sm_me.space_id = ss.space_id AND sm_me.user_uid = $1
             WHERE sp.visibility IS DISTINCT FROM 'ai' AND sp.author_uid=a.owner_uid AND strpos(sp.content, $2) > 0))
        ORDER BY a.owner_uid = $1 DESC
        LIMIT 1`,
      [req.uid, name],
    );
    if (!found.rowCount) throw new ApiError(404, 'AUDIO_MISSING', 'Chưa có bản ghi âm này trên máy chủ.');
    res
      .set('Cache-Control', 'private, max-age=31536000, immutable')
      .type('audio/mp4')
      .send(found.rows[0].bytes);
  });

  router.delete('/audio/:name', guard(limits.audio), async (req, res) => {
    const name = parseOrThrow(audioName, req.params.name);
    const removed = await db.query('DELETE FROM audio_files WHERE owner_uid = $1 AND name = $2', [
      req.uid,
      name,
    ]);
    if (!removed.rowCount) throw new ApiError(404, 'AUDIO_MISSING', 'Chưa có bản ghi âm này trên máy chủ.');
    res.status(204).end();
  });

  return router;
}

module.exports = { syncRoutes };
