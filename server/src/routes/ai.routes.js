const express = require('express');
const limits = require('../config/limits');
const { requireUser, limitRequests } = require('../middleware/access');
const { validate, requireJson } = require('../middleware/validate');
const { aiSchemas } = require('../schemas/ai.schema');

function aiRoutes(gemini, { verify, perMinute = limits.ai.perUidPerMinute, perIp = limits.ai.perIp } = {}) {
  const routes = express.Router();
  const guards = [limitRequests(perIp)];
  if (!gemini.mock) {
    if (typeof verify !== 'function') throw Error('Thiếu bộ xác thực Firebase');
    guards.push(
      requireUser(verify),
      limitRequests(perMinute, (req) => req.uid),
    );
  }
  const parse = express.json({ limit: limits.ai.bodyLimit, inflate: false });
  const actions = require('../services/prompts');
  for (const [name, schema] of Object.entries(aiSchemas)) {
    routes.post('/' + name, guards, parse, requireJson, validate(schema), async (req, res) => {
      const body = req.valid.body;
      const { prompt, output } = actions[name](body);
      res.json({ [output]: await gemini.generate(prompt, body.history) });
    });
  }

  return routes;
}

module.exports = { aiRoutes };
