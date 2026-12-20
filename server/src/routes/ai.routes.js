const express = require('express');
const limits = require('../config/limits');
const { requireUser, limitRequests } = require('../middleware/access');
const { validate, requireJson } = require('../middleware/validate');
const { aiSchemas } = require('../schemas/ai.schema');
const { logAiUsage } = require('../services/ai-logs.service');

function aiRoutes(
  gemini,
  { db = null, tokens, perMinute = limits.ai.perUidPerMinute, perIp = limits.ai.perIp } = {},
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
      const start = Date.now();
      const body = req.valid.body;
      const { prompt, output } = actions[name](body);
      try {
        const result = await gemini.generate(prompt, body.history);
        void logAiUsage(db, {
          userUid: req.uid ?? null,
          action: name,
          model: gemini.model,
          statusCode: 200,
          latencyMs: Date.now() - start,
        });
        res.json({ [output]: result });
      } catch (err) {
        void logAiUsage(db, {
          userUid: req.uid ?? null,
          action: name,
          model: gemini.model,
          statusCode: err.status || 500,
          latencyMs: Date.now() - start,
        });
        throw err;
      }
    });
  }

  return routes;
}

module.exports = { aiRoutes };
