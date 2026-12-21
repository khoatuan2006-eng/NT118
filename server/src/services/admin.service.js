/**
 * Nghiệp vụ Web Admin (/api/v1/admin/*).
 *
 * Quyền riêng tư: KHÔNG có hàm nào đọc nội dung ghi chú cá nhân (notes.title/content). Admin chỉ thấy số
 * liệu thống kê của sổ cá nhân; nội dung chỉ hiện với thẻ/bình luận/phòng đang bị báo cáo vi phạm.
 * Mọi thao tác thay đổi dữ liệu đều ghi vào admin_audit_logs.
 */

const { audit } = require('./admin/common');
const { overview } = require('./admin/overview');
const { listUsers, getUser, updateUser, revokeUserSessions } = require('./admin/users');
const {
  listSpaces,
  getSpace,
  updateSpace,
  listReports,
  resolveReport,
  reportPhoto,
} = require('./admin/moderation');
const { storageSummary, cleanupOrphanPhotos, purgeTrash } = require('./admin/storage');
const {
  aiUsage,
  quotaStatus,
  listSkills,
  createSkill,
  updateSkill,
  deleteSkill,
} = require('./admin/ai-skills');
const { listAudit } = require('./admin/audit-log');

module.exports = {
  audit,
  overview,
  listUsers,
  getUser,
  updateUser,
  revokeUserSessions,
  listSpaces,
  getSpace,
  updateSpace,
  listReports,
  resolveReport,
  reportPhoto,
  storageSummary,
  cleanupOrphanPhotos,
  purgeTrash,
  aiUsage,
  quotaStatus,
  listSkills,
  createSkill,
  updateSkill,
  deleteSkill,
  listAudit,
};
