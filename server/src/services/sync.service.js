const { randomUUID } = require('node:crypto');
const { sha256 } = require('../auth/tokens');

/**
 * Đồng bộ hai chiều trong MỘT transaction (client truyền vào đã BEGIN):
 * 1) Khóa theo tài khoản để các lần ghi của cùng một người không chen nhau, nhờ vậy server_seq
 *    luôn tăng theo đúng thứ tự commit và máy chỉ cần nhớ một con số (cursor).
 * 2) Áp các thay đổi của máy: thư mục trước, ghi chú sau (ghi chú có thể trỏ vào thư mục mới).
 * 3) Trả về mọi bản ghi có server_seq > since (kể cả bản vừa ghi) để máy cập nhật version.
 *
 * Xung đột ghi chú (máy sửa từ bản cũ hơn bản trên server): KHÔNG ghi đè, giữ bản server và
 * lưu bản của máy thành ghi chú mới "(bản xung đột)". Thư mục thì bản ghi sau thắng.
 */
async function syncChanges(client, uid, { since, limit, changes }) {
  await client.query('SELECT pg_advisory_xact_lock(hashtext($1))', [uid]);
  const results = [];
  for (const change of changes.filter((c) => c.kind === 'folder')) {
    results.push(await applyFolder(client, uid, change));
  }
  for (const change of changes.filter((c) => c.kind === 'note')) {
    results.push(await applyNote(client, uid, change));
  }
  return { results, ...(await pull(client, uid, since, limit)), serverTime: Date.now() };
}

const contentHash = (title, content) => sha256(`${title}\u0000${content}`);
const ts = (ms) => (ms === null || ms === undefined ? null : new Date(ms));
const ok = (kind, id, row, extra = {}) => ({
  kind,
  id,
  status: 'applied',
  version: row ? Number(row.version) : 0,
  ...extra,
});

/** Chạy fn trong SAVEPOINT; trùng tên thư mục (23505) thì thử lại với "Tên (2)", "Tên (3)"... */
async function withUniqueName(client, name, fn) {
  for (let n = 1; ; n++) {
    const candidate = n === 1 ? name : `${name.slice(0, 112)} (${n})`;
    await client.query('SAVEPOINT folder_name');
    try {
      const result = await fn(candidate);
      await client.query('RELEASE SAVEPOINT folder_name');
      return result;
    } catch (err) {
      await client.query('ROLLBACK TO SAVEPOINT folder_name');
      if (err.code !== '23505' || n >= 20) throw err;
    }
  }
}

async function lockRow(client, table, id) {
  const res = await client.query(`SELECT * FROM ${table} WHERE id = $1 FOR UPDATE`, [id]);
  return res.rows[0] || null;
}

async function applyFolder(client, uid, { id, deleted, data }) {
  const row = await lockRow(client, 'folders', id);
  if (row && row.owner_uid !== uid) return { kind: 'folder', id, status: 'rejected', reason: 'ID_TAKEN' };

  if (!row) {
    if (deleted) return ok('folder', id, null); // tạo rồi xóa ngay trên máy: không cần lưu
    const saved = await withUniqueName(
      client,
      data.name,
      async (name) =>
        (
          await client.query(
            `INSERT INTO folders (id, owner_uid, name, color_hex, created_at, updated_at)
           VALUES ($1, $2, $3, $4, $5, $6) RETURNING version`,
            [id, uid, name, data.colorHex, ts(data.createdAt), ts(data.updatedAt)],
          )
        ).rows[0],
    );
    return ok('folder', id, saved);
  }

  const same = row.name === data.name && row.color_hex === data.colorHex && row.is_deleted === deleted;
  if (same) return ok('folder', id, row);

  const saved = await withUniqueName(
    client,
    data.name,
    async (name) =>
      (
        await client.query(
          `UPDATE folders SET name = $2, color_hex = $3, is_deleted = $4,
                deleted_at = CASE WHEN $4 THEN COALESCE(deleted_at, NOW()) END,
                updated_at = $5, version = version + 1, server_seq = nextval('sync_seq_global')
          WHERE id = $1 RETURNING version`,
          [id, name, data.colorHex, deleted, ts(data.updatedAt)],
        )
      ).rows[0],
  );
  if (deleted) {
    // Xóa thư mục: ghi chú bên trong chuyển về "không thư mục" để máy khác cũng thấy.
    await client.query(
      `UPDATE notes SET folder_id = NULL, version = version + 1, server_seq = nextval('sync_seq_global')
        WHERE owner_uid = $1 AND folder_id = $2`,
      [uid, id],
    );
  }
  return ok('folder', id, saved);
}

async function validFolder(client, uid, folderId) {
  if (!folderId) return null;
  const res = await client.query(
    'SELECT 1 FROM folders WHERE id = $1 AND owner_uid = $2 AND is_deleted = FALSE',
    [folderId, uid],
  );
  return res.rowCount ? folderId : null;
}

