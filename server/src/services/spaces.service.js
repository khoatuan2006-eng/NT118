const { randomInt, randomUUID } = require('node:crypto');
const { ApiError } = require('../errors');
const { contentHash } = require('./sync.service');
const { lockAccount } = require('./locks');

/**
 * Nghiệp vụ Phòng học / Phòng họp (Space -> Session -> Post -> Vote / Comment / Fork).
 * Người không phải thành viên phòng luôn nhận 404 (không làm lộ sự tồn tại của phòng).
 * Khi Fork, hàm lấy lockAccount giống REST/sync để server_seq tăng đúng thứ tự commit.
 */

const JOIN_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const ms = (date) => (date ? date.getTime() : null);

const spaceNotFound = () => new ApiError(404, 'SPACE_NOT_FOUND', 'Không tìm thấy phòng.');
const sessionNotFound = () => new ApiError(404, 'SESSION_NOT_FOUND', 'Không tìm thấy buổi.');
const postNotFound = () => new ApiError(404, 'POST_NOT_FOUND', 'Không tìm thấy thẻ ghi chú.');

function generateJoinCode(length = 6) {
  let code = '';
  for (let i = 0; i < length; i++) {
    code += JOIN_ALPHABET[randomInt(0, JOIN_ALPHABET.length)];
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
  await client.query(
    `INSERT INTO space_members (space_id, user_uid, role) VALUES ($1, $2, 'host')`,
    [created.id, uid],
  );
  return spaceSummaryOut({ ...created, my_role: 'host', member_count: 1, session_count: 0 });
}

async function joinSpace(client, uid, { joinCode }) {
  const res = await client.query('SELECT * FROM spaces WHERE upper(join_code) = upper($1)', [joinCode]);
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
            (SELECT COUNT(*)::int FROM space_posts p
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
  await client.query('DELETE FROM space_members WHERE space_id = $1 AND user_uid = $2', [
    spaceId,
    targetUid,
  ]);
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

async function getSession(db, uid, sessionId) {
  const ss = await requireSessionMember(db, uid, sessionId);
  const postsRes = await db.query(
    `SELECT p.*, u.display_name AS author_name, u.email AS author_email,
            EXISTS (SELECT 1 FROM space_post_votes v WHERE v.post_id = p.id AND v.user_uid = $2) AS voted_by_me,
            (SELECT COUNT(*)::int FROM space_post_comments c WHERE c.post_id = p.id) AS comment_count
       FROM space_posts p
       JOIN users u ON u.uid = p.author_uid
      WHERE p.session_id = $1 AND p.is_deleted = FALSE
      ORDER BY p.upvote_count DESC, p.created_at ASC`,
    [sessionId, uid],
  );
  return {
    session: {
      id: ss.id,
      spaceId: ss.space_id,
      title: ss.title,
      masterMarkdown: ss.master_markdown,
      masterUpdatedAt: ms(ss.master_updated_at),
      createdAt: ms(ss.created_at),
      updatedAt: ms(ss.updated_at),
      isArchived: ss.is_archived,
      isLocked: ss.is_locked,
    },
    spaceName: ss.space_name,
    myRole: ss.my_role,
    posts: postsRes.rows.map(postOut),
  };
}

async function updateSessionMaster(client, uid, sessionId, { masterMarkdown }) {
  const ss = await requireSessionMember(client, uid, sessionId);
  assertWritableSpace(ss);
  if (ss.my_role !== 'host') {
    throw new ApiError(403, 'FORBIDDEN', 'Chỉ chủ phòng mới được cập nhật bản tổng hợp chuẩn.');
  }
  const value = masterMarkdown.trim() ? masterMarkdown : null;
  const res = await client.query(
    `UPDATE space_sessions
        SET master_markdown = $2, master_updated_at = NOW(), updated_at = NOW()
      WHERE id = $1 RETURNING *`,
    [sessionId, value],
  );
  await client.query('UPDATE spaces SET updated_at = NOW() WHERE id = $1', [ss.space_id]);
  const updated = res.rows[0];
  return {
    id: updated.id,
    spaceId: updated.space_id,
    title: updated.title,
    masterMarkdown: updated.master_markdown,
    masterUpdatedAt: ms(updated.master_updated_at),
    createdAt: ms(updated.created_at),
    updatedAt: ms(updated.updated_at),
    isArchived: ss.is_archived,
    isLocked: ss.is_locked,
  };
}

async function createPost(client, uid, sessionId, { title, content }) {
  const ss = await requireSessionMember(client, uid, sessionId);
  assertWritableSpace(ss);
  const res = await client.query(
    `INSERT INTO space_posts (id, session_id, author_uid, title, content)
     VALUES ($1, $2, $3, $4, $5) RETURNING *`,
    [randomUUID(), sessionId, uid, title, content],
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
       FROM space_posts p
       JOIN space_sessions ss ON ss.id = p.session_id
       JOIN spaces s ON s.id = ss.space_id
       JOIN space_members sm ON sm.space_id = s.id AND sm.user_uid = $2
      WHERE p.id = $1 AND p.is_deleted = FALSE`,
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
  const removed = await client.query(
    'DELETE FROM space_post_votes WHERE post_id = $1 AND user_uid = $2',
    [postId, uid],
  );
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
      WHERE c.post_id = $1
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

async function createReport(client, uid, { targetType, targetId, reason }) {
  // Đảm bảo người báo cáo thực sự là thành viên có quyền thấy đối tượng đó
  if (targetType === 'space') {
    await requireMember(client, uid, targetId);
  } else if (targetType === 'post') {
    await requirePostMember(client, uid, targetId);
  } else {
    const res = await client.query(
      `SELECT 1 FROM space_post_comments c
         JOIN space_posts p ON p.id = c.post_id
         JOIN space_sessions ss ON ss.id = p.session_id
         JOIN space_members sm ON sm.space_id = ss.space_id AND sm.user_uid = $2
        WHERE c.id = $1`,
      [targetId, uid],
    );
    if (!res.rowCount) throw new ApiError(404, 'COMMENT_NOT_FOUND', 'Không tìm thấy bình luận.');
  }
  const id = randomUUID();
  const res = await client.query(
    `INSERT INTO content_reports (id, reporter_uid, target_type, target_id, reason)
     VALUES ($1, $2, $3, $4, $5)
     RETURNING id, target_type, target_id, status, created_at`,
    [id, uid, targetType, targetId, reason],
  );
  const r = res.rows[0];
  return {
    id: r.id,
    targetType: r.target_type,
    targetId: r.target_id,
    status: r.status,
    createdAt: ms(r.created_at),
  };
}

module.exports = {
  listSpaces,
  createSpace,
  joinSpace,
  getSpace,
  updateSpace,
  removeMember,
  createSession,
  getSession,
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
