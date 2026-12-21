const { randomUUID } = require('node:crypto');
const { ApiError } = require('../../errors');
const { contentHash } = require('../sync.service');
const { lockAccount } = require('../locks');
const { postNotFound, postOut, commentOut, assertWritableSpace } = require('./common');
const { requireSessionMember } = require('./sessions');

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

module.exports = {
  createPost,
  deletePost,
  toggleVote,
  listComments,
  createComment,
  forkPost,
  forkSessionMaster,
};