async function applyNote(client, uid, { id, baseVersion, deleted, purged, data }) {
  const row = await lockRow(client, 'notes', id);
  if (row && row.owner_uid !== uid) return { kind: 'note', id, status: 'rejected', reason: 'ID_TAKEN' };
  if (row?.is_purged) return { kind: 'note', id, status: 'gone', version: Number(row.version) };

  const folderId = await validFolder(client, uid, data.folderId);
  const hash = contentHash(data.title, data.content);
  const values = [
    data.title,
    data.content,
    hash,
    folderId,
    data.pinned,
    ts(data.reminderAt),
    deleted,
    ts(data.updatedAt),
  ];

  if (!row) {
    if (purged) return ok('note', id, null);
    const saved = await client.query(
      `INSERT INTO notes (id, owner_uid, title, content, content_hash, folder_id, is_pinned, reminder_at,
                          is_deleted, deleted_at, updated_at, created_at)
       VALUES ($9, $10, $1, $2, $3, $4, $5, $6, $7, CASE WHEN $7 THEN NOW() END, $8, $11)
       RETURNING version`,
      [...values, id, uid, ts(data.createdAt)],
    );
    return ok('note', id, saved.rows[0]);
  }

  if (purged) {
    const saved = await client.query(
      `UPDATE notes SET is_purged = TRUE, purged_at = NOW(), is_deleted = TRUE,
              deleted_at = COALESCE(deleted_at, NOW()), title = '', content = '', content_hash = $2,
              reminder_at = NULL, updated_at = NOW(), version = version + 1,
              server_seq = nextval('sync_seq_global')
        WHERE id = $1 RETURNING version`,
      [id, contentHash('', '')],
    );
    return ok('note', id, saved.rows[0]);
  }

  const same =
    row.content_hash === hash &&
    row.folder_id === folderId &&
    row.is_pinned === data.pinned &&
    row.is_deleted === deleted &&
    (row.reminder_at?.getTime() ?? null) === (data.reminderAt ?? null);
  if (same) return ok('note', id, row); // gửi lại lần nữa (mạng rớt) hoặc hai máy sửa giống nhau

  const update = async () =>
    (
      await client.query(
        `UPDATE notes SET title = $1, content = $2, content_hash = $3, folder_id = $4, is_pinned = $5,
                reminder_at = $6, is_deleted = $7,
                deleted_at = CASE WHEN $7 THEN COALESCE(deleted_at, NOW()) END,
                updated_at = $8, version = version + 1, server_seq = nextval('sync_seq_global')
          WHERE id = $9 RETURNING version`,
        [...values, id],
      )
    ).rows[0];

  // Không xung đột, hoặc server đã xóa còn máy vừa sửa (sửa thắng xóa).
  if (baseVersion === Number(row.version) || (row.is_deleted && !deleted)) {
    return ok('note', id, await update());
  }
  // Máy xóa một bản cũ trong khi máy khác đã sửa: giữ bản đã sửa, máy sẽ nhận lại qua "pulled".
  if (deleted) return { kind: 'note', id, status: 'kept', version: Number(row.version) };
  // Chỉ đổi ghim/thư mục/nhắc nhở mà nội dung trùng bản server: gộp luôn, không tạo bản sao.
  if (row.content_hash === hash) return ok('note', id, await update());

  const copyId = randomUUID();
  const title = `${data.title.trim() || 'Không tiêu đề'} (bản xung đột)`.slice(0, 500);
  await client.query(
    `INSERT INTO notes (id, owner_uid, title, content, content_hash, folder_id, is_pinned, reminder_at,
                        is_conflict_copy, conflict_of_id, created_at, updated_at)
     VALUES ($1, $2, $3, $4, $5, $6, FALSE, $7, TRUE, $8, $9, $9)`,
    [
      copyId,
      uid,
      title,
      data.content,
      contentHash(title, data.content),
      folderId,
      ts(data.reminderAt),
      id,
      ts(data.updatedAt),
    ],
  );
  return { kind: 'note', id, status: 'conflict', version: Number(row.version), copyId };
}

const ms = (date) => (date ? date.getTime() : null);
const noteOut = (r) => ({
  kind: 'note',
  id: r.id,
  folderId: r.folder_id,
  title: r.title,
  content: r.content,
  pinned: r.is_pinned,
  reminderAt: ms(r.reminder_at),
  createdAt: ms(r.created_at),
  updatedAt: ms(r.updated_at),
  deleted: r.is_deleted,
  purged: r.is_purged,
  conflictOf: r.conflict_of_id,
  version: Number(r.version),
  serverSeq: Number(r.server_seq),
});
const folderOut = (r) => ({
  kind: 'folder',
  id: r.id,
  name: r.name,
  colorHex: r.color_hex,
  createdAt: ms(r.created_at),
  updatedAt: ms(r.updated_at),
  deleted: r.is_deleted,
  version: Number(r.version),
  serverSeq: Number(r.server_seq),
});

/** Lấy tối đa `limit` bản ghi (thư mục + ghi chú) có server_seq > since, theo thứ tự server_seq. */
async function pull(client, uid, since, limit) {
  const args = [uid, since, limit + 1];
  const [notes, folders] = await Promise.all([
    client.query(
      `SELECT id, folder_id, title, content, is_pinned, reminder_at, created_at, updated_at, is_deleted,
              is_purged, conflict_of_id, version, server_seq
         FROM notes WHERE owner_uid = $1 AND server_seq > $2 ORDER BY server_seq LIMIT $3`,
      args,
    ),
    client.query(
      `SELECT id, name, color_hex, created_at, updated_at, is_deleted, version, server_seq
         FROM folders WHERE owner_uid = $1 AND server_seq > $2 ORDER BY server_seq LIMIT $3`,
      args,
    ),
  ]);
  const all = [...folders.rows.map(folderOut), ...notes.rows.map(noteOut)].sort(
    (a, b) => a.serverSeq - b.serverSeq,
  );
  const pulled = all.slice(0, limit);
  return {
    pulled,
    cursor: pulled.length ? pulled[pulled.length - 1].serverSeq : since,
    hasMore: all.length > limit,
  };
}

module.exports = { syncChanges, contentHash };
