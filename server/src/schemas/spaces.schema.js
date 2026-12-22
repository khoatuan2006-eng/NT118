const { z } = require('zod');

const spaceParams = z.strictObject({ spaceId: z.uuid() });
const memberParams = z.strictObject({ spaceId: z.uuid(), userUid: z.string().min(1).max(128) });
const sessionParams = z.strictObject({ sessionId: z.uuid() });
const postParams = z.strictObject({ postId: z.uuid() });

const createSpaceBody = z.strictObject({
  name: z.string().trim().min(1, 'Tên phòng không được để trống.').max(160),
  description: z.string().trim().max(500).default(''),
});

const updateSpaceBody = z
  .strictObject({
    name: z.string().trim().min(1, 'Tên phòng không được để trống.').max(160).optional(),
    description: z.string().trim().max(500).optional(),
    isArchived: z.boolean().optional(),
  })
  .refine((v) => v.name !== undefined || v.description !== undefined || v.isArchived !== undefined, {
    message: 'Cần ít nhất một trường để cập nhật.',
  });

const joinSpaceBody = z.strictObject({
  joinCode: z
    .string()
    .trim()
    .toUpperCase()
    .min(4, 'Mã phòng tối thiểu 4 ký tự.')
    .max(12, 'Mã phòng tối đa 12 ký tự.'),
});

const createSessionBody = z.strictObject({
  title: z.string().trim().min(1, 'Tên buổi không được để trống.').max(240),
});

const updateSessionBody = z.strictObject({
  isClosed: z.boolean(),
});

const updateMasterBody = z.strictObject({
  masterMarkdown: z.string().max(40000),
  readVersions: z.record(z.uuid(), z.string().max(40)).optional(),
  readIds: z.array(z.uuid()).max(150).optional(),
  review: require('../services/session-review').review.optional(),
});

const createPostBody = z.strictObject({
  sourceNoteId: z.uuid().optional(),
  title: z.string().trim().max(300).default(''),
  content: z.string().trim().min(1, 'Nội dung thẻ không được để trống.').max(20000),
});

const createCommentBody = z.strictObject({
  content: z.string().trim().min(1, 'Nội dung bình luận không được để trống.').max(2000),
});

const createReportBody = z.strictObject({
  targetType: z.enum(['space', 'post', 'comment']),
  targetId: z.uuid(),
  reason: z.string().trim().min(3, 'Hãy nêu ngắn gọn lý do báo cáo.').max(500),
});

const spaceFolderBody = z.strictObject({
  folderId: z.uuid().nullish(),
});

module.exports = {
  noteParams: z.strictObject({ noteId: z.uuid() }),
  notebookBody: z.strictObject({
    noteId: z.uuid().nullish(),
    visibility: z.enum(['private', 'room', 'ai']).default('private'),
    previousId: z.uuid().optional(),
  }),
  spaceFolderBody,
  spaceParams,
  memberParams,
  sessionParams,
  postParams,
  createSpaceBody,
  updateSpaceBody,
  joinSpaceBody,
  createSessionBody,
  updateSessionBody,
  updateMasterBody,
  createPostBody,
  createCommentBody,
  createReportBody,
};
