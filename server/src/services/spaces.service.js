const { randomUUID, randomInt } = require('node:crypto');
const { ApiError } = require('../errors');
const limits = require('../config/limits');
const { lockAccount } = require('./locks');
const { contentHash } = require('./sync.service');
const { decodeCursor, page, ms } = require('./paging');

/**
 * Phòng ghi chú nhóm: Phòng → Buổi học/họp (kèm Bản tổng hợp chuẩn) → Thẻ ghi chú → 👍 / Hỏi đáp.
 *
 * Quyền:
 * - Chủ phòng (owner, cũng là host): mọi việc, kể cả lưu trữ phòng và đổi vai trò thành viên.
 * - Host: tạo/sửa/xóa buổi, sửa Bản tổng hợp chuẩn, gỡ thẻ/bình luận, mời ra khỏi phòng (trừ host khác).
 * - Thành viên: thả thẻ, 👍, hỏi đáp, Fork thẻ về sổ riêng, báo cáo vi phạm, sửa/xóa nội dung của mình.
 * Người không phải thành viên luôn nhận 404 (không lộ phòng có tồn tại hay không).
 * Phòng bị Admin khóa (is_locked) hoặc chủ phòng lưu trữ (is_archived) chỉ còn xem được.
 *
 * Mọi hàm ghi nhận `client` đang ở trong transaction.
 */

