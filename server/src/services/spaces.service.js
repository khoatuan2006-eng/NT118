const { validSources, renderReview } = require('./session-review');
const { randomInt, randomUUID } = require('node:crypto');
const { ApiError } = require('../errors');
const { contentHash } = require('./sync.service');
const { lockAccount } = require('./locks');

/**
 * Nghiệp vụ Phòng học / Phòng họp (Space -> Session -> Post -> Vote / Comment / Fork).
 * Người không phải thành viên phòng luôn nhận 404 (không làm lộ sự tồn tại của phòng).
 * Khi Fork, hàm lấy lockAccount giống REST/sync để server_seq tăng đúng thứ tự commit.
 */

const JOIN_CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
/** Người dùng có thể gõ thường, có dấu cách hoặc gạch ngang: "abc-123" → "ABC123". */
const normalizeJoinCode = (raw) => String(raw).toUpperCase().replace(/[\s-]/g, '');
const ms = (date) => (date ? date.getTime() : null);

const spaceNotFound = () => new ApiError(404, 'SPACE_NOT_FOUND', 'Không tìm thấy phòng.');
const sessionNotFound = () => new ApiError(404, 'SESSION_NOT_FOUND', 'Không tìm thấy buổi.');
const postNotFound = () => new ApiError(404, 'POST_NOT_FOUND', 'Không tìm thấy thẻ ghi chú.');

function generateJoinCode(length = 6) {
  let code = '';
  for (let i = 0; i < length; i++) {
    code += JOIN_CODE_ALPHABET[randomInt(0, JOIN_CODE_ALPHABET.length)];
  }
  return code;
}

const spaceSummaryOut = (r) => ({
  id: r.id,
  name: r.name,
  description: r.description,
  joinCode: r.join_code,
  myRole: r.my_role,
  memberCount: Number(r.member_count ?? 0),
  openSessions: r.open_sessions ?? [],
  sessionCount: Number(r.session_count ?? 0),
  isArchived: r.is_archived,
  isLocked: r.is_locked,
  createdAt: ms(r.created_at),
  updatedAt: ms(r.updated_at),
});

const sessionSummaryOut = (r) => ({
  id: r.id,
  spaceId: r.space_id,
  title: r.title,
  postCount: Number(r.post_count ?? 0),
  hasMaster: Boolean(r.master_markdown && r.master_markdown.trim()),
  masterUpdatedAt: ms(r.master_updated_at),
  isClosed: Boolean(r.is_closed),
  closedAt: ms(r.closed_at),
  createdAt: ms(r.created_at),
  updatedAt: ms(r.updated_at),
});

const postOut = (r) => ({
  id: r.id,
  sessionId: r.session_id,
  title: r.title,
  content: r.content,
  authorUid: r.author_uid,
  authorName: r.author_name || r.author_email || 'Thành viên',
  upvoteCount: Number(r.upvote_count ?? 0),
  votedByMe: Boolean(r.voted_by_me),
  commentCount: Number(r.comment_count ?? 0),
  createdAt: ms(r.created_at),
  updatedAt: ms(r.updated_at),
});

const commentOut = (r) => ({
  id: r.id,
  postId: r.post_id,
  authorUid: r.author_uid,
  authorName: r.author_name || r.author_email || 'Thành viên',
  content: r.content,
  createdAt: ms(r.created_at),
});

async function requireMember(db, uid, spaceId) {
  const res = await db.query(
    `SELECT s.*, sm.role AS my_role
       FROM spaces s
       JOIN space_members sm ON sm.space_id = s.id AND sm.user_uid = $2
      WHERE s.id = $1`,
    [spaceId, uid],
  );
  if (!res.rowCount) throw spaceNotFound();
  return res.rows[0];
}

