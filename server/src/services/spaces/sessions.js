const { validSources, renderReview } = require('../session-review');
const { randomUUID } = require('node:crypto');
const { ApiError } = require('../../errors');
const {
  ms,
  sessionNotFound,
  sessionSummaryOut,
  requireMember,
  assertWritableSpace,
  postOut,
} = require('./common');

async function createSession(client, uid, spaceId, { title }) {
  const space = await requireMember(client, uid, spaceId);
  assertWritableSpace(space);
  const res = await client.query(
    `INSERT INTO space_sessions (id, space_id, created_by, title)
     VALUES ($1, $2, $3, $4) RETURNING *`,
    [randomUUID(), spaceId, uid, title],
  );
  await client.query('UPDATE spaces SET updated_at = NOW() WHERE id = $1', [spaceId]);
  return sessionSummaryOut({ ...res.rows[0], post_count: 0 });
}

async function requireSessionMember(db, uid, sessionId) {
  const res = await db.query(
    `SELECT ss.*, s.name AS space_name, s.is_archived, s.is_locked, sm.role AS my_role
       FROM space_sessions ss
       JOIN spaces s ON s.id = ss.space_id
       JOIN space_members sm ON sm.space_id = s.id AND sm.user_uid = $2
      WHERE ss.id = $1`,
    [sessionId, uid],
  );
  if (!res.rowCount) throw sessionNotFound();
  return res.rows[0];
}

async function noteSessions(db, uid, noteId) {
  const { rows } = await db.query(
    `SELECT p.id, ss.id AS "sessionId", s.id AS "spaceId", s.name AS "spaceName", ss.title,
            ss.is_closed AS "isClosed", p.visibility,
            (ss.master_markdown IS NOT NULL AND btrim(ss.master_markdown) <> '') AS "hasMaster",
            COALESCE(ss.master_version, 0)::int AS "masterVersion",
            ss.master_updated_at
       FROM space_posts p
       JOIN space_sessions ss ON ss.id = p.session_id
       JOIN spaces s ON s.id = ss.space_id
       JOIN space_members m ON m.space_id = s.id AND m.user_uid = p.author_uid
      WHERE p.author_uid = $1 AND p.source_note_id = $2 AND NOT p.is_deleted AND p.visibility IS NOT NULL
      ORDER BY ss.is_closed, ss.created_at DESC`,
    [uid, noteId],
  );
  return {
    links: rows.map(({ master_updated_at, ...rest }) => ({
      ...rest,
      masterUpdatedAt: ms(master_updated_at),
    })),
  };
}

/** Mọi ghi chú của người dùng đang gắn với một phòng họ còn tham gia, để danh sách ghi chú hiện dấu nhóm. */
async function noteRooms(db, uid) {
  const { rows } = await db.query(
    `SELECT p.source_note_id AS "noteId", s.id AS "spaceId", s.name AS "spaceName",
            bool_and(p.visibility = 'private') AS "isPrivate"
       FROM space_posts p
       JOIN space_sessions ss ON ss.id = p.session_id
       JOIN spaces s ON s.id = ss.space_id
       JOIN space_members m ON m.space_id = s.id AND m.user_uid = p.author_uid
      WHERE p.author_uid = $1 AND p.source_note_id IS NOT NULL AND NOT p.is_deleted AND p.visibility IS NOT NULL
      GROUP BY p.source_note_id, s.id, s.name
      ORDER BY MAX(p.created_at) DESC, s.id`,
    [uid],
  );
  return { links: rows };
}

async function ownNotebook(db, uid, sessionId) {
  const result = await db.query(
    `SELECT p.id,p.source_note_id AS "noteId",p.visibility,n.title,n.version::text AS revision
      FROM space_posts p JOIN notes n ON n.id=p.source_note_id AND n.owner_uid=p.author_uid
     WHERE p.session_id=$1 AND p.author_uid=$2 AND p.visibility IS NOT NULL AND NOT p.is_deleted
       AND NOT n.is_deleted AND NOT n.is_purged`,
    [sessionId, uid],
  );
  return result.rows[0] ?? null;
}

