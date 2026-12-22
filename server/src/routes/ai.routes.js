const express = require('express');
const limits = require('../config/limits');
const { requireUser, limitRequests } = require('../middleware/access');
const { validate, requireJson } = require('../middleware/validate');
const { aiSchemas } = require('../schemas/ai.schema');
const { checkFormula } = require('../services/formula-check');

function aiRoutes(
  gemini,
  { tokens, usageLog, perMinute = limits.ai.perUidPerMinute, perIp = limits.ai.perIp } = {},
) {
  const routes = express.Router();
  const guards = [limitRequests(perIp)];
  if (!gemini.mock) {
    guards.push(
      requireUser(tokens?.verifyAccess),
      limitRequests(perMinute, (req) => req.uid),
    );
  }
  const parse = express.json({ limit: limits.ai.bodyLimit, inflate: false });
  const actions = require('../services/prompts');
  for (const [name, schema] of Object.entries(aiSchemas)) {
    routes.post('/' + name, guards, parse, requireJson, validate(schema), async (req, res) => {
      const body = req.valid.body;
      // Ghi nhật ký vào ai_usage_logs (Web Admin: biểu đồ tải AI, tỉ lệ lỗi 429/504, tài khoản spam).
      const started = Date.now();
      const meta = {};
      const log = (statusCode, errorCode = null) =>
        usageLog?.({
          uid: req.uid ?? null,
          action: name,
          model: meta.model ?? gemini.model,
          statusCode,
          errorCode,
          latencyMs: Date.now() - started,
        });
      try {
        if (name === 'check') {
          // Trả JSON nhiều trường (đọc lại chữ viết + đánh giá ý nghĩa); `corrected` giữ cho app bản cũ.
          res.json(await checkFormula(gemini, body, meta));
        } else {
          const { prompt, output } = actions[name](body);
          res.json({ [output]: await gemini.generate(prompt, body.history, meta) });
        }
        log(200);
      } catch (err) {
        log(err.status ?? 500, err.code ?? 'INTERNAL_ERROR');
        throw err;
      }
    });
  }

  return routes;
}

module.exports = { aiRoutes };
