const { randomUUID } = require('node:crypto');
const { ApiError } = require('../errors');
const { contentHash } = require('./sync.service');

/**
 * Thao tác REST trên thư mục, ghi chú, thùng rác.
 *
 * Mọi hàm ghi nhận `client` đang ở trong transaction và gọi lockUser trước: cùng khóa với /sync,
 * nên server_seq vẫn tăng đúng thứ tự commit và điện thoại nhận được thay đổi REST qua /sync.
 * Mỗi lần ghi tăng `version` (ETag) và cấp `server_seq` mới.
 */

const TRASH_DAYS = 30;
const DAY_MS = 86_400_000;

const lockUser = (client, uid) => client.query('SELECT pg_advisory_xact_lock(hashtext($1))', [uid]);
const ms = (date) => (date ? date.getTime() : null);
const ts = (value) => (value === null || value === undefined ? null : new Date(value));
const bump = `version = version + 1, server_seq = nextval('sync_seq_global')`;
const PURGE_SET = `is_purged = TRUE, purged_at = NOW(), is_deleted = TRUE,
  deleted_at = COALESCE(deleted_at, NOW()), title = '', content = '', content_hash = '${contentHash('', '')}',
  reminder_at = NULL, updated_at = NOW(), ${bump}`;

const notFound = (what) =>
  what === 'folder'
    ? new ApiError(404, 'FOLDER_NOT_FOUND', 'Không tìm thấy thư mục.')
    : new ApiError(404, 'NOTE_NOT_FOUND', 'Không tìm thấy ghi chú.');

// ---------- Định dạng trả về ----------

function folderOut(r) {
  return {
    id: r.id,
    parentId: r.parent_id,
    name: r.name,
    colorHex: r.color_hex,
    ...(r.note_count !== undefined && { noteCount: r.note_count }),
    createdAt: ms(r.created_at),
    updatedAt: ms(r.updated_at),
    version: Number(r.version),
  };
}

function noteOut(r, { full = true } = {}) {
  const deletedAt = ms(r.deleted_at);
  return {
    id: r.id,
    folderId: r.folder_id,
    title: r.title,
    ...(full ? { content: r.content } : { excerpt: r.excerpt }),
    pinned: r.is_pinned,
    reminderAt: ms(r.reminder_at),
    createdAt: ms(r.created_at),
    updatedAt: ms(r.updated_at),
    deleted: r.is_deleted,
    ...(r.is_deleted && { deletedAt, autoPurgeAt: deletedAt + TRASH_DAYS * DAY_MS }),
    conflictOf: r.conflict_of_id,
    version: Number(r.version),
  };
}

// ---------- Tiện ích chung ----------

async function lockRow(client, table, uid, id) {
  const res = await client.query(`SELECT * FROM ${table} WHERE id = $1 FOR UPDATE`, [id]);
  const row = res.rows[0];
  return row && row.owner_uid === uid ? row : null;
}

function checkVersion(row, expected, current) {
  if (expected !== null && expected !== undefined && expected !== Number(row.version)) {
    throw new ApiError(409, 'VERSION_CONFLICT', 'Dữ liệu đã bị sửa ở nơi khác. Hãy tải lại.', {
      current,
    });
  }
}

async function activeFolder(client, uid, folderId) {
  if (!folderId) return null;
  const res = await client.query(
    'SELECT 1 FROM folders WHERE id = $1 AND owner_uid = $2 AND is_deleted = FALSE',
    [folderId, uid],
  );
  if (!res.rowCount) throw notFound('folder');
  return folderId;
}

/** Id do client gửi đã có: cùng chủ và giống hệt thì coi như gửi lại (trả bản cũ), khác thì 409. */
function existingId(row, uid, same) {
  if (row.owner_uid !== uid) throw new ApiError(409, 'ID_TAKEN', 'Id này đã được dùng.');
  if (!same) throw new ApiError(409, 'ALREADY_EXISTS', 'Đã có dữ liệu khác với id này.');
}