async function setNotebook(client, uid, sessionId, { noteId, visibility, previousId }) {
  await client.query('SELECT id FROM space_sessions WHERE id=$1 FOR UPDATE', [sessionId]);
  const ss = await requireSessionMember(client, uid, sessionId);
  const current = await ownNotebook(client, uid, sessionId);
  if ((current?.id ?? null) !== (previousId ?? null))
    throw new ApiError(409, 'NOTE_LINK_CHANGED', 'Buổi đã có ghi chú khác. Hãy mở buổi để kiểm tra.');
  // Revocation must work even in a closed or locked room.
  if (current && (!noteId || (current.noteId === noteId && visibility === 'private'))) {
    await client.query(
      `UPDATE space_posts SET is_deleted=$2,visibility='private',title='',content='',frozen_version=NULL,updated_at=now() WHERE id=$1`,
      [current.id, !noteId],
    );
    return { notebook: await ownNotebook(client, uid, sessionId) };
  }
  if (!noteId) return { notebook: null };
  if (current && current.noteId !== noteId && visibility !== 'private')
    throw new ApiError(409, 'RELINK_PRIVATE', 'Liên kết ghi chú mới ở chế độ riêng tư trước.');
  assertWritableSpace(ss);
  if (ss.is_closed) throw new ApiError(409, 'SESSION_CLOSED', 'Buổi đã kết thúc.');
  const valid = await client.query(
    `SELECT id FROM notes WHERE id=$1 AND owner_uid=$2 AND NOT is_deleted AND NOT is_purged AND lower(trim(title)) <> '@memory' FOR SHARE`,
    [noteId, uid],
  );
  if (!valid.rowCount) throw new ApiError(404, 'NOTE_NOT_FOUND', 'Chọn ghi chú của bạn đã đồng bộ.');
  if (current?.noteId === noteId) {
    await client.query('UPDATE space_posts SET visibility=$2,updated_at=now() WHERE id=$1', [
      current.id,
      visibility,
    ]);
  } else {
    if (current)
      await client.query("UPDATE space_posts SET is_deleted=true,content='',title='' WHERE id=$1", [
        current.id,
      ]);
    await client.query(
      `INSERT INTO space_posts(id,session_id,author_uid,source_note_id,visibility,content) VALUES ($1,$2,$3,$4,$5,'')`,
      [randomUUID(), sessionId, uid, noteId, visibility],
    );
  }
  return { notebook: await ownNotebook(client, uid, sessionId) };
}

/**
 * Tên hiển thị của thành viên trong phòng; tên trùng thêm " · #thứ tự" để người dùng và Thư ký AI
 * phân biệt được mà không cần dùng email hay ID.
 */
async function memberNames(db, spaceId) {
  const members = await db.query(
    `SELECT u.uid, COALESCE(NULLIF(u.display_name,''),'Thành viên') AS "displayName", sm.role
    FROM space_members sm JOIN users u ON u.uid=sm.user_uid WHERE sm.space_id=$1 ORDER BY sm.joined_at, u.uid`,
    [spaceId],
  );
  const names = new Map();
  const counts = new Map();
  for (const m of members.rows) counts.set(m.displayName, (counts.get(m.displayName) ?? 0) + 1);
  for (const [i, m] of members.rows.entries()) {
    if (counts.get(m.displayName) > 1) m.displayName += ' · #' + (i + 1);
    names.set(m.uid, m.displayName);
  }
  return { members: members.rows, names };
}

async function getSession(db, uid, sessionId) {
  const ss = await requireSessionMember(db, uid, sessionId);
  const { members: memberRows, names } = await memberNames(db, ss.space_id);
  const members = { rows: memberRows };
  const [postsRes, folderRes, notebook] = await Promise.all([
    db.query(
      `SELECT p.*, u.display_name AS author_name, u.email AS author_email,
              EXISTS (SELECT 1 FROM space_post_votes v WHERE v.post_id = p.id AND v.user_uid = $2) AS voted_by_me,
              (SELECT COUNT(*)::int FROM space_post_comments c WHERE c.post_id = p.id AND NOT c.is_deleted) AS comment_count
         FROM session_sources p
         JOIN users u ON u.uid = p.author_uid
        WHERE p.session_id = $1 AND p.is_deleted = FALSE
        ORDER BY p.created_at ASC`,
      [sessionId, uid],
    ),
    db.query(
      `SELECT sfl.folder_id FROM space_folder_links sfl
         JOIN folders f ON f.id = sfl.folder_id AND f.owner_uid = sfl.user_uid AND NOT f.is_deleted
        WHERE sfl.space_id = $1 AND sfl.user_uid = $2`,
      [ss.space_id, uid],
    ),
    ownNotebook(db, uid, sessionId),
  ]);
  return {
    session: {
      id: ss.id,
      spaceId: ss.space_id,
      title: ss.title,
      masterMarkdown: ss.master_markdown,
      review: ss.review,
      masterVersion: Number(ss.master_version ?? 0),
      masterUpdatedAt: ms(ss.master_updated_at),
      isClosed: Boolean(ss.is_closed),
      closedAt: ms(ss.closed_at),
      createdAt: ms(ss.created_at),
      updatedAt: ms(ss.updated_at),
      isArchived: ss.is_archived,
      isLocked: ss.is_locked,
    },
    spaceName: ss.space_name,
    linkedFolderId: folderRes.rows[0]?.folder_id ?? null,
    myRole: ss.my_role,
    members: members.rows,
    notebook,
    posts: postsRes.rows.map((p) => ({
      ...postOut(p),
      authorName: names.get(p.author_uid) ?? p.author_name ?? 'Cựu thành viên',
      visibility: p.visibility ?? 'legacy',
      revision: String(p.revision),
      ...(p.visibility === 'ai' && { title: '', content: '', commentCount: 0 }),
      ...(p.author_uid === uid && { sourceNoteId: p.source_note_id }),
    })),
  };
}

