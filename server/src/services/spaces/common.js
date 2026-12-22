const { randomInt } = require('node:crypto');
const { ApiError } = require('../../errors');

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
  linkedFolderId: r.linked_folder_id ?? null,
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
  masterVersion: Number(r.master_version ?? 0),
  masterUpdatedAt: ms(r.master_updated_at),
  myNoteId: r.my_note_id ?? null,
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

module.exports = {
  JOIN_CODE_ALPHABET,
  normalizeJoinCode,
  ms,
  sessionNotFound,
  postNotFound,
  generateJoinCode,
  spaceSummaryOut,
  sessionSummaryOut,
  postOut,
  commentOut,
  requireMember,
  assertWritableSpace,
};