function nameTaken(err) {
  if (err.code === '23505' && err.constraint === 'uq_folders_owner_name') {
    throw new ApiError(409, 'FOLDER_NAME_TAKEN', 'Đã có thư mục cùng tên.');
  }
  throw err;
}

/** Cursor mờ: base64url của { s: kiểu sắp xếp, k: khóa của dòng cuối }. */
const encodeCursor = (s, k) => Buffer.from(JSON.stringify({ s, k })).toString('base64url');
function decodeCursor(cursor, sort, size) {
  if (!cursor) return null;
  try {
    const value = JSON.parse(Buffer.from(cursor, 'base64url').toString('utf8'));
    if (value.s === sort && Array.isArray(value.k) && value.k.length === size) return value.k;
  } catch {
    /* rơi xuống lỗi bên dưới */
  }
  throw new ApiError(400, 'INVALID_CURSOR', 'Cursor không hợp lệ.');
}

function page(rows, limit, sort, keyOf) {
  const items = rows.slice(0, limit);
  const hasMore = rows.length > limit;
  return {
    items,
    hasMore,
    nextCursor: hasMore ? encodeCursor(sort, keyOf(items[items.length - 1])) : null,
  };
}

// ---------- Thư mục ----------

async function listFolders(db, uid) {
  const res = await db.query(
    `SELECT f.*, (SELECT COUNT(*)::int FROM notes n
                   WHERE n.owner_uid = f.owner_uid AND n.folder_id = f.id AND n.is_deleted = FALSE) AS note_count
       FROM folders f WHERE f.owner_uid = $1 AND f.is_deleted = FALSE ORDER BY lower(f.name)`,
    [uid],
  );
  const loose = await db.query(
    'SELECT COUNT(*)::int AS n FROM notes WHERE owner_uid = $1 AND folder_id IS NULL AND is_deleted = FALSE',
    [uid],
  );
  const byId = new Map(res.rows.map((r) => [r.id, { ...folderOut(r), children: [] }]));
  const roots = [];
  for (const folder of byId.values()) {
    const parent = folder.parentId && byId.get(folder.parentId);
    (parent ? parent.children : roots).push(folder);
  }
  return { folders: roots, uncategorizedCount: loose.rows[0].n };
}

async function createFolder(client, uid, body) {
  await lockUser(client, uid);
  const id = body.id ?? randomUUID();
  if (body.id) {
    const res = await client.query('SELECT * FROM folders WHERE id = $1 FOR UPDATE', [id]);
    const row = res.rows[0];
    if (row) {
      existingId(
        row,
        uid,
        !row.is_deleted &&
          row.name === body.name &&
          row.color_hex === body.colorHex &&
          row.parent_id === body.parentId,
      );
      return { folder: folderOut(row), created: false };
    }
  }
  await activeFolder(client, uid, body.parentId);
  const res = await client
    .query(
      `INSERT INTO folders (id, owner_uid, parent_id, name, color_hex) VALUES ($1, $2, $3, $4, $5) RETURNING *`,
      [id, uid, body.parentId, body.name, body.colorHex],
    )
    .catch(nameTaken);
  return { folder: folderOut(res.rows[0]), created: true };
}

async function updateFolder(client, uid, id, expected, patch) {
  await lockUser(client, uid);
  const row = await lockRow(client, 'folders', uid, id);
  if (!row || row.is_deleted) throw notFound('folder');
  checkVersion(row, expected, folderOut(row));

  const parentId = 'parentId' in patch ? patch.parentId : row.parent_id;
  if (parentId && parentId !== row.parent_id) {
    if (parentId === id) throw new ApiError(422, 'FOLDER_CYCLE', 'Không thể chuyển thư mục vào chính nó.');
    await activeFolder(client, uid, parentId);
    const loop = await client.query(
      `WITH RECURSIVE up AS (
         SELECT id, parent_id FROM folders WHERE id = $1
         UNION ALL SELECT f.id, f.parent_id FROM folders f JOIN up ON f.id = up.parent_id
       ) SELECT 1 FROM up WHERE id = $2 LIMIT 1`,
      [parentId, id],
    );
    if (loop.rowCount) {
      throw new ApiError(422, 'FOLDER_CYCLE', 'Không thể chuyển thư mục vào thư mục con của nó.');
    }
  }
  const name = patch.name ?? row.name;
  const colorHex = 'colorHex' in patch ? patch.colorHex : row.color_hex;
  if (name === row.name && colorHex === row.color_hex && parentId === row.parent_id) return folderOut(row);

  const res = await client
    .query(
      `UPDATE folders SET name = $2, color_hex = $3, parent_id = $4, updated_at = NOW(), ${bump}
        WHERE id = $1 RETURNING *`,
      [id, name, colorHex, parentId],
    )
    .catch(nameTaken);
  return folderOut(res.rows[0]);
}

