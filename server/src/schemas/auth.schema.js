const { z } = require('zod');

const googleLoginSchema = z.strictObject({
  idToken: z.string().min(20).max(4096),
  deviceName: z.string().trim().min(1).max(120).optional(),
});

const refreshSchema = z.strictObject({
  refreshToken: z.string().min(20).max(256),
});

const logoutBodySchema = z.strictObject({
  allDevices: z.boolean().default(false),
});

const profileSchema = z.strictObject({
  displayName: z.string().trim().min(1).max(100),
});

module.exports = { googleLoginSchema, refreshSchema, logoutBodySchema, profileSchema };
