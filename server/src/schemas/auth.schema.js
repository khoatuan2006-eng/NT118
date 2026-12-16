const { z } = require('zod');

const sessionBodySchema = z.strictObject({
  deviceId: z.string().trim().min(1).max(128).optional(),
});

const logoutBodySchema = z.strictObject({
  revokeAllSessions: z.boolean().default(false),
});

module.exports = { sessionBodySchema, logoutBodySchema };