function assertWritableSpace(space) {
  if (space.is_locked) {
    throw new ApiError(403, 'SPACE_LOCKED', 'Phòng đang bị tạm khóa bởi quản trị viên.');
  }
  if (space.is_archived) {
    throw new ApiError(409, 'SPACE_ARCHIVED', 'Phòng đã được lưu trữ, không thể thêm hoặc sửa.');
  }
}

async function listSpaces(db, uid) {
  const res = await db.query(
    `SELECT s.*, sm.role AS my_role,
            (SELECT json_agg(json_build_object('id', ss.id, 'title', ss.title) ORDER BY ss.created_at DESC)
              FROM space_sessions ss WHERE ss.space_id = s.id AND NOT ss.is_closed
                AND NOT s.is_locked AND NOT s.is_archived) AS open_sessions,
            (SELECT COUNT(*)::int FROM space_members m WHERE m.space_id = s.id) AS member_count,
            (SELECT COUNT(*)::int FROM space_sessions ss WHERE ss.space_id = s.id) AS session_count
       FROM spaces s
       JOIN space_members sm ON sm.space_id = s.id AND sm.user_uid = $1
      ORDER BY s.is_archived ASC, s.updated_at DESC`,
    [uid],
  );
  return { spaces: res.rows.map(spaceSummaryOut) };
}

async function createSpace(client, uid, { name, description }) {
  const id = randomUUID();
  let created;
  for (let attempt = 0; attempt < 8; attempt++) {
    const code = generateJoinCode(6);
    await client.query('SAVEPOINT space_join_code');
    try {
      const res = await client.query(
        `INSERT INTO spaces (id, owner_uid, name, description, join_code)
         VALUES ($1, $2, $3, $4, $5) RETURNING *`,
        [id, uid, name, description, code],
      );
      await client.query('RELEASE SAVEPOINT space_join_code');
      created = res.rows[0];
      break;
    } catch (err) {
      await client.query('ROLLBACK TO SAVEPOINT space_join_code');
      if (err.code !== '23505') throw err;
    }
  }
  if (!created) {
    throw new ApiError(500, 'JOIN_CODE_EXHAUSTED', 'Không tạo được mã phòng. Hãy thử lại.');
  }
  await client.query(`INSERT INTO space_members (space_id, user_uid, role) VALUES ($1, $2, 'host')`, [
    created.id,
    uid,
  ]);
  const firstSessionId = randomUUID();
  await client.query(`INSERT INTO space_sessions (id, space_id, created_by, title) VALUES ($1, $2, $3, $4)`, [
    firstSessionId,
    created.id,
    uid,
    'Buổi 1',
  ]);
  return spaceSummaryOut({
    ...created,
    my_role: 'host',
    member_count: 1,
    session_count: 1,
    open_sessions: [{ id: firstSessionId, title: 'Buổi 1' }],
  });
}

async function joinSpace(client, uid, { joinCode }) {
  const res = await client.query('SELECT * FROM spaces WHERE upper(join_code) = $1', [
    normalizeJoinCode(joinCode),
  ]);
  const space = res.rows[0];
  if (!space) {
    throw new ApiError(404, 'SPACE_NOT_FOUND', 'Không tìm thấy phòng với mã này.');
  }
  assertWritableSpace(space);
  await client.query(
    `INSERT INTO space_members (space_id, user_uid, role) VALUES ($1, $2, 'member')
     ON CONFLICT (space_id, user_uid) DO NOTHING`,
    [space.id, uid],
  );
  const full = await client.query(
    `SELECT s.*, sm.role AS my_role,
            (SELECT COUNT(*)::int FROM space_members m WHERE m.space_id = s.id) AS member_count,
            (SELECT COUNT(*)::int FROM space_sessions ss WHERE ss.space_id = s.id) AS session_count
       FROM spaces s
       JOIN space_members sm ON sm.space_id = s.id AND sm.user_uid = $2
      WHERE s.id = $1`,
    [space.id, uid],
  );
  return spaceSummaryOut(full.rows[0]);
}

