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
  HOST: z.string().trim().min(1).optional(),
  TRUST_PROXY: z.string().optional(),
  DATABASE_URL: z.string().trim().optional(),
  DB_SSL: boolFromEnv(false),
  FIREBASE_PROJECT_ID: z.string().trim().optional(),
  FIREBASE_SERVICE_ACCOUNT_PATH: z.string().trim().optional(),
  FIREBASE_SERVICE_ACCOUNT_JSON: z.string().trim().optional(),
  DB_POOL_MAX: z.coerce.number().int().min(1).max(50).default(10),
  GEMINI_API_KEY: z.string().trim().default(''),
  GEMINI_BACKUP_KEY: z.string().trim().default(''),
  NOTECRAFT_PRIMARY_MODEL: z.string().trim().optional(),
  GEMINI_MODEL: z.string().trim().optional(),
  GEMINI_FALLBACK_MODEL: z.string().trim().optional(),
  GEMINI_RPM: z
    .string()
    .default('{}')
    .transform((raw, ctx) => {
      try {
        return JSON.parse(raw);
      } catch {
        ctx.addIssue({ code: 'custom', message: 'phải là JSON, ví dụ {"gemini-3.5-flash-lite":5}' });
        return z.NEVER;
      }
    })
    .pipe(z.record(z.string(), z.number().int().positive())),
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
    host: data.HOST,
    trustProxy: parseTrustProxy(data.TRUST_PROXY, data.TLS_MODE),
    databaseUrl: data.DATABASE_URL || null,
    dbSsl: data.DB_SSL,
    firebaseProjectId: data.FIREBASE_PROJECT_ID || null,
    firebaseServiceAccountPath: data.FIREBASE_SERVICE_ACCOUNT_PATH || null,
    firebaseServiceAccountJson: data.FIREBASE_SERVICE_ACCOUNT_JSON || null,
    dbPoolMax: data.DB_POOL_MAX,
    gemini: {
      apiKey: data.GEMINI_API_KEY,
      backupKey: data.GEMINI_BACKUP_KEY,
      model: data.NOTECRAFT_PRIMARY_MODEL || data.GEMINI_MODEL || 'gemini-3.5-flash-lite',
      fallback: data.GEMINI_FALLBACK_MODEL,
      limits: data.GEMINI_RPM,
    },
  };
}

module.exports = { loadEnv };
