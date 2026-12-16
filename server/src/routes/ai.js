const express = require('express');
const { z } = require('zod');
const { requireUser, limitRequests } = require('../middleware/access');
const { validate, requireJson } = require('../middleware/validate');

const title = z.string().max(300).trim().optional();
const text = (max) => z.string().max(max).trim().min(1);
const turn = z.strictObject({ role: z.enum(['user', 'model']), text: z.string().max(16000).trim() });
const history = z
  .array(turn)
  .max(20)
  .refine((items) => items.reduce((n, item) => n + item.text.length, 0) <= 40000)
  .transform((items) => items.filter((item) => item.text))
  .default([]);
const schemas = {
  check: z.strictObject({ latex: text(4000), uncertain: z.array(z.string().max(100)).max(60).default([]) }),
  chat: z.strictObject({
    message: text(4000),
    history,
    note: z.strictObject({ title, content: z.string().max(20000).optional() }).nullish(),
  }),
  summarize: z.strictObject({ title, content: text(20000) }),
  explain: z.strictObject({ latex: text(4000), context: z.string().max(200).trim().nullish() }),
};

function aiRoutes(gemini, { verify, perMinute = 12, perIp = 60 } = {}) {
  const routes = express.Router();
  const guards = [limitRequests(perIp)];
  if (!gemini.mock) {
    if (typeof verify !== 'function') throw Error('Thiếu bộ xác thực Firebase');
    guards.push(
      requireUser(verify),
      limitRequests(perMinute, (req) => req.uid),
    );
  }
  const parse = express.json({ limit: '256kb', inflate: false });
  const actions = require('../services/prompts');
  for (const [name, schema] of Object.entries(schemas)) {
    routes.post('/' + name, guards, parse, requireJson, validate(schema), async (req, res) => {
      const body = req.valid.body;
      const { prompt, output } = actions[name](body);
      res.json({ [output]: await gemini.generate(prompt, body.history) });
    });
  }

  return routes;
}

module.exports = { aiRoutes };