async function getSpace(db, uid, spaceId) {
  const space = await requireMember(db, uid, spaceId);
  const membersRes = await db.query(
    `SELECT sm.user_uid, sm.role, sm.joined_at, u.display_name, u.email
       FROM space_members sm
       JOIN users u ON u.uid = sm.user_uid
      WHERE sm.space_id = $1
      ORDER BY (sm.role = 'host') DESC, sm.joined_at ASC`,
    [spaceId],
  );
  const sessionsRes = await db.query(
    `SELECT ss.*,
            (SELECT COUNT(*)::int FROM session_sources p
              WHERE p.session_id = ss.id AND p.is_deleted = FALSE) AS post_count
       FROM space_sessions ss
      WHERE ss.space_id = $1
      ORDER BY ss.created_at DESC`,
    [spaceId],
  );
  return {
    space: spaceSummaryOut({
      ...space,
      member_count: membersRes.rowCount,
      session_count: sessionsRes.rowCount,
    }),
    myRole: space.my_role,
    members: membersRes.rows.map((m) => ({
      uid: m.user_uid,
      displayName: m.display_name,
      email: m.email,
      role: m.role,
      joinedAt: ms(m.joined_at),
    })),
    sessions: sessionsRes.rows.map(sessionSummaryOut),
  };
}

async function updateSpace(client, uid, spaceId, patch) {
  const space = await requireMember(client, uid, spaceId);
  if (space.my_role !== 'host') {
    throw new ApiError(403, 'FORBIDDEN', 'Chỉ chủ phòng mới được chỉnh sửa thông tin phòng.');
  }
  const name = patch.name ?? space.name;
  const description = patch.description ?? space.description;
  const isArchived = patch.isArchived ?? space.is_archived;
  const updated = await client.query(
    `UPDATE spaces SET name = $2, description = $3, is_archived = $4, updated_at = NOW()
      WHERE id = $1 RETURNING *`,
    [spaceId, name, description, isArchived],
  );
  const counts = await client.query(
    `SELECT (SELECT COUNT(*)::int FROM space_members WHERE space_id = $1) AS member_count,
            (SELECT COUNT(*)::int FROM space_sessions WHERE space_id = $1) AS session_count`,
    [spaceId],
  );
  return spaceSummaryOut({ ...updated.rows[0], my_role: space.my_role, ...counts.rows[0] });
}

