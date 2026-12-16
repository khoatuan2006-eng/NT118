const express = require('express');
const { z } = require('zod');
const { requireUser, limitRequests } = require('../middleware/access');
const { ApiError } = require('../middleware/errors');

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
    routes.post('/' + name, guards, parse, async (req, res) => {
      if (!req.is('application/json'))
        throw new ApiError(415, 'UNSUPPORTED_MEDIA', 'Hãy gửi application/json.');
      const body = schema.safeParse(req.body);
      if (!body.success) {
        const issue = body.error.issues[0];
        const field = issue.path.join('.') || 'body';
        const hint = issue.code === 'too_big' ? ' vượt giới hạn ' + issue.maximum : ' không hợp lệ';
        throw new ApiError(400, 'INVALID_INPUT', 'Trường "' + field + '"' + hint);
      }
      const { prompt, output } = actions[name](body.data);
      res.json({ [output]: await gemini.generate(prompt, body.data.history) });
    });
  }
  return routes;
}

module.exports = { aiRoutes };
