const { z } = require('zod');
const { SKILL_SLUG } = require('./agent.schema');

/** Schema cho Web Admin: /api/v1/admin/*. */
const uuid = z.uuid();
const nonEmpty = (obj) => Object.keys(obj).length > 0;
const limit = z.coerce.number().int().min(1).max(100).default(20);
const cursor = z.string().max(500).optional();
const bool = z
  .enum(['true', 'false'])
  .transform((v) => v === 'true')
  .optional();
const day = z.string().regex(/^\d{4}-\d{2}-\d{2}$/, 'YYYY-MM-DD');
const reason = z.string().trim().max(1000).nullable();

const overviewQuery = z.strictObject({
  days: z.enum(['7', '30']).default('7').transform(Number),
});

const listUsersQuery = z.strictObject({
  q: z.string().trim().max(200).optional(),
  role: z.enum(['user', 'admin']).optional(),
  locked: bool,
  cursor,
  limit,
});
const userParams = z.strictObject({ uid: z.string().min(1).max(128) });
const updateUserSchema = z
  .strictObject({
    role: z.enum(['user', 'admin']).optional(),
    locked: z.boolean().optional(),
    lockedReason: reason.optional(),
  })
  .refine(nonEmpty);

const listSpacesQuery = z.strictObject({
  q: z.string().trim().max(200).optional(),
  locked: bool,
  archived: bool,
  cursor,
  limit,
});
const spaceParams = z.strictObject({ spaceId: uuid });
const updateSpaceSchema = z
  .strictObject({
    locked: z.boolean().optional(),
    lockedReason: reason.optional(),
    archived: z.boolean().optional(),
  })
  .refine(nonEmpty);

const listReportsQuery = z.strictObject({
  status: z.enum(['pending', 'resolved', 'dismissed']).default('pending'),
  targetType: z.enum(['space', 'post', 'comment']).optional(),
  spaceId: uuid.optional(),
  cursor,
  limit,
});
const reportParams = z.strictObject({ reportId: uuid });
const reportPhotoParams = z.strictObject({
  reportId: uuid,
  name: z.string().regex(/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.jpg$/),
});
const resolveReportSchema = z
  .strictObject({
    status: z.enum(['resolved', 'dismissed']),
    action: z.enum(['none', 'remove_content', 'lock_space']).optional(),
    note: z.string().trim().max(1000).optional(),
  })
  .refine((b) => b.status === 'resolved' || !b.action || b.action === 'none', {
    message: 'Bỏ qua báo cáo thì action phải là none.',
    path: ['action'],
  });

const cleanupSchema = z.strictObject({
  dryRun: z.boolean().default(true),
  olderThanDays: z.int().min(1).max(365).default(7),
});

const aiUsageQuery = z.strictObject({
  from: day.optional(),
  to: day.optional(),
  action: z.enum(['chat', 'summarize', 'explain', 'check', 'agent_run']).optional(),
});
const quotaQuery = z.strictObject({ check: bool });

const skillParams = z.strictObject({ skillId: uuid });
const skillFields = {
  slug: z.string().trim().min(2).max(60).regex(SKILL_SLUG),
  title: z.string().trim().min(1).max(120),
  description: z.string().trim().max(500),
  promptTemplate: z.string().trim().min(10).max(20_000),
  isActive: z.boolean(),
};
const createSkillSchema = z.strictObject({
  ...skillFields,
  description: skillFields.description.default(''),
  isActive: skillFields.isActive.default(true),
});
const updateSkillSchema = z
  .strictObject({
    slug: skillFields.slug.optional(),
    title: skillFields.title.optional(),
    description: skillFields.description.optional(),
    promptTemplate: skillFields.promptTemplate.optional(),
    isActive: skillFields.isActive.optional(),
  })
  .refine(nonEmpty);

const pageQuery = z.strictObject({ cursor, limit });

module.exports = {
  overviewQuery,
  listUsersQuery,
  userParams,
  updateUserSchema,
  listSpacesQuery,
  spaceParams,
  updateSpaceSchema,
  listReportsQuery,
  reportParams,
  reportPhotoParams,
  resolveReportSchema,
  cleanupSchema,
  aiUsageQuery,
  quotaQuery,
  skillParams,
  createSkillSchema,
  updateSkillSchema,
  pageQuery,
};