async function removeMember(client, uid, spaceId, targetUid) {
  const space = await requireMember(client, uid, spaceId);
  const isSelf = targetUid === uid;
  if (!isSelf && space.my_role !== 'host') {
    throw new ApiError(403, 'FORBIDDEN', 'Chỉ chủ phòng mới được mời thành viên rời phòng.');
  }
  const memberRes = await client.query(
    'SELECT role FROM space_members WHERE space_id = $1 AND user_uid = $2',
    [spaceId, targetUid],
  );
  if (!memberRes.rowCount) {
    throw new ApiError(404, 'MEMBER_NOT_FOUND', 'Thành viên không có trong phòng.');
  }
  if (memberRes.rows[0].role === 'host') {
    const others = await client.query(
      `SELECT COUNT(*)::int AS cnt FROM space_members WHERE space_id = $1 AND user_uid <> $2`,
      [spaceId, targetUid],
    );
    const otherHosts = await client.query(
      `SELECT COUNT(*)::int AS cnt FROM space_members
        WHERE space_id = $1 AND user_uid <> $2 AND role = 'host'`,
      [spaceId, targetUid],
    );
    if (others.rows[0].cnt > 0 && otherHosts.rows[0].cnt === 0) {
      throw new ApiError(
        409,
        'LAST_HOST',
        'Bạn là chủ phòng duy nhất. Hãy lưu trữ phòng hoặc xóa thành viên trước khi rời.',
      );
    }
    if (others.rows[0].cnt === 0) {
      await client.query('DELETE FROM spaces WHERE id = $1', [spaceId]);
      return;
    }
  }
  await client.query('DELETE FROM space_members WHERE space_id = $1 AND user_uid = $2', [spaceId, targetUid]);
}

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
    `SELECT p.id, ss.id AS "sessionId", s.name AS "spaceName", ss.title,
    ss.is_closed AS "isClosed", p.visibility FROM space_posts p
    JOIN space_sessions ss ON ss.id=p.session_id
    JOIN spaces s ON s.id=ss.space_id
    JOIN space_members m ON m.space_id=s.id AND m.user_uid=p.author_uid
    WHERE p.author_uid=$1 AND p.source_note_id=$2 AND NOT p.is_deleted AND p.visibility IS NOT NULL
    ORDER BY ss.is_closed, ss.created_at DESC`,
    [uid, noteId],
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
  const postsRes = await db.query(
    `SELECT p.*, u.display_name AS author_name, u.email AS author_email,
            EXISTS (SELECT 1 FROM space_post_votes v WHERE v.post_id = p.id AND v.user_uid = $2) AS voted_by_me,
            (SELECT COUNT(*)::int FROM space_post_comments c WHERE c.post_id = p.id AND NOT c.is_deleted) AS comment_count
       FROM session_sources p
       JOIN users u ON u.uid = p.author_uid
      WHERE p.session_id = $1 AND p.is_deleted = FALSE
      ORDER BY p.created_at ASC`,
    [sessionId, uid],
  );
  return {
    session: {
      id: ss.id,
      spaceId: ss.space_id,
      title: ss.title,
      masterMarkdown: ss.master_markdown,
      review: ss.review,
      masterUpdatedAt: ms(ss.master_updated_at),
      isClosed: Boolean(ss.is_closed),
      closedAt: ms(ss.closed_at),
      createdAt: ms(ss.created_at),
      updatedAt: ms(ss.updated_at),
      isArchived: ss.is_archived,
      isLocked: ss.is_locked,
    },
    spaceName: ss.space_name,
    myRole: ss.my_role,
    members: members.rows,
    notebook: await ownNotebook(db, uid, sessionId),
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
    masterUpdatedAt: ms(updated.master_updated_at),
    isClosed: Boolean(updated.is_closed),
    closedAt: ms(updated.closed_at),
    createdAt: ms(updated.created_at),
    updatedAt: ms(updated.updated_at),
    isArchived: ss.is_archived,
    isLocked: ss.is_locked,
  };
}

async function createPost(client, uid, sessionId, { title, content, sourceNoteId }) {
  const ss = await requireSessionMember(client, uid, sessionId);
  assertWritableSpace(ss);
  if (ss.is_closed) {
    throw new ApiError(403, 'SESSION_CLOSED', 'Buổi này đã đóng, không thể thả thêm thẻ mới.');
  }
  await client.query('SELECT id FROM space_sessions WHERE id=$1 FOR UPDATE', [sessionId]);
  const prior = await client.query(
    'SELECT 1 FROM space_posts WHERE session_id=$1 AND author_uid=$2 AND NOT is_deleted',
    [sessionId, uid],
  );
  if (prior.rowCount) throw new ApiError(409, 'USE_NOTEBOOK', 'Mở ghi chú cá nhân của buổi để chỉnh sửa.');
  const res = await client.query(
    `INSERT INTO space_posts (id, session_id, author_uid, title, content, source_note_id)
     VALUES ($1, $2, $3, $4, $5, $6) RETURNING *`,
    [randomUUID(), sessionId, uid, title, content, sourceNoteId ?? null],
  );
  await client.query('UPDATE space_sessions SET updated_at = NOW() WHERE id = $1', [sessionId]);
  await client.query('UPDATE spaces SET updated_at = NOW() WHERE id = $1', [ss.space_id]);
  const userRes = await client.query('SELECT display_name, email FROM users WHERE uid = $1', [uid]);
  return postOut({
    ...res.rows[0],
    author_name: userRes.rows[0]?.display_name,
    author_email: userRes.rows[0]?.email,
    voted_by_me: false,
    comment_count: 0,
  });
}