/** Xóa thư mục. Ghi chú bên trong không mất: về "Chưa phân loại" hoặc vào Thùng rác. Thư mục con lên một cấp. */
async function deleteFolder(client, uid, id, expected, notePolicy) {
  await lockUser(client, uid);
  const row = await lockRow(client, 'folders', uid, id);
  if (!row || row.is_deleted) throw notFound('folder');
  checkVersion(row, expected, folderOut(row));

  await client.query(
    `UPDATE folders SET is_deleted = TRUE, deleted_at = NOW(), updated_at = NOW(), ${bump} WHERE id = $1`,
    [id],
  );
  const children = await client.query(
    `UPDATE folders SET parent_id = $3, updated_at = NOW(), ${bump}
      WHERE owner_uid = $1 AND parent_id = $2 AND is_deleted = FALSE`,
    [uid, id, row.parent_id],
  );
  const trash = notePolicy === 'trash';
  const notes = await client.query(
    `UPDATE notes SET folder_id = NULL, ${bump}
            ${trash ? ', is_deleted = TRUE, deleted_at = NOW(), reminder_at = NULL' : ''}
      WHERE owner_uid = $1 AND folder_id = $2 AND is_deleted = FALSE`,
    [uid, id],
  );
  return { id, notePolicy, notes: notes.rowCount, movedFolders: children.rowCount };
}

// ---------- Ghi chú ----------

const SORTS = {
  updated: { keys: ['is_pinned', 'updated_at'], types: ['boolean', 'timestamptz'], dir: 'DESC' },
  created: { keys: ['is_pinned', 'created_at'], types: ['boolean', 'timestamptz'], dir: 'DESC' },
  title: { keys: ['(NOT is_pinned)', 'lower(title)'], types: ['boolean', 'text'], dir: 'ASC' },
};
const NOTE_LIST_COLUMNS = `id, folder_id, title, left(content, 300) AS excerpt, is_pinned, reminder_at,
  created_at, updated_at, is_deleted, deleted_at, conflict_of_id, version`;

/** Danh sách ghi chú đang dùng: tìm không dấu, lọc thư mục/ghim, sắp xếp, phân trang bằng cursor (keyset). */
async function listNotes(db, uid, { q, folderId, pinned, sort, cursor, limit }) {
  const { keys, types, dir } = SORTS[sort];
  const args = [uid];
  const where = ['owner_uid = $1', 'is_deleted = FALSE'];
  const arg = (value) => `$${args.push(value)}`;

  if (q) {
    const pattern = q.replace(/[\\%_]/g, '\\$&');
    where.push(
      `lower(public.immutable_unaccent(title || ' ' || content)) LIKE ` +
        `'%' || lower(public.immutable_unaccent(${arg(pattern)})) || '%'`,
    );
  }
  if (folderId === 'none') where.push('folder_id IS NULL');
  else if (folderId) where.push(`folder_id = ${arg(folderId)}`);
  if (pinned !== undefined) where.push(`is_pinned = ${arg(pinned)}`);

  const after = decodeCursor(cursor, sort, 3);
  if (after) {
    where.push(
      `(${keys[0]}, ${keys[1]}, id) ${dir === 'DESC' ? '<' : '>'} ` +
        `(${arg(after[0])}::${types[0]}, ${arg(after[1])}::${types[1]}, ${arg(after[2])}::uuid)`,
    );
  }
  const res = await db.query(
    `SELECT ${NOTE_LIST_COLUMNS}, ${keys[0]} AS k0, ${keys[1]}::text AS k1 FROM notes
      WHERE ${where.join(' AND ')}
      ORDER BY ${keys[0]} ${dir}, ${keys[1]} ${dir}, id ${dir} LIMIT ${arg(limit + 1)}`,
    args,
  );
  const result = page(res.rows, limit, sort, (r) => [r.k0, r.k1, r.id]);
  return { ...result, items: result.items.map((r) => noteOut(r, { full: false })) };
}

