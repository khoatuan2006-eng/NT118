const { z } = require('zod');

/** Schema cho Phòng nhóm: /api/v1/spaces, /sessions, /posts, /comments, /reports. */
const uuid = z.uuid();
const nonEmpty = (obj) => Object.keys(obj).length > 0;
const notBlank = (s) => s.trim().length > 0;
const limit = z.coerce.number().int().min(1).max(100).default(20);
const cursor = z.string().max(500).optional();

const spaceName = z.string().trim().min(1).max(120);
const description = z.string().trim().max(2000);
const sessionTitle = z.string().trim().min(1).max(200);
const postTitle = z.string().trim().max(300);
const postContent = z.string().max(20_000).refine(notBlank);

const createSpaceSchema = z.strictObject({ name: spaceName, description: description.default('') });

const updateSpaceSchema = z
  .strictObject({
    name: spaceName.optional(),
    description: description.optional(),
    archived: z.boolean().optional(),
    regenerateJoinCode: z.literal(true).optional(),
  })
  .refine(nonEmpty);

const joinSchema = z.strictObject({ joinCode: z.string().trim().min(6).max(12) });

const listSpacesQuery = z.strictObject({
  archived: z
    .enum(['true', 'false'])
    .transform((v) => v === 'true')
    .optional(),
});

const spaceParams = z.strictObject({ spaceId: uuid });
const memberParams = z.strictObject({ spaceId: uuid, userUid: z.string().min(1).max(128) });
const memberRoleSchema = z.strictObject({ role: z.enum(['host', 'member']) });

const sessionParams = z.strictObject({ sessionId: uuid });
const sessionSchema = z.strictObject({ title: sessionTitle });
const masterSchema = z.strictObject({ markdown: z.string().max(100_000) });

const postParams = z.strictObject({ postId: uuid });
const commentParams = z.strictObject({ commentId: uuid });
const pageQuery = z.strictObject({ cursor, limit });
const listPostsQuery = z.strictObject({ sort: z.enum(['top', 'new']).default('top'), cursor, limit });
const createPostSchema = z.strictObject({ title: postTitle.default(''), content: postContent });
const updatePostSchema = z
  .strictObject({ title: postTitle.optional(), content: postContent.optional() })
  .refine(nonEmpty);
const voteSchema = z.strictObject({ voted: z.boolean().optional() });
const commentSchema = z.strictObject({ content: z.string().trim().min(1).max(4000) });
const forkSchema = z.strictObject({ folderId: uuid.nullable().default(null) });

const reportSchema = z.strictObject({
  targetType: z.enum(['space', 'post', 'comment']),
  targetId: uuid,
  reason: z.string().trim().min(3).max(1000),
});

module.exports = {
  createSpaceSchema,
  updateSpaceSchema,
  joinSchema,
  listSpacesQuery,
  spaceParams,
  memberParams,
  memberRoleSchema,
  sessionParams,
  sessionSchema,
  masterSchema,
  postParams,
  commentParams,
  pageQuery,
  listPostsQuery,
  createPostSchema,
  updatePostSchema,
  voteSchema,
  commentSchema,
  forkSchema,
  reportSchema,
};