async function requirePostMember(db, uid, postId) {
  const res = await db.query(
    `SELECT p.*, ss.space_id, ss.title AS session_title, s.is_archived, s.is_locked, sm.role AS my_role
       FROM session_sources p
       JOIN space_sessions ss ON ss.id = p.session_id
       JOIN spaces s ON s.id = ss.space_id
       JOIN space_members sm ON sm.space_id = s.id AND sm.user_uid = $2
      WHERE p.id = $1 AND p.is_deleted = FALSE AND p.visibility IS DISTINCT FROM 'ai'`,
    [postId, uid],
  );
  if (!res.rowCount) throw postNotFound();
  return res.rows[0];
}

async function deletePost(client, uid, postId) {
  const post = await requirePostMember(client, uid, postId);
  if (post.author_uid !== uid && post.my_role !== 'host') {
    throw new ApiError(403, 'FORBIDDEN', 'Chỉ tác giả hoặc chủ phòng mới được xóa thẻ này.');
  }
  await client.query('UPDATE space_posts SET is_deleted = TRUE, updated_at = NOW() WHERE id = $1', [postId]);
}

async function toggleVote(client, uid, postId) {
  const post = await requirePostMember(client, uid, postId);
  assertWritableSpace(post);
  if (post.visibility) throw postNotFound();
  const removed = await client.query('DELETE FROM space_post_votes WHERE post_id = $1 AND user_uid = $2', [
    postId,
    uid,
  ]);
  let voted = false;
  if (!removed.rowCount) {
    await client.query(
      'INSERT INTO space_post_votes (post_id, user_uid) VALUES ($1, $2) ON CONFLICT DO NOTHING',
      [postId, uid],
    );
    voted = true;
  }
  const updated = await client.query(
    `UPDATE space_posts
        SET upvote_count = (SELECT COUNT(*)::int FROM space_post_votes WHERE post_id = $1)
      WHERE id = $1
      RETURNING upvote_count`,
    [postId],
  );
  return { voted, upvoteCount: Number(updated.rows[0].upvote_count) };
}

async function listComments(db, uid, postId) {
  await requirePostMember(db, uid, postId);
  const res = await db.query(
    `SELECT c.*, u.display_name AS author_name, u.email AS author_email
       FROM space_post_comments c
       JOIN users u ON u.uid = c.author_uid
      WHERE c.post_id = $1 AND NOT c.is_deleted
      ORDER BY c.created_at ASC`,
    [postId],
  );
  return { comments: res.rows.map(commentOut) };
}

async function createComment(client, uid, postId, { content }) {
  const post = await requirePostMember(client, uid, postId);
  assertWritableSpace(post);
  const res = await client.query(
    `INSERT INTO space_post_comments (id, post_id, author_uid, content)
     VALUES ($1, $2, $3, $4) RETURNING *`,
    [randomUUID(), postId, uid, content],
  );
  const userRes = await client.query('SELECT display_name, email FROM users WHERE uid = $1', [uid]);
  return commentOut({
    ...res.rows[0],
    author_name: userRes.rows[0]?.display_name,
    author_email: userRes.rows[0]?.email,
  });
}

async function forkPost(client, uid, postId) {
  const post = await requirePostMember(client, uid, postId);
  await lockAccount(client, uid);
  const noteId = randomUUID();
  const title = post.title || post.session_title;
  const hash = contentHash(title, post.content);
  const res = await client.query(
    `INSERT INTO notes (id, owner_uid, title, content, content_hash, version, server_seq, forked_from_post_id)
     VALUES ($1, $2, $3, $4, $5, 1, nextval('sync_seq_global'), $6)
     RETURNING id, title, server_seq`,
    [noteId, uid, title, post.content, hash, post.id],
  );
  const row = res.rows[0];
  return { noteId: row.id, title: row.title, serverSeq: Number(row.server_seq) };
}

