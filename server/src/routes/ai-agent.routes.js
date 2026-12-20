const express = require('express');
const limits = require('../config/limits');
const { requireUser, limitRequests } = require('../middleware/access');
const { validate, requireJson } = require('../middleware/validate');
const { ApiError } = require('../errors');
const { agentRunSchema } = require('../schemas/agent.schema');
const { runAgent } = require('../services/agent.service');

/**
 * Agentic Harness (gắn tại /api/v1/ai):
 *   POST /api/v1/ai/agent/run   chạy vòng lặp Agent gọi công cụ, trả { reply, steps, proposals, model, skill }
 *   GET  /api/v1/ai/skills      danh sách @Skill mẫu đang bật (Admin cấu hình trên Web)
 *
 * Luôn yêu cầu đăng nhập, kể cả khi Gemini ở chế độ thử, vì công cụ đọc dữ liệu riêng của người dùng.
 */
function aiAgentRoutes(gemini, { db, tokens, usageLog, agentMaxSteps = 5, statsTimezone } = {}) {
  const router = express.Router();
  const ready = (req, res, next) => {
    if (!db) return next(new ApiError(503, 'DB_UNAVAILABLE', 'Cơ sở dữ liệu chưa sẵn sàng.'));
    next();
  };
  const guard = [
    limitRequests(limits.agentRun.perIp),
    ready,
    requireUser(tokens?.verifyAccess),
    limitRequests(limits.agentRun.perUidPerMinute, (req) => req.uid),
  ];

  router.post(
    '/agent/run',
    guard,
    express.json({ limit: limits.agentRun.bodyLimit, inflate: false }),
    requireJson,
    validate(agentRunSchema),
    async (req, res) => {
      const started = Date.now();
      const input = req.valid.body;
      try {
        const result = await runAgent({
          db,
          gemini,
          uid: req.uid,
          input,
          maxSteps: agentMaxSteps,
          budgetMs: limits.agentRun.budgetMs,
          maxToolCallsPerStep: limits.agentRun.maxToolCallsPerStep,
          timezone: statsTimezone,
        });
        const { spaceId, ...body } = result;
        res.json(body);
        usageLog?.({
          uid: req.uid,
          spaceId,
          action: 'agent_run',
          skillSlug: result.skill,
          model: result.model,
          toolSteps: result.steps.map(({ tool, ok, ms }) => ({ tool, ok, ms })),
          statusCode: 200,
          errorCode: result.interrupted?.code ?? null,
          latencyMs: Date.now() - started,
        });
      } catch (err) {
        usageLog?.({
          uid: req.uid,
          spaceId: null,
          action: 'agent_run',
          skillSlug: input.skill ?? null,
          statusCode: err.status ?? 500,
          errorCode: err.code ?? 'INTERNAL_ERROR',
          latencyMs: Date.now() - started,
        });
        throw err;
      }
    },
  );

  router.get('/skills', guard, async (req, res) => {
    const found = await db.query(
      `SELECT id, slug, title, description FROM system_skills WHERE is_active = TRUE ORDER BY title`,
    );
    res.json({
      skills: found.rows.map((s) => ({ id: s.id, slug: s.slug, title: s.title, description: s.description })),
    });
  });

  return router;
}

module.exports = { aiAgentRoutes };