async function getNote(db, uid, id) {
  const res = await db.query('SELECT * FROM notes WHERE id = $1 AND owner_uid = $2', [id, uid]);
  const row = res.rows[0];
  if (!row || row.is_purged) throw notFound('note');
  if (row.is_deleted) throw new ApiError(404, 'NOTE_IN_TRASH', 'Ghi chú đang ở Thùng rác.');
  return noteOut(row);
}

async function createNote(client, uid, body) {
  await lockUser(client, uid);
  const id = body.id ?? randomUUID();
  const hash = contentHash(body.title, body.content);
  if (body.id) {
    const res = await client.query('SELECT * FROM notes WHERE id = $1 FOR UPDATE', [id]);
    const row = res.rows[0];
    if (row) {
      existingId(
        row,
        uid,
        !row.is_deleted &&
          row.content_hash === hash &&
          row.folder_id === body.folderId &&
          row.is_pinned === body.pinned &&
          ms(row.reminder_at) === body.reminderAt,
      );
      return { note: noteOut(row), created: false };
    }
  }
  await activeFolder(client, uid, body.folderId);
  const res = await client.query(
    `INSERT INTO notes (id, owner_uid, title, content, content_hash, folder_id, is_pinned, reminder_at)
     VALUES ($1, $2, $3, $4, $5, $6, $7, $8) RETURNING *`,
    [id, uid, body.title, body.content, hash, body.folderId, body.pinned, ts(body.reminderAt)],
  );
  return { note: noteOut(res.rows[0]), created: true };
}

async function updateNote(client, uid, id, expected, patch) {
  await lockUser(client, uid);
  const row = await lockRow(client, 'notes', uid, id);
  if (!row || row.is_deleted) throw notFound('note');
  checkVersion(row, expected, noteOut(row));

  const title = patch.title ?? row.title;
  const content = patch.content ?? row.content;
  const folderId = 'folderId' in patch ? patch.folderId : row.folder_id;
  if (folderId !== row.folder_id) await activeFolder(client, uid, folderId);
  const pinned = patch.pinned ?? row.is_pinned;
  const reminderAt = 'reminderAt' in patch ? patch.reminderAt : ms(row.reminder_at);
  const hash = contentHash(title, content);
  const same =
    hash === row.content_hash &&
    folderId === row.folder_id &&
    pinned === row.is_pinned &&
    reminderAt === ms(row.reminder_at);
  if (same) return noteOut(row);

  const res = await client.query(
    `UPDATE notes SET title = $2, content = $3, content_hash = $4, folder_id = $5, is_pinned = $6,
            reminder_at = $7, updated_at = NOW(), ${bump}
      WHERE id = $1 RETURNING *`,
    [id, title, content, hash, folderId, pinned, ts(reminderAt)],
  );
  return noteOut(res.rows[0]);
}

/** DELETE /notes/{id}: chuyển vào Thùng rác (xóa mềm), bỏ lịch nhắc. */
async function trashNote(client, uid, id, expected) {
  await lockUser(client, uid);
  const row = await lockRow(client, 'notes', uid, id);
  if (!row || row.is_deleted) throw notFound('note');
  checkVersion(row, expected, noteOut(row));
  const res = await client.query(
    `UPDATE notes SET is_deleted = TRUE, deleted_at = NOW(), reminder_at = NULL, updated_at = NOW(), ${bump}
      WHERE id = $1 RETURNING *`,
    [id],
  );
  return noteOut(res.rows[0]);
}