async function forkSessionMaster(client, uid, sessionId) {
  const ss = await requireSessionMember(client, uid, sessionId);
  const content = (ss.master_markdown || '').trim();
  if (!content) {
    throw new ApiError(400, 'MASTER_EMPTY', 'Buổi này chưa có bản tổng hợp chuẩn để lưu.');
  }
  await lockAccount(client, uid);
  const noteId = randomUUID();
  const title = `${ss.title} (Bản tổng hợp)`;
  const hash = contentHash(title, ss.master_markdown);
  const res = await client.query(
    `INSERT INTO notes (id, owner_uid, title, content, content_hash, version, server_seq)
     VALUES ($1, $2, $3, $4, $5, 1, nextval('sync_seq_global'))
     RETURNING id, title, server_seq`,
    [noteId, uid, title, ss.master_markdown, hash],
  );
  const row = res.rows[0];
  return { noteId: row.id, title: row.title, serverSeq: Number(row.server_seq) };
}

// Tìm phòng chứa đối tượng bị báo cáo, đồng thời kiểm tra người báo cáo là thành viên phòng đó.
const REPORT_TARGET = {
  space: `SELECT s.id AS space_id FROM spaces s
            JOIN space_members sm ON sm.space_id = s.id AND sm.user_uid = $2
           WHERE s.id = $1`,
  post: `SELECT ss.space_id FROM space_posts p
           JOIN space_sessions ss ON ss.id = p.session_id
           JOIN space_members sm ON sm.space_id = ss.space_id AND sm.user_uid = $2
          WHERE p.id = $1 AND NOT p.is_deleted`,
  comment: `SELECT ss.space_id FROM space_post_comments c
              JOIN space_posts p ON p.id = c.post_id
              JOIN space_sessions ss ON ss.id = p.session_id
              JOIN space_members sm ON sm.space_id = ss.space_id AND sm.user_uid = $2
             WHERE c.id = $1 AND NOT c.is_deleted`,
};

async function createReport(client, uid, { targetType, targetId, reason }) {
  const found = await client.query(REPORT_TARGET[targetType], [targetId, uid]);
  if (!found.rowCount) throw new ApiError(404, 'TARGET_NOT_FOUND', 'Không tìm thấy nội dung cần báo cáo.');
  // Mỗi người chỉ có một báo cáo đang chờ cho cùng một nội dung: báo lại thì trả báo cáo cũ.
  const inserted = await client.query(
    `INSERT INTO content_reports (id, reporter_uid, space_id, target_type, target_id, reason)
     VALUES ($1, $2, $3, $4, $5, $6)
     ON CONFLICT (reporter_uid, target_type, target_id) WHERE status = 'pending' DO NOTHING
     RETURNING id, target_type, target_id, status, created_at`,
    [randomUUID(), uid, found.rows[0].space_id, targetType, targetId, reason],
  );
  const r =
    inserted.rows[0] ??
    (
      await client.query(
        `SELECT id, target_type, target_id, status, created_at FROM content_reports
          WHERE reporter_uid = $1 AND target_type = $2 AND target_id = $3 AND status = 'pending'`,
        [uid, targetType, targetId],
      )
    ).rows[0];
  return {
    id: r.id,
    targetType: r.target_type,
    targetId: r.target_id,
    status: r.status,
    createdAt: ms(r.created_at),
  };
}

module.exports = {
  JOIN_CODE_ALPHABET,
  normalizeJoinCode,
  memberNames,
  setNotebook,
  noteSessions,
  listSpaces,
  createSpace,
  joinSpace,
  getSpace,
  updateSpace,
  removeMember,
  createSession,
  getSession,
  updateSession,
  updateSessionMaster,
  createPost,
  deletePost,
  toggleVote,
  listComments,
  createComment,
  forkPost,
  forkSessionMaster,
  createReport,
};