async function updateSession(client, uid, sessionId, { isClosed }) {
  const ss = await requireSessionMember(client, uid, sessionId);
  assertWritableSpace(ss);
  if (ss.my_role !== 'host') {
    throw new ApiError(403, 'FORBIDDEN', 'Chỉ chủ phòng mới được đóng hoặc mở lại buổi.');
  }
  await client.query('SELECT id FROM space_sessions WHERE id=$1 FOR UPDATE', [sessionId]);
  if (isClosed) {
    await client.query(
      `UPDATE space_posts p SET title=n.title,content=n.content,frozen_version=n.version,updated_at=now()
      FROM notes n WHERE p.session_id=$1 AND p.visibility IN ('room','ai') AND p.frozen_version IS NULL AND NOT p.is_deleted
        AND n.id=p.source_note_id AND n.owner_uid=p.author_uid AND NOT n.is_deleted`,
      [sessionId],
    );
  } else {
    await client.query(
      "UPDATE space_posts SET title='',content='',frozen_version=NULL WHERE session_id=$1 AND visibility IS NOT NULL",
      [sessionId],
    );
  }
  const res = await client.query(
    `UPDATE space_sessions
        SET is_closed = $2,
            closed_at = CASE WHEN $2 THEN NOW() ELSE NULL END,
            updated_at = NOW()
      WHERE id = $1 RETURNING *`,
    [sessionId, isClosed],
  );
  await client.query('UPDATE spaces SET updated_at = NOW() WHERE id = $1', [ss.space_id]);
  const updated = res.rows[0];
  return {
    id: updated.id,
    spaceId: updated.space_id,
    title: updated.title,
    masterMarkdown: updated.master_markdown,
    masterVersion: Number(updated.master_version ?? 0),
    masterUpdatedAt: ms(updated.master_updated_at),
    isClosed: Boolean(updated.is_closed),
    closedAt: ms(updated.closed_at),
    createdAt: ms(updated.created_at),
    updatedAt: ms(updated.updated_at),
    isArchived: ss.is_archived,
    isLocked: ss.is_locked,
  };
}

async function updateSessionMaster(
  client,
  uid,
  sessionId,
  { masterMarkdown, review, readIds, readVersions },
) {
  const ss = await requireSessionMember(client, uid, sessionId);
  assertWritableSpace(ss);
  if (ss.my_role !== 'host') {
    throw new ApiError(403, 'FORBIDDEN', 'Chỉ chủ phòng mới được cập nhật bản tổng hợp chuẩn.');
  }
  if (review) {
    const { rows } = await client.query(
      'SELECT id, revision, visibility FROM session_sources WHERE session_id = $1',
      [sessionId],
    );
    const ids = new Set(rows.map((r) => r.id));
    if (readIds && rows.some((row) => row.visibility && readVersions?.[row.id] !== String(row.revision)))
      throw new ApiError(409, 'STALE_NOTE', 'Ghi chú đã thay đổi. Hãy tổng hợp lại.');
    if (readIds && (ids.size !== new Set(readIds).size || readIds.some((id) => !ids.has(id))))
      throw new ApiError(409, 'STALE_REVIEW', 'Đóng góp đã thay đổi. Hãy tổng hợp lại.');
    if (!validSources(review, ids))
      throw new ApiError(
        409,
        'INVALID_SOURCE',
        'Có nguồn đã bị xóa hoặc không thuộc buổi. Hãy tổng hợp lại.',
      );
  }
  const value = review ? renderReview(review) : masterMarkdown.trim() ? masterMarkdown : null;
  const res = await client.query(
    `UPDATE space_sessions
        SET master_markdown = $2, review = $3::jsonb, master_updated_at = NOW(), updated_at = NOW(),
            master_version = master_version + 1, master_updated_by = $4
      WHERE id = $1 RETURNING *`,
    [sessionId, value, review ? JSON.stringify(review) : null, uid],
  );
  await client.query('UPDATE spaces SET updated_at = NOW() WHERE id = $1', [ss.space_id]);
  const updated = res.rows[0];
  return {
    id: updated.id,
    spaceId: updated.space_id,
    title: updated.title,
    masterMarkdown: updated.master_markdown,
    review: updated.review,
    masterVersion: Number(updated.master_version ?? 0),
    masterUpdatedAt: ms(updated.master_updated_at),
    isClosed: Boolean(updated.is_closed),
    closedAt: ms(updated.closed_at),
    createdAt: ms(updated.created_at),
    updatedAt: ms(updated.updated_at),
    isArchived: ss.is_archived,
    isLocked: ss.is_locked,
  };
}

module.exports = {
  createSession,
  requireSessionMember,
  noteSessions,
  noteRooms,
  setNotebook,
  memberNames,
  getSession,
  updateSession,
  updateSessionMaster,
};