// ---------- Thùng rác ----------

async function listTrash(db, uid, { cursor, limit }) {
  const args = [uid];
  let after = '';
  const key = decodeCursor(cursor, 'trash', 2);
  if (key) {
    args.push(key[0], key[1]);
    after = 'AND (deleted_at, id) < ($2::timestamptz, $3::uuid)';
  }
  args.push(limit + 1);
  const res = await db.query(
    `SELECT ${NOTE_LIST_COLUMNS}, deleted_at::text AS k0 FROM notes
      WHERE owner_uid = $1 AND is_deleted = TRUE AND is_purged = FALSE ${after}
      ORDER BY deleted_at DESC, id DESC LIMIT $${args.length}`,
    args,
  );
  const result = page(res.rows, limit, 'trash', (r) => [r.k0, r.id]);
  return { ...result, items: result.items.map((r) => noteOut(r, { full: false })) };
}

async function lockTrashed(client, uid, id) {
  await lockUser(client, uid);
  const row = await lockRow(client, 'notes', uid, id);
  if (!row || row.is_purged) throw notFound('note');
  if (!row.is_deleted) throw new ApiError(409, 'NOTE_NOT_IN_TRASH', 'Ghi chú không nằm trong Thùng rác.');
  return row;
}

/** Khôi phục. Nếu thư mục cũ đã bị xóa thì ghi chú về "Chưa phân loại". */
async function restoreNote(client, uid, id) {
  const row = await lockTrashed(client, uid, id);
  const res = await client.query(
    `UPDATE notes SET is_deleted = FALSE, deleted_at = NULL, updated_at = NOW(), ${bump},
            folder_id = (SELECT f.id FROM folders f WHERE f.id = notes.folder_id AND f.is_deleted = FALSE)
      WHERE id = $1 RETURNING *`,
    [row.id],
  );
  return noteOut(res.rows[0]);
}

/** Xóa vĩnh viễn: xóa trắng nội dung, giữ tombstone để máy khác biết mà xóa theo. */
async function purgeNote(client, uid, id) {
  const row = await lockTrashed(client, uid, id);
  await client.query(`UPDATE notes SET ${PURGE_SET} WHERE id = $1`, [row.id]);
}

async function emptyTrash(client, uid) {
  await lockUser(client, uid);
  const res = await client.query(
    `UPDATE notes SET ${PURGE_SET} WHERE owner_uid = $1 AND is_deleted = TRUE AND is_purged = FALSE`,
    [uid],
  );
  return { purged: res.rowCount };
}

/** Xóa vĩnh viễn ghi chú nằm trong Thùng rác quá 30 ngày (chạy định kỳ). Khóa từng tài khoản như /sync. */
async function purgeExpiredTrash(pool, withTransaction) {
  const owners = await pool.query(
    `SELECT DISTINCT owner_uid FROM notes
      WHERE is_deleted = TRUE AND is_purged = FALSE AND deleted_at < NOW() - INTERVAL '${TRASH_DAYS} days'`,
  );
  let purged = 0;
  for (const { owner_uid: uid } of owners.rows) {
    purged += await withTransaction(async (client) => {
      await lockUser(client, uid);
      const res = await client.query(
        `UPDATE notes SET ${PURGE_SET}
          WHERE owner_uid = $1 AND is_deleted = TRUE AND is_purged = FALSE
            AND deleted_at < NOW() - INTERVAL '${TRASH_DAYS} days'`,
        [uid],
      );
      return res.rowCount;
    }, pool);
  }
  return purged;
}

module.exports = {
  listFolders,
  createFolder,
  updateFolder,
  deleteFolder,
  listNotes,
  getNote,
  createNote,
  updateNote,
  trashNote,
  listTrash,
  restoreNote,
  purgeNote,
  emptyTrash,
  purgeExpiredTrash,
  TRASH_DAYS,
};
