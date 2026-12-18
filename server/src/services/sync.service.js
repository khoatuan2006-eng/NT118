const { randomUUID } = require('node:crypto');
const { sha256 } = require('../auth/tokens');
const { lockAccount } = require('./locks');

/**
 * Đồng bộ hai chiều trong MỘT transaction (client truyền vào đã BEGIN):
 * 1) Khóa tài khoản (xem locks.js) để server_seq luôn tăng theo đúng thứ tự commit với người đọc,
 *    nhờ vậy máy chỉ cần nhớ một con số (cursor).
 * 2) Áp các thay đổi của máy: thư mục trước, ghi chú sau (ghi chú có thể trỏ vào thư mục mới).
 * 3) Trả về mọi bản ghi có server_seq > since (kể cả bản vừa ghi) để máy cập nhật version.
 *
 * Xung đột ghi chú (máy sửa từ bản cũ hơn bản trên server): KHÔNG ghi đè, giữ bản server và
 * lưu bản của máy thành ghi chú mới "(bản xung đột)". Thư mục thì bản ghi sau thắng.
 *
 * Ghi chú được chia sẻ: người nhận quyền "edit" chỉ sửa được tiêu đề và nội dung. Thư mục, ghim,
 * nhắc ôn là của riêng từng người nên máy chủ bỏ qua các trường này từ người nhận.
 */
async function syncChanges(client, uid, { since, limit, changes }) {
  await lockAccount(client, uid);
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

async function applyNote(client, uid, change) {
  const { id, baseVersion, deleted, purged, data } = change;
  const row = await lockRow(client, 'notes', id);
  if (row && row.owner_uid !== uid) return applySharedNote(client, uid, row, change);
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

  const copyId = await insertConflictCopy(client, uid, id, data, folderId, data.reminderAt);
  return { kind: 'note', id, status: 'conflict', version: Number(row.version), copyId };
}

/** Lưu bản của máy thành ghi chú mới "(bản xung đột)" thuộc về uid. Trả về id bản sao. */
async function insertConflictCopy(client, uid, id, data, folderId, reminderAt) {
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
      ts(reminderAt),
      id,
      ts(data.updatedAt),
    ],
  );
  return copyId;
}

/**
 * Người nhận gửi thay đổi của một ghi chú người khác chia sẻ.
 * - Không còn quyền, hoặc chỉ được xem: "rejected" (máy bỏ cờ chờ gửi, bản server về lại qua pulled).
 * - Xóa/xóa vĩnh viễn: người nhận không xóa được ghi chú của chủ ("kept"); muốn bỏ thì rời chia sẻ.
 * - Chủ đã xóa ghi chú trong lúc người nhận sửa: giữ phần sửa thành ghi chú riêng của người nhận.
 * - Còn lại xử lý xung đột giống ghi chú của chính mình, nhưng chỉ so tiêu đề và nội dung.
 */
async function applySharedNote(client, uid, row, { id, baseVersion, deleted, purged, data }) {
  const share = await client.query(
    'SELECT role FROM note_shares WHERE note_id = $1 AND user_uid = $2 AND revoked_at IS NULL',
    [id, uid],
  );
  const role = share.rows[0]?.role;
  if (!role) return { kind: 'note', id, status: 'rejected', reason: 'NO_ACCESS' };
  if (role !== 'edit') return { kind: 'note', id, status: 'rejected', reason: 'READ_ONLY' };
  if (deleted || purged) return { kind: 'note', id, status: 'kept', version: Number(row.version) };

  const hash = contentHash(data.title, data.content);
  if (row.content_hash === hash && !row.is_deleted) return ok('note', id, row);
  if (row.is_deleted) {
    const copyId = await insertConflictCopy(client, uid, id, data, null, null);
    return { kind: 'note', id, status: 'conflict', version: Number(row.version), copyId };
  }
  if (baseVersion === Number(row.version)) {
    const saved = await client.query(
      `UPDATE notes SET title = $2, content = $3, content_hash = $4, updated_at = $5,
              version = version + 1, server_seq = nextval('sync_seq_global')
        WHERE id = $1 RETURNING version`,
      [id, data.title, data.content, hash, ts(data.updatedAt)],
    );
    return ok('note', id, saved.rows[0]);
  }
  const copyId = await insertConflictCopy(client, uid, id, data, null, null);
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
  access: 'owner',
  version: Number(r.version),
  serverSeq: Number(r.server_seq),
});

/**
 * Ghi chú người khác chia sẻ, nhìn từ phía người nhận. Thư mục, ghim, nhắc ôn là của riêng mỗi người
 * nên không gửi của chủ. access = "none" khi người nhận không còn thấy ghi chú: chủ thu hồi, người nhận
 * rời đi, hoặc chủ đã chuyển ghi chú vào thùng rác. Máy nhận "none" thì gỡ ghi chú khỏi máy.
 */
const sharedNoteOut = (r) => {
  const visible = !r.revoked_at && !r.is_deleted;
  return {
    kind: 'note',
    id: r.id,
    folderId: null,
    title: visible ? r.title : '',
    content: visible ? r.content : '',
    pinned: false,
    reminderAt: null,
    createdAt: ms(r.created_at),
    updatedAt: ms(r.updated_at),
    deleted: false,
    purged: false,
    conflictOf: null,
    access: visible ? r.role : 'none',
    ownerName: r.owner_name || r.owner_email || null,
    version: Number(r.version),
    serverSeq: Number(r.seq),
  };
};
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
  const [notes, folders, shared] = await Promise.all([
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
    // Ghi chú được chia sẻ: thay đổi khi ghi chú đổi hoặc khi quyền chia sẻ đổi (lấy seq lớn hơn).
    client.query(
      `SELECT n.id, n.title, n.content, n.created_at, n.updated_at, n.is_deleted, n.version,
              s.role, s.revoked_at, u.display_name AS owner_name, u.email AS owner_email,
              GREATEST(n.server_seq, s.server_seq) AS seq
         FROM note_shares s
         JOIN notes n ON n.id = s.note_id
         JOIN users u ON u.uid = n.owner_uid
        WHERE s.user_uid = $1 AND GREATEST(n.server_seq, s.server_seq) > $2
        ORDER BY seq LIMIT $3`,
      args,
    ),
  ]);
  const all = [
    ...folders.rows.map(folderOut),
    ...notes.rows.map(noteOut),
    ...shared.rows.map(sharedNoteOut),
  ].sort((a, b) => a.serverSeq - b.serverSeq);
  const pulled = all.slice(0, limit);
  return {
    pulled,
    cursor: pulled.length ? pulled[pulled.length - 1].serverSeq : since,
    hasMore: all.length > limit,
  };
}

module.exports = { syncChanges, contentHash };
