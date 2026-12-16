const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID, createHash } = require('node:crypto');
const { createPool, pingDb, withTransaction } = require('../../src/config/db');
const { runMigrations } = require('../../scripts/migrate');

const DB_URL = process.env.DATABASE_URL;

test('PostgreSQL schema, FTS tiếng Việt và ràng buộc toàn vẹn', { skip: !DB_URL }, async (t) => {
  await runMigrations(DB_URL);
  const pool = createPool(DB_URL);
  t.after(() => pool.end());

  const status = await pingDb(pool);
  assert.equal(status.ok, true);

  const uid = 'test_uid_' + randomUUID();
  const noteId = randomUUID();
  const hash = createHash('sha256').update('sample').digest('hex');

  try {
    await withTransaction(async (client) => {
      await client.query('INSERT INTO users (uid, email, display_name) VALUES ($1, $2, $3)', [
        uid,
        'sv@uit.edu.vn',
        'Sinh Vien Test',
      ]);

      const inserted = await client.query(
        `INSERT INTO notes (id, owner_uid, title, content, category, content_hash)
         VALUES ($1, $2, $3, $4, $5, $6)
         RETURNING version, server_seq`,
        [noteId, uid, 'Ôn tập Giải tích 2', 'Công thức Green $$\\iint_D (Q_x - P_y) dA$$', 'Toán', hash],
      );
      assert.equal(Number(inserted.rows[0].version), 1);
      assert.ok(Number(inserted.rows[0].server_seq) >= 1);

      // 1. Tìm kiếm tiếng Việt không dấu bằng tsvector + unaccent
      const fts = await client.query(
        `SELECT id FROM notes
         WHERE owner_uid = $1
           AND search_vector @@ plainto_tsquery('simple', public.immutable_unaccent($2))`,
        [uid, 'on tap giai tich'],
      );
      assert.equal(fts.rows.length, 1);
      assert.equal(fts.rows[0].id, noteId);

      // 2. Ràng buộc CHECK: không thể is_purged = TRUE khi is_deleted = FALSE
      await assert.rejects(
        () => client.query('UPDATE notes SET is_purged = TRUE WHERE id = $1', [noteId]),
        /chk_purge_implies_deleted/,
      );
    }, pool);
  } finally {
    await pool.query('DELETE FROM users WHERE uid = $1', [uid]);
  }
});
