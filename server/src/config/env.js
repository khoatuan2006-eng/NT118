const { z } = require('zod');

const boolFromEnv = (fallback) =>
  z
    .union([z.boolean(), z.string()])
    .optional()
    .transform((val) => {
      if (val === undefined || val === '') return fallback;
      if (typeof val === 'boolean') return val;
      return val.toLowerCase() === 'true' || val === '1';
    });

const envSchema = z.object({
  NODE_ENV: z.enum(['development', 'production', 'test']).default('development'),
  PORT: z.coerce.number().int().min(1).max(65535).default(3000),
  TLS_MODE: z.enum(['lan', 'http']).default('lan'),
  TRUST_PROXY: z.string().optional(),
  DATABASE_URL: z.string().trim().optional(),
  DB_SSL: boolFromEnv(false),
  FIREBASE_PROJECT_ID: z.string().trim().optional(),
  FIREBASE_SERVICE_ACCOUNT_PATH: z.string().trim().optional(),
  FIREBASE_SERVICE_ACCOUNT_JSON: z.string().trim().optional(),
});

function parseTrustProxy(raw, tlsMode) {
  if (raw === undefined || raw === '') return tlsMode === 'http' ? 1 : false;
  if (raw === 'true') return 1;
  if (raw === 'false') return false;
  const num = Number(raw);
  return Number.isInteger(num) && num >= 0 ? num : raw;
}

function loadEnv(source = process.env) {
  const parsed = envSchema.safeParse(source);
  if (!parsed.success) {
    const details = parsed.error.issues.map((i) => `${i.path.join('.')}: ${i.message}`).join('; ');
    throw new Error(`Cấu hình biến môi trường không hợp lệ: ${details}`);
  }
  const data = parsed.data;
  return {
    nodeEnv: data.NODE_ENV,
    port: data.PORT,
    tlsMode: data.TLS_MODE,
    trustProxy: parseTrustProxy(data.TRUST_PROXY, data.TLS_MODE),
    databaseUrl: data.DATABASE_URL || null,
    dbSsl: data.DB_SSL,
    firebaseProjectId: data.FIREBASE_PROJECT_ID || null,
    firebaseServiceAccountPath: data.FIREBASE_SERVICE_ACCOUNT_PATH || null,
    firebaseServiceAccountJson: data.FIREBASE_SERVICE_ACCOUNT_JSON || null,
  };
}

module.exports = { loadEnv };
