const { z } = require('zod');
const { history } = require('./ai.schema');

const SKILL_SLUG = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

/**
 * POST /api/v1/ai/agent/run
 * - skill: slug của @Skill mẫu (GET /api/v1/ai/skills), vd. "chot-bien-ban-hop".
 * - spaceId / sessionId: phòng và buổi đang mở (Agent dùng cho get_space_digest).
 * - note: ghi chú đang mở trên máy. Gửi kèm nội dung vì bản trên máy có thể mới hơn máy chủ.
 */
const agentRunSchema = z.strictObject({
  message: z.string().trim().min(1).max(4000),
  skill: z.string().trim().max(60).regex(SKILL_SLUG).optional(),
  history,
  spaceId: z.uuid().optional(),
  sessionId: z.uuid().optional(),
  note: z
    .strictObject({
      id: z.uuid().optional(),
      title: z.string().max(500).optional(),
      content: z.string().max(200_000).optional(),
    })
    .nullish(),
});

module.exports = { agentRunSchema, SKILL_SLUG };
