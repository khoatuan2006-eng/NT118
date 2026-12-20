const { z } = require('zod');

const uidParams = z.strictObject({ uid: z.string().min(1).max(128) });
const spaceParams = z.strictObject({ spaceId: z.uuid() });
const reportParams = z.strictObject({ reportId: z.uuid() });
const skillParams = z.strictObject({ skillId: z.uuid() });

const listQuery = z.strictObject({
  q: z.string().trim().max(160).optional(),
  limit: z.coerce.number().int().min(1).max(100).default(50),
});

const patchUserBody = z
  .strictObject({
    role: z.enum(['user', 'admin']).optional(),
    isLocked: z.boolean().optional(),
  })
  .refine((v) => v.role !== undefined || v.isLocked !== undefined, {
    message: 'Cần ít nhất một trường để cập nhật.',
  });

const patchSpaceBody = z
  .strictObject({
    isLocked: z.boolean().optional(),
    isArchived: z.boolean().optional(),
  })
  .refine((v) => v.isLocked !== undefined || v.isArchived !== undefined, {
    message: 'Cần ít nhất một trường để cập nhật.',
  });

const reportsQuery = z.strictObject({
  status: z.enum(['pending', 'resolved', 'dismissed']).default('pending'),
  limit: z.coerce.number().int().min(1).max(100).default(50),
});

const patchReportBody = z.strictObject({
  status: z.enum(['resolved', 'dismissed']),
  deleteTarget: z.boolean().default(false),
});

const usageQuery = z.strictObject({
  days: z.coerce.number().int().min(1).max(90).default(7),
});

const createSkillBody = z.strictObject({
  slug: z
    .string()
    .trim()
    .toLowerCase()
    .regex(/^[a-z0-9-]+$/, 'Slug chỉ gồm chữ thường không dấu, số và dấu gạch ngang.')
    .min(2)
    .max(64),
  title: z.string().trim().min(1).max(120),
  description: z.string().trim().max(400).default(''),
  promptTemplate: z.string().trim().min(5).max(4000),
  targetAgent: z.enum(['dieu-phoi', 'hoc-tap', 'kiem-tra', 'thu-ky', 'tong-hop-buoi']).default('dieu-phoi'),
  isActive: z.boolean().default(true),
});

const patchSkillBody = z
  .strictObject({
    title: z.string().trim().min(1).max(120).optional(),
    description: z.string().trim().max(400).optional(),
    promptTemplate: z.string().trim().min(5).max(4000).optional(),
    targetAgent: z.enum(['dieu-phoi', 'hoc-tap', 'kiem-tra', 'thu-ky', 'tong-hop-buoi']).optional(),
    isActive: z.boolean().optional(),
  })
  .refine((v) => Object.keys(v).length > 0, {
    message: 'Cần ít nhất một trường để cập nhật.',
  });

module.exports = {
  uidParams,
  spaceParams,
  reportParams,
  skillParams,
  listQuery,
  patchUserBody,
  patchSpaceBody,
  reportsQuery,
  patchReportBody,
  usageQuery,
  createSkillBody,
  patchSkillBody,
};
