/**
 * Nghiệp vụ Phòng học / Phòng họp (Space -> Session -> Post -> Vote / Comment / Fork).
 * Người không phải thành viên phòng luôn nhận 404 (không làm lộ sự tồn tại của phòng).
 * Khi Fork, hàm lấy lockAccount giống REST/sync để server_seq tăng đúng thứ tự commit.
 */

const { JOIN_CODE_ALPHABET, normalizeJoinCode } = require('./spaces/common');
const {
  memberNames,
  setNotebook,
  noteSessions,
  noteRooms,
  createSession,
  getSession,
  updateSession,
  updateSessionMaster,
} = require('./spaces/sessions');
const {
  listSpaces,
  createSpace,
  previewInvite,
  joinSpace,
  getSpace,
  updateSpace,
  removeMember,
  listSpaceFolderLinks,
  setSpaceFolderLink,
} = require('./spaces/spaces');
const {
  createPost,
  deletePost,
  toggleVote,
  listComments,
  createComment,
  forkPost,
  forkSessionMaster,
} = require('./spaces/posts');
const { createReport } = require('./spaces/reports');

module.exports = {
  JOIN_CODE_ALPHABET,
  normalizeJoinCode,
  memberNames,
  setNotebook,
  noteSessions,
  noteRooms,
  listSpaces,
  createSpace,
  previewInvite,
  joinSpace,
  getSpace,
  updateSpace,
  removeMember,
  listSpaceFolderLinks,
  setSpaceFolderLink,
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