// Bỏ 0/O và 1/I để đọc mã qua loa/viết lên bảng không bị nhầm. 32^6 ≈ 1 tỉ mã.
const JOIN_CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const JOIN_CODE_LENGTH = 6;
const PHOTO_NAME = /[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.jpg/g;

// ---------- Lỗi ----------

const spaceNotFound = () =>
  new ApiError(404, 'SPACE_NOT_FOUND', 'Không tìm thấy phòng hoặc bạn không còn là thành viên.');
const sessionNotFound = () => new ApiError(404, 'SESSION_NOT_FOUND', 'Không tìm thấy buổi học/họp.');
const postNotFound = () => new ApiError(404, 'POST_NOT_FOUND', 'Không tìm thấy thẻ ghi chú.');
const commentNotFound = () => new ApiError(404, 'COMMENT_NOT_FOUND', 'Không tìm thấy bình luận.');
const hostOnly = () =>
  new ApiError(403, 'HOST_ONLY', 'Chỉ chủ phòng hoặc người điều phối (host) mới làm được việc này.');
const ownerOnly = () => new ApiError(403, 'OWNER_ONLY', 'Chỉ chủ phòng mới làm được việc này.');

function assertWritable(space) {
  if (space.is_locked) {
    throw new ApiError(403, 'SPACE_LOCKED', 'Phòng đã bị quản trị viên khóa nên chỉ xem được.');
  }
  if (space.is_archived) throw new ApiError(409, 'SPACE_ARCHIVED', 'Phòng đã được lưu trữ nên chỉ xem được.');
}

const isHost = (row) => row.my_role === 'host';

// ---------- Mã vào phòng ----------

function newJoinCode() {
  let code = '';
  for (let i = 0; i < JOIN_CODE_LENGTH; i++) code += JOIN_CODE_ALPHABET[randomInt(JOIN_CODE_ALPHABET.length)];
  return code;
}

/** Người dùng có thể gõ thường, có dấu cách hoặc gạch ngang: "abc-123" → "ABC123". */
const normalizeJoinCode = (raw) => raw.toUpperCase().replace(/[\s-]/g, '');

/** Chạy fn(code) trong SAVEPOINT, trùng mã (rất hiếm) thì sinh mã khác. */
async function withFreshJoinCode(client, fn) {
  for (let attempt = 1; ; attempt++) {
    await client.query('SAVEPOINT join_code');
    try {
      const result = await fn(newJoinCode());
      await client.query('RELEASE SAVEPOINT join_code');
      return result;
    } catch (err) {
      await client.query('ROLLBACK TO SAVEPOINT join_code');
      if (err.code !== '23505' || err.constraint !== 'uq_spaces_join_code' || attempt >= 10) throw err;
    }
  }
}

// ---------- Định dạng trả về ----------

const person = (uid, displayName, photoUrl) => (uid ? { uid, displayName, photoUrl } : null);

function spaceOut(r) {
  return {
    id: r.id,
    name: r.name,
    description: r.description,
    joinCode: r.join_code,
    ownerUid: r.owner_uid,
    myRole: r.my_role,
    isOwner: r.is_owner,
    isArchived: r.is_archived,
    isLocked: r.is_locked,
    lockedReason: r.is_locked ? r.locked_reason : null,
    memberCount: r.member_count,
    sessionCount: r.session_count,
    lastActivityAt: ms(r.last_activity_at),
    createdAt: ms(r.created_at),
    updatedAt: ms(r.updated_at),
  };
}

function sessionOut(r, { withMaster = false } = {}) {
  return {
    id: r.id,
    spaceId: r.space_id,
    title: r.title,
    createdBy: person(r.creator_uid, r.creator_name, r.creator_photo),
    postCount: r.post_count ?? undefined,
    hasMaster: r.has_master ?? r.master_markdown?.length > 0,
    master: withMaster
      ? {
          markdown: r.master_markdown,
          version: r.master_version,
          updatedAt: ms(r.master_updated_at),
          updatedBy: person(r.master_uid, r.master_name, r.master_photo),
        }
      : undefined,
    masterUpdatedAt: ms(r.master_updated_at),
    createdAt: ms(r.created_at),
    updatedAt: ms(r.updated_at),
  };
}

function postOut(r, uid) {
  return {
    id: r.id,
    sessionId: r.session_id,
    author: person(r.author_uid, r.author_name, r.author_photo),
    title: r.title,
    content: r.content,
    upvoteCount: r.upvote_count,
    votedByMe: Boolean(r.voted),
    commentCount: r.comment_count ?? 0,
    mine: r.author_uid === uid,
    createdAt: ms(r.created_at),
    updatedAt: ms(r.updated_at),
  };
}

function commentOut(r, uid) {
  return {
    id: r.id,
    postId: r.post_id,
    author: person(r.author_uid, r.author_name, r.author_photo),
    content: r.content,
    mine: r.author_uid === uid,
    createdAt: ms(r.created_at),
  };
}

// ---------- Truy vấn phòng ----------

const SPACE_SELECT = `
  SELECT s.*, m.role AS my_role, (s.owner_uid = m.user_uid) AS is_owner,
         (SELECT COUNT(*)::int FROM space_members x WHERE x.space_id = s.id) AS member_count,
         (SELECT COUNT(*)::int FROM space_sessions x WHERE x.space_id = s.id) AS session_count,
         GREATEST(s.updated_at,
                  (SELECT MAX(x.updated_at) FROM space_sessions x WHERE x.space_id = s.id),
                  (SELECT MAX(p.created_at) FROM space_posts p JOIN space_sessions x ON x.id = p.session_id
                    WHERE x.space_id = s.id)) AS last_activity_at
    FROM spaces s JOIN space_members m ON m.space_id = s.id AND m.user_uid = $1`;

/** Phòng mà uid là thành viên, khóa dòng khi cần ghi. Không phải thành viên → 404. */
async function memberSpace(db, uid, spaceId, { forUpdate = false } = {}) {
  const res = await db.query(
    `SELECT s.*, m.role AS my_role, (s.owner_uid = m.user_uid) AS is_owner
       FROM spaces s JOIN space_members m ON m.space_id = s.id AND m.user_uid = $2
      WHERE s.id = $1 ${forUpdate ? 'FOR UPDATE OF s' : ''}`,
    [spaceId, uid],
  );
  if (!res.rowCount) throw spaceNotFound();
  return res.rows[0];
}

async function listSpaces(db, uid, { archived } = {}) {
  const args = [uid];
  const filter = archived === undefined ? '' : `WHERE s.is_archived = $${args.push(archived)}`;
  const res = await db.query(
    `${SPACE_SELECT} ${filter} ORDER BY last_activity_at DESC, s.id LIMIT 200`,
    args,
  );
  return { spaces: res.rows.map(spaceOut) };
}

async function getSpace(db, uid, spaceId) {
  const res = await db.query(`${SPACE_SELECT} WHERE s.id = $2`, [uid, spaceId]);
  if (!res.rowCount) throw spaceNotFound();
  const members = await db.query(
    `SELECT m.user_uid, m.role, m.joined_at, u.display_name, u.photo_url, (m.user_uid = s.owner_uid) AS is_owner
       FROM space_members m JOIN users u ON u.uid = m.user_uid JOIN spaces s ON s.id = m.space_id
      WHERE m.space_id = $1
      ORDER BY is_owner DESC, (m.role = 'host') DESC, m.joined_at`,
    [spaceId],
  );
  return {
    ...spaceOut(res.rows[0]),
    members: members.rows.map((m) => ({
      uid: m.user_uid,
      displayName: m.display_name,
      photoUrl: m.photo_url,
      role: m.role,
      isOwner: m.is_owner,
      joinedAt: ms(m.joined_at),
    })),
  };
}

async function createSpace(client, uid, { name, description }) {
  // Khóa theo tài khoản để hai yêu cầu tạo phòng cùng lúc không vượt giới hạn số phòng.
  await client.query('SELECT pg_advisory_xact_lock(hashtext($1))', [`spaces:${uid}`]);
  const owned = await client.query(
    'SELECT COUNT(*)::int AS n FROM spaces WHERE owner_uid = $1 AND is_archived = FALSE',
    [uid],
  );
  if (owned.rows[0].n >= limits.spaces.maxOwned) {
    throw new ApiError(
      409,
      'SPACE_LIMIT',
      `Mỗi tài khoản chỉ mở tối đa ${limits.spaces.maxOwned} phòng. Hãy lưu trữ bớt phòng cũ.`,
    );
  }
  const id = randomUUID();
  await withFreshJoinCode(client, (code) =>
    client.query(
      'INSERT INTO spaces (id, owner_uid, name, description, join_code) VALUES ($1, $2, $3, $4, $5)',
      [id, uid, name, description, code],
    ),
  );
  await client.query("INSERT INTO space_members (space_id, user_uid, role) VALUES ($1, $2, 'host')", [
    id,
    uid,
  ]);
  return getSpace(client, uid, id);
}

/** Vào phòng bằng mã. Trả { spaceId, joined } (joined=false nếu đã là thành viên). */
async function joinSpace(client, uid, joinCode) {
  const res = await client.query('SELECT * FROM spaces WHERE join_code = $1 FOR UPDATE', [
    normalizeJoinCode(joinCode),
  ]);
  const space = res.rows[0];
  if (!space) throw new ApiError(404, 'INVALID_JOIN_CODE', 'Mã phòng không đúng hoặc đã được đổi.');
  const member = await client.query('SELECT 1 FROM space_members WHERE space_id = $1 AND user_uid = $2', [
    space.id,
    uid,
  ]);
  if (member.rowCount) return { spaceId: space.id, joined: false };
  assertWritable(space);
  const count = await client.query('SELECT COUNT(*)::int AS n FROM space_members WHERE space_id = $1', [
    space.id,
  ]);
  if (count.rows[0].n >= limits.spaces.maxMembers) {
    throw new ApiError(409, 'SPACE_FULL', 'Phòng đã đủ số thành viên tối đa.');
  }
  await client.query("INSERT INTO space_members (space_id, user_uid, role) VALUES ($1, $2, 'member')", [
    space.id,
    uid,
  ]);
  return { spaceId: space.id, joined: true };
}

async function updateSpace(client, uid, spaceId, patch) {
  const space = await memberSpace(client, uid, spaceId, { forUpdate: true });
  if (!isHost(space)) throw hostOnly();
  if ('archived' in patch && !space.is_owner) throw ownerOnly();
  if (space.is_locked) assertWritable(space);
  const archived = patch.archived ?? space.is_archived;
  const editsContent = 'name' in patch || 'description' in patch || patch.regenerateJoinCode;
  // Phòng đang lưu trữ và vẫn giữ lưu trữ thì không sửa nội dung (muốn sửa thì gửi kèm archived: false).
  if (space.is_archived && archived && editsContent) assertWritable(space);

  await client.query(
    `UPDATE spaces SET name = $2, description = $3, is_archived = $4, updated_at = NOW() WHERE id = $1`,
    [spaceId, patch.name ?? space.name, patch.description ?? space.description, archived],
  );
  if (patch.regenerateJoinCode) {
    await withFreshJoinCode(client, (code) =>
      client.query('UPDATE spaces SET join_code = $2 WHERE id = $1', [spaceId, code]),
    );
  }
  return getSpace(client, uid, spaceId);
}

/** DELETE /spaces/:id = lưu trữ phòng (chỉ chủ phòng). Dữ liệu giữ nguyên, phòng chỉ còn xem được. */
async function archiveSpace(client, uid, spaceId) {
  const space = await memberSpace(client, uid, spaceId, { forUpdate: true });
  if (!space.is_owner) throw ownerOnly();
  await client.query('UPDATE spaces SET is_archived = TRUE, updated_at = NOW() WHERE id = $1', [spaceId]);
  return getSpace(client, uid, spaceId);
}

/** Host mời một thành viên ra khỏi phòng, hoặc thành viên tự rời (targetUid = chính mình). */
async function removeMember(client, uid, spaceId, targetUid) {
  const space = await memberSpace(client, uid, spaceId, { forUpdate: true });
  if (targetUid === uid) {
    if (space.is_owner) {
      throw new ApiError(422, 'OWNER_CANNOT_LEAVE', 'Chủ phòng không thể rời phòng. Hãy lưu trữ phòng.');
    }
  } else {
    if (!isHost(space)) throw hostOnly();
    const target = await client.query(
      'SELECT role FROM space_members WHERE space_id = $1 AND user_uid = $2',
      [spaceId, targetUid],
    );
    if (!target.rowCount) throw new ApiError(404, 'MEMBER_NOT_FOUND', 'Người này không ở trong phòng.');
    if (targetUid === space.owner_uid)
      throw new ApiError(422, 'CANNOT_REMOVE_OWNER', 'Không thể mời chủ phòng ra.');
    if (target.rows[0].role === 'host' && !space.is_owner) throw ownerOnly();
  }
  await client.query('DELETE FROM space_members WHERE space_id = $1 AND user_uid = $2', [spaceId, targetUid]);
}

/** Chủ phòng đổi vai trò thành viên (host = người điều phối, vd. trợ giảng / thư ký cuộc họp). */
async function setMemberRole(client, uid, spaceId, targetUid, role) {
  const space = await memberSpace(client, uid, spaceId, { forUpdate: true });
  if (!space.is_owner) throw ownerOnly();
  if (targetUid === space.owner_uid) {
    throw new ApiError(422, 'CANNOT_CHANGE_OWNER', 'Không thể đổi vai trò của chủ phòng.');
  }
  const res = await client.query('UPDATE space_members SET role = $3 WHERE space_id = $1 AND user_uid = $2', [
    spaceId,
    targetUid,
    role,
  ]);
  if (!res.rowCount) throw new ApiError(404, 'MEMBER_NOT_FOUND', 'Người này không ở trong phòng.');
  return getSpace(client, uid, spaceId);
}

// ---------- Buổi học / họp ----------

const SESSION_SELECT = `
  SELECT ss.*, s.name AS space_name, s.owner_uid AS space_owner, s.is_archived, s.is_locked, m.role AS my_role,
         cu.uid AS creator_uid, cu.display_name AS creator_name, cu.photo_url AS creator_photo,
         mu.uid AS master_uid, mu.display_name AS master_name, mu.photo_url AS master_photo
    FROM space_sessions ss
    JOIN spaces s ON s.id = ss.space_id
    JOIN space_members m ON m.space_id = s.id AND m.user_uid = $2
    LEFT JOIN users cu ON cu.uid = ss.created_by
    LEFT JOIN users mu ON mu.uid = ss.master_updated_by`;

async function memberSession(db, uid, sessionId, { forUpdate = false } = {}) {
  const res = await db.query(`${SESSION_SELECT} WHERE ss.id = $1 ${forUpdate ? 'FOR UPDATE OF ss' : ''}`, [
    sessionId,
    uid,
  ]);
  if (!res.rowCount) throw sessionNotFound();
  return res.rows[0];
}

const spaceBrief = (r) => ({
  id: r.space_id,
  name: r.space_name,
  myRole: r.my_role,
  isArchived: r.is_archived,
  isLocked: r.is_locked,
});

async function listSessions(db, uid, spaceId, { cursor, limit }) {
  await memberSpace(db, uid, spaceId);
  const args = [spaceId];
  let after = '';
  const key = decodeCursor(cursor, 'sessions', 2);
  if (key)
    after = `AND (ss.created_at, ss.id) < ($${args.push(key[0])}::timestamptz, $${args.push(key[1])}::uuid)`;
  const res = await db.query(
    `SELECT ss.id, ss.space_id, ss.title, ss.master_version, ss.master_updated_at, ss.created_at, ss.updated_at,
            length(ss.master_markdown) > 0 AS has_master, ss.created_at::text AS k0,
            cu.uid AS creator_uid, cu.display_name AS creator_name, cu.photo_url AS creator_photo,
            (SELECT COUNT(*)::int FROM space_posts p WHERE p.session_id = ss.id AND p.is_deleted = FALSE) AS post_count
       FROM space_sessions ss LEFT JOIN users cu ON cu.uid = ss.created_by
      WHERE ss.space_id = $1 ${after}
      ORDER BY ss.created_at DESC, ss.id DESC LIMIT $${args.push(limit + 1)}`,
    args,
  );
  return page(
    res.rows,
    limit,
    'sessions',
    (r) => [r.k0, r.id],
    (r) => sessionOut(r),
  );
}

async function getSession(db, uid, sessionId) {
  const row = await memberSession(db, uid, sessionId);
  const count = await db.query(
    'SELECT COUNT(*)::int AS n FROM space_posts WHERE session_id = $1 AND is_deleted = FALSE',
    [sessionId],
  );
  return {
    ...sessionOut({ ...row, post_count: count.rows[0].n }, { withMaster: true }),
    space: spaceBrief(row),
  };
}

async function createSession(client, uid, spaceId, { title }) {
  const space = await memberSpace(client, uid, spaceId, { forUpdate: true });
  if (!isHost(space)) throw hostOnly();
  assertWritable(space);
  const id = randomUUID();
  await client.query('INSERT INTO space_sessions (id, space_id, created_by, title) VALUES ($1, $2, $3, $4)', [
    id,
    spaceId,
    uid,
    title,
  ]);
  return getSession(client, uid, id);
}

async function hostSession(client, uid, sessionId) {
  const row = await memberSession(client, uid, sessionId, { forUpdate: true });
  if (!isHost(row)) throw hostOnly();
  assertWritable(row);
  return row;
}

async function updateSession(client, uid, sessionId, { title }) {
  await hostSession(client, uid, sessionId);
  await client.query('UPDATE space_sessions SET title = $2, updated_at = NOW() WHERE id = $1', [
    sessionId,
    title,
  ]);
  return getSession(client, uid, sessionId);
}

/** Xóa hẳn một buổi cùng các thẻ của nó. Ghi chú đã Fork về sổ riêng vẫn còn (chỉ mất liên kết). */
async function deleteSession(client, uid, sessionId) {
  await hostSession(client, uid, sessionId);
  await client.query('DELETE FROM space_sessions WHERE id = $1', [sessionId]);
}

/** Sửa Bản tổng hợp chuẩn. expected = version trong If-Match (null = không kiểm tra). */
async function updateMaster(client, uid, sessionId, expected, { markdown }) {
  const row = await hostSession(client, uid, sessionId);
  if (expected !== null && expected !== row.master_version) {
    throw new ApiError(409, 'VERSION_CONFLICT', 'Bản tổng hợp vừa được host khác sửa. Hãy tải lại.', {
      current: sessionOut(row, { withMaster: true }).master,
    });
  }
  if (markdown !== row.master_markdown) {
    await client.query(
      `UPDATE space_sessions SET master_markdown = $2, master_version = master_version + 1,
              master_updated_by = $3, master_updated_at = NOW(), updated_at = NOW()
        WHERE id = $1`,
      [sessionId, markdown, uid],
    );
  }
  return (await getSession(client, uid, sessionId)).master;
}

// ---------- Thẻ ghi chú ----------

const POST_SELECT = `
  SELECT p.*, ss.space_id, ss.title AS session_title, s.name AS space_name, s.owner_uid AS space_owner,
         s.is_archived, s.is_locked, m.role AS my_role,
         u.display_name AS author_name, u.photo_url AS author_photo
    FROM space_posts p
    JOIN space_sessions ss ON ss.id = p.session_id
    JOIN spaces s ON s.id = ss.space_id
    JOIN space_members m ON m.space_id = s.id AND m.user_uid = $2
    JOIN users u ON u.uid = p.author_uid`;

async function memberPost(db, uid, postId, { forUpdate = false } = {}) {
  const res = await db.query(
    `${POST_SELECT} WHERE p.id = $1 AND p.is_deleted = FALSE ${forUpdate ? 'FOR UPDATE OF p' : ''}`,
    [postId, uid],
  );
  if (!res.rowCount) throw postNotFound();
  return res.rows[0];
}

/** top: nhiều 👍 trước (thẻ chất lượng nổi lên đầu); new: mới thả trước. */
async function listPosts(db, uid, sessionId, { sort, cursor, limit }) {
  await memberSession(db, uid, sessionId);
  const top = sort === 'top';
  const order = top ? 'p.upvote_count DESC, p.created_at DESC, p.id DESC' : 'p.created_at DESC, p.id DESC';
  const args = [sessionId, uid];
  let after = '';
  const k = decodeCursor(cursor, `posts-${sort}`, top ? 3 : 2);
  if (k && top) {
    after = `AND (p.upvote_count, p.created_at, p.id) <
             ($${args.push(k[0])}::int, $${args.push(k[1])}::timestamptz, $${args.push(k[2])}::uuid)`;
  } else if (k) {
    after = `AND (p.created_at, p.id) < ($${args.push(k[0])}::timestamptz, $${args.push(k[1])}::uuid)`;
  }
  const res = await db.query(
    `SELECT p.*, u.display_name AS author_name, u.photo_url AS author_photo, p.created_at::text AS k1,
            EXISTS (SELECT 1 FROM space_post_votes v WHERE v.post_id = p.id AND v.user_uid = $2) AS voted,
            (SELECT COUNT(*)::int FROM space_post_comments c WHERE c.post_id = p.id AND c.is_deleted = FALSE)
              AS comment_count
       FROM space_posts p JOIN users u ON u.uid = p.author_uid
      WHERE p.session_id = $1 AND p.is_deleted = FALSE ${after}
      ORDER BY ${order} LIMIT $${args.push(limit + 1)}`,
    args,
  );
  return page(
    res.rows,
    limit,
    `posts-${sort}`,
    (r) => (top ? [r.upvote_count, r.k1, r.id] : [r.k1, r.id]),
    (r) => postOut(r, uid),
  );
}

async function postWithCounts(db, uid, postId) {
  const res = await db.query(
    `SELECT p.*, u.display_name AS author_name, u.photo_url AS author_photo,
            EXISTS (SELECT 1 FROM space_post_votes v WHERE v.post_id = p.id AND v.user_uid = $2) AS voted,
            (SELECT COUNT(*)::int FROM space_post_comments c WHERE c.post_id = p.id AND c.is_deleted = FALSE)
              AS comment_count
       FROM space_posts p JOIN users u ON u.uid = p.author_uid WHERE p.id = $1`,
    [postId, uid],
  );
  return postOut(res.rows[0], uid);
}

async function createPost(client, uid, sessionId, { title, content }) {
  const session = await memberSession(client, uid, sessionId);
  assertWritable(session);
  const id = randomUUID();
  await client.query(
    'INSERT INTO space_posts (id, session_id, author_uid, title, content) VALUES ($1, $2, $3, $4, $5)',
    [id, sessionId, uid, title, content],
  );
  return postWithCounts(client, uid, id);
}

async function updatePost(client, uid, postId, patch) {
  const post = await memberPost(client, uid, postId, { forUpdate: true });
  if (post.author_uid !== uid) throw new ApiError(403, 'NOT_AUTHOR', 'Chỉ người viết mới sửa được thẻ này.');
  assertWritable(post);
  await client.query('UPDATE space_posts SET title = $2, content = $3, updated_at = NOW() WHERE id = $1', [
    postId,
    patch.title ?? post.title,
    patch.content ?? post.content,
  ]);
  return postWithCounts(client, uid, postId);
}

/** Người viết tự gỡ, hoặc host gỡ thẻ khỏi buổi (xóa mềm). */
async function deletePost(client, uid, postId) {
  const post = await memberPost(client, uid, postId, { forUpdate: true });
  if (post.author_uid !== uid && !isHost(post)) {
    throw new ApiError(403, 'NOT_AUTHOR', 'Chỉ người viết hoặc host mới gỡ được thẻ này.');
  }
  assertWritable(post);
  await client.query(
    'UPDATE space_posts SET is_deleted = TRUE, deleted_at = NOW(), deleted_by = $2 WHERE id = $1',
    [postId, uid],
  );
}

/** Bật/tắt 👍. desired = undefined thì đảo trạng thái hiện tại. Không tự 👍 thẻ của mình. */
async function votePost(client, uid, postId, desired) {
  const post = await memberPost(client, uid, postId, { forUpdate: true });
  assertWritable(post);
  if (post.author_uid === uid) {
    throw new ApiError(422, 'CANNOT_VOTE_OWN_POST', 'Không thể tự 👍 thẻ của mình.');
  }
  const existing = await client.query('SELECT 1 FROM space_post_votes WHERE post_id = $1 AND user_uid = $2', [
    postId,
    uid,
  ]);
  const voted = desired ?? !existing.rowCount;
  if (voted && !existing.rowCount) {
    await client.query('INSERT INTO space_post_votes (post_id, user_uid) VALUES ($1, $2)', [postId, uid]);
  } else if (!voted && existing.rowCount) {
    await client.query('DELETE FROM space_post_votes WHERE post_id = $1 AND user_uid = $2', [postId, uid]);
  }
  // Đếm lại thay vì +1/-1: dòng thẻ đang bị khóa FOR UPDATE nên con số luôn khớp bảng votes.
  const res = await client.query(
    `UPDATE space_posts SET upvote_count = (SELECT COUNT(*) FROM space_post_votes WHERE post_id = $1)
      WHERE id = $1 RETURNING upvote_count`,
    [postId],
  );
  return { postId, voted, upvoteCount: res.rows[0].upvote_count };
}

// ---------- Hỏi đáp ----------

async function listComments(db, uid, postId, { cursor, limit }) {
  await memberPost(db, uid, postId);
  const args = [postId];
  let after = '';
  const key = decodeCursor(cursor, 'comments', 2);
  if (key)
    after = `AND (c.created_at, c.id) > ($${args.push(key[0])}::timestamptz, $${args.push(key[1])}::uuid)`;
  const res = await db.query(
    `SELECT c.*, c.created_at::text AS k0, u.display_name AS author_name, u.photo_url AS author_photo
       FROM space_post_comments c JOIN users u ON u.uid = c.author_uid
      WHERE c.post_id = $1 AND c.is_deleted = FALSE ${after}
      ORDER BY c.created_at, c.id LIMIT $${args.push(limit + 1)}`,
    args,
  );
  return page(
    res.rows,
    limit,
    'comments',
    (r) => [r.k0, r.id],
    (r) => commentOut(r, uid),
  );
}

async function createComment(client, uid, postId, { content }) {
  const post = await memberPost(client, uid, postId);
  assertWritable(post);
  const id = randomUUID();
  const res = await client.query(
    `INSERT INTO space_post_comments (id, post_id, author_uid, content) VALUES ($1, $2, $3, $4)
     RETURNING *, (SELECT display_name FROM users WHERE uid = $3) AS author_name,
                  (SELECT photo_url FROM users WHERE uid = $3) AS author_photo`,
    [id, postId, uid, content],
  );
  return commentOut(res.rows[0], uid);
}

async function deleteComment(client, uid, commentId) {
  const res = await client.query(
    `SELECT c.author_uid, s.is_archived, s.is_locked, m.role AS my_role
       FROM space_post_comments c
       JOIN space_posts p ON p.id = c.post_id
       JOIN space_sessions ss ON ss.id = p.session_id
       JOIN spaces s ON s.id = ss.space_id
       JOIN space_members m ON m.space_id = s.id AND m.user_uid = $2
      WHERE c.id = $1 AND c.is_deleted = FALSE
      FOR UPDATE OF c`,
    [commentId, uid],
  );
  const row = res.rows[0];
  if (!row) throw commentNotFound();
  if (row.author_uid !== uid && !isHost(row)) {
    throw new ApiError(403, 'NOT_AUTHOR', 'Chỉ người viết hoặc host mới gỡ được bình luận này.');
  }
  assertWritable(row);
  await client.query(
    'UPDATE space_post_comments SET is_deleted = TRUE, deleted_at = NOW(), deleted_by = $2 WHERE id = $1',
    [commentId, uid],
  );
}

// ---------- Fork thẻ về sổ riêng ----------

/**
 * Sao chép một thẻ thành ghi chú cá nhân (bảng notes) của người fork. Ghi chú mới có server_seq
 * nên điện thoại nhận được ở lần /sync kế tiếp. Ảnh trong thẻ được sao sang tài khoản người fork để
 * ghi chú vẫn xem được ảnh khi thẻ gốc bị gỡ hoặc người fork rời phòng.
 */
async function forkPost(client, uid, postId, { folderId }) {
  const post = await memberPost(client, uid, postId);
  if (post.is_locked) {
    throw new ApiError(403, 'SPACE_LOCKED', 'Phòng đã bị quản trị viên khóa nên không Fork được thẻ.');
  }
  await lockAccount(client, uid);
  if (folderId) {
    const folder = await client.query(
      'SELECT 1 FROM folders WHERE id = $1 AND owner_uid = $2 AND is_deleted = FALSE',
      [folderId, uid],
    );
    if (!folder.rowCount) throw new ApiError(404, 'FOLDER_NOT_FOUND', 'Không tìm thấy thư mục.');
  }

  const names = [...new Set(post.content.match(PHOTO_NAME) || [])];
  if (names.length && post.author_uid !== uid) {
    await client.query(
      `INSERT INTO photos (owner_uid, name, bytes, size_bytes)
       SELECT $1, name, bytes, size_bytes FROM photos WHERE owner_uid = $2 AND name = ANY($3::text[])
       ON CONFLICT DO NOTHING`,
      [uid, post.author_uid, names],
    );
  }

  const title = (post.title.trim() || 'Thẻ ghi chú từ phòng nhóm').slice(0, 500);
  const source = `${post.author_name || 'thành viên'} · ${post.space_name} › ${post.session_title}`;
  const content = `${post.content}\n\n---\n> Fork từ thẻ của ${source}`;
  const id = randomUUID();
  const res = await client.query(
    `INSERT INTO notes (id, owner_uid, title, content, content_hash, folder_id, forked_from_post_id)
     VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING *`,
    [id, uid, title, content, contentHash(title, content), folderId, postId],
  );
  const r = res.rows[0];
  return {
    id: r.id,
    folderId: r.folder_id,
    title: r.title,
    content: r.content,
    pinned: r.is_pinned,
    reminderAt: ms(r.reminder_at),
    createdAt: ms(r.created_at),
    updatedAt: ms(r.updated_at),
    deleted: false,
    conflictOf: null,
    forkedFromPostId: r.forked_from_post_id,
    version: Number(r.version),
  };
}

// ---------- Báo cáo vi phạm ----------

const TARGET_SPACE = {
  space: `SELECT s.id AS space_id FROM spaces s
            JOIN space_members m ON m.space_id = s.id AND m.user_uid = $2 WHERE s.id = $1`,
  post: `SELECT ss.space_id FROM space_posts p
           JOIN space_sessions ss ON ss.id = p.session_id
           JOIN space_members m ON m.space_id = ss.space_id AND m.user_uid = $2
          WHERE p.id = $1 AND p.is_deleted = FALSE`,
  comment: `SELECT ss.space_id FROM space_post_comments c
              JOIN space_posts p ON p.id = c.post_id
              JOIN space_sessions ss ON ss.id = p.session_id
              JOIN space_members m ON m.space_id = ss.space_id AND m.user_uid = $2
             WHERE c.id = $1 AND c.is_deleted = FALSE`,
};

const reportOut = (r) => ({
  id: r.id,
  targetType: r.target_type,
  targetId: r.target_id,
  reason: r.reason,
  status: r.status,
  createdAt: ms(r.created_at),
});

/** Gửi báo cáo. Gửi lại khi báo cáo cũ còn chờ duyệt thì trả báo cáo cũ (created = false). */
async function createReport(client, uid, { targetType, targetId, reason }) {
  const found = await client.query(TARGET_SPACE[targetType], [targetId, uid]);
  if (!found.rowCount) {
    throw new ApiError(404, 'TARGET_NOT_FOUND', 'Không tìm thấy nội dung cần báo cáo.');
  }
  const inserted = await client.query(
    `INSERT INTO content_reports (id, reporter_uid, space_id, target_type, target_id, reason)
     VALUES ($1, $2, $3, $4, $5, $6)
     ON CONFLICT (reporter_uid, target_type, target_id) WHERE status = 'pending' DO NOTHING
     RETURNING *`,
    [randomUUID(), uid, found.rows[0].space_id, targetType, targetId, reason],
  );
  if (inserted.rowCount) return { report: reportOut(inserted.rows[0]), created: true };
  const existing = await client.query(
    `SELECT * FROM content_reports
      WHERE reporter_uid = $1 AND target_type = $2 AND target_id = $3 AND status = 'pending'`,
    [uid, targetType, targetId],
  );
  return { report: reportOut(existing.rows[0]), created: false };
}

module.exports = {
  JOIN_CODE_ALPHABET,
  JOIN_CODE_LENGTH,
  PHOTO_NAME,
  normalizeJoinCode,
  listSpaces,
  getSpace,
  createSpace,
  joinSpace,
  updateSpace,
  archiveSpace,
  removeMember,
  setMemberRole,
  listSessions,
  getSession,
  createSession,
  updateSession,
  deleteSession,
  updateMaster,
  listPosts,
  createPost,
  updatePost,
  deletePost,
  votePost,
  listComments,
  createComment,
  deleteComment,
  forkPost,
  createReport,
};
