const { withTransaction } = require('../../config/db');
const { purgeExpiredTrash, TRASH_DAYS } = require('../notes.service');
const { ms } = require('../paging');
const { PHOTO_PATTERN, num, audit } = require('./common');

// ======================= 4. Dung lượng & dọn dẹp =======================

async function storageSummary(db) {
  const [dbSize, tables, photos, topUsers, notes] = await Promise.all([
    db.query('SELECT pg_database_size(current_database())::bigint AS bytes'),
    db.query(
      `SELECT c.relname AS name, pg_total_relation_size(c.oid)::bigint AS bytes, c.reltuples::bigint AS approx_rows
         FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public' AND c.relkind = 'r'
        ORDER BY pg_total_relation_size(c.oid) DESC LIMIT 20`,
    ),
    db.query(
      `SELECT COUNT(*)::int AS count, COALESCE(SUM(size_bytes), 0)::bigint AS bytes,
              COALESCE(MAX(size_bytes), 0)::int AS max_bytes, COALESCE(AVG(size_bytes), 0)::int AS avg_bytes
         FROM photos`,
    ),
    db.query(
      `SELECT p.owner_uid, u.email, u.display_name, COUNT(*)::int AS photos, SUM(p.size_bytes)::bigint AS bytes
         FROM photos p LEFT JOIN users u ON u.uid = p.owner_uid
        GROUP BY p.owner_uid, u.email, u.display_name ORDER BY bytes DESC LIMIT 10`,
    ),
    db.query(
      `SELECT COUNT(*) FILTER (WHERE is_deleted = FALSE)::int AS active,
              COUNT(*) FILTER (WHERE is_deleted AND NOT is_purged)::int AS trashed,
              COUNT(*) FILTER (WHERE is_deleted AND NOT is_purged
                                 AND deleted_at < NOW() - make_interval(days => $1))::int AS expired_trash,
              COUNT(*) FILTER (WHERE is_purged)::int AS tombstones
         FROM notes`,
      [TRASH_DAYS],
    ),
  ]);
  const p = photos.rows[0];
  const nt = notes.rows[0];
  return {
    databaseBytes: num(dbSize.rows[0].bytes),
    tables: tables.rows.map((t) => ({
      name: t.name,
      bytes: num(t.bytes),
      approxRows: Math.max(0, num(t.approx_rows)),
    })),
    photos: { count: p.count, bytes: num(p.bytes), maxBytes: p.max_bytes, avgBytes: p.avg_bytes },
    topUsers: topUsers.rows.map((u) => ({
      uid: u.owner_uid,
      email: u.email,
      displayName: u.display_name,
      photos: u.photos,
      bytes: num(u.bytes),
    })),
    notes: {
      active: nt.active,
      trashed: nt.trashed,
      expiredTrash: nt.expired_trash,
      tombstones: nt.tombstones,
      trashDays: TRASH_DAYS,
    },
  };
}

/**
 * Ảnh mồ côi: không còn ghi chú (chưa xóa vĩnh viễn), thẻ (chưa gỡ) hay Bản tổng hợp chuẩn nào nhắc tới,
 * và đã tải lên quá olderThanDays ngày (chừa thời gian cho máy offline đồng bộ ghi chú lên sau ảnh).
 * dryRun = true chỉ đếm và trả vài ví dụ, không xóa.
 */
async function cleanupOrphanPhotos(db, adminUid, { dryRun, olderThanDays }) {
  const orphans = `
    WITH refs AS (
      SELECT m[1] AS name FROM notes n, regexp_matches(n.content, $2, 'g') AS m WHERE n.is_purged = FALSE
      UNION SELECT m[1] FROM space_posts p, regexp_matches(p.content, $2, 'g') AS m WHERE p.is_deleted = FALSE
      UNION SELECT m[1] FROM space_sessions s, regexp_matches(s.master_markdown, $2, 'g') AS m
    ),
    orphans AS (
      SELECT ph.owner_uid, ph.name, ph.size_bytes, ph.created_at FROM photos ph
       WHERE ph.created_at < NOW() - make_interval(days => $1)
         AND NOT EXISTS (SELECT 1 FROM refs WHERE refs.name = ph.name)
    )`;
  const args = [olderThanDays, PHOTO_PATTERN];
  if (dryRun) {
    const [total, sample] = await Promise.all([
      db.query(
        `${orphans} SELECT COUNT(*)::int AS photos, COALESCE(SUM(size_bytes), 0)::bigint AS bytes FROM orphans`,
        args,
      ),
      db.query(
        `${orphans} SELECT o.owner_uid, u.email, o.name, o.size_bytes, o.created_at
           FROM orphans o LEFT JOIN users u ON u.uid = o.owner_uid ORDER BY o.size_bytes DESC LIMIT 20`,
        args,
      ),
    ]);
    return {
      dryRun: true,
      olderThanDays,
      photos: total.rows[0].photos,
      bytes: num(total.rows[0].bytes),
      sample: sample.rows.map((s) => ({
        ownerUid: s.owner_uid,
        ownerEmail: s.email,
        name: s.name,
        bytes: s.size_bytes,
        createdAt: ms(s.created_at),
      })),
    };
  }
  return withTransaction(async (client) => {
    const res = await client.query(
      `${orphans},
       deleted AS (DELETE FROM photos ph USING orphans o
                    WHERE ph.owner_uid = o.owner_uid AND ph.name = o.name RETURNING ph.size_bytes)
       SELECT COUNT(*)::int AS photos, COALESCE(SUM(size_bytes), 0)::bigint AS bytes FROM deleted`,
      args,
    );
    const result = {
      dryRun: false,
      olderThanDays,
      photos: res.rows[0].photos,
      bytes: num(res.rows[0].bytes),
    };
    await audit(client, adminUid, 'storage.cleanup_orphan_photos', 'storage', null, result);
    return result;
  }, db);
}

async function purgeTrash(db, adminUid) {
  const purged = await purgeExpiredTrash(db, withTransaction);
  await audit(db, adminUid, 'storage.purge_expired_trash', 'storage', null, {
    purged,
    trashDays: TRASH_DAYS,
  });
  return { purged, trashDays: TRASH_DAYS };
}

module.exports = {
  storageSummary,
  cleanupOrphanPhotos,
  purgeTrash,
};
