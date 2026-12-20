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
  // Web client ID (OAuth) dùng làm audience khi kiểm tra Google ID token; nhiều ID cách nhau bởi dấu phẩy.
  GOOGLE_CLIENT_IDS: z.string().trim().default(''),
  // Email admin (cách nhau dấu phẩy) và danh sách origin CORS cho Web Admin
  ADMIN_EMAILS: z.string().trim().default(''),
  CORS_ORIGINS: z.string().trim().default(''),
  // Khóa ký access token. Tạo bằng: node -e "console.log(require('crypto').randomBytes(48).toString('base64url'))"
  JWT_SECRET: z.string().trim().default(''),
  ACCESS_TOKEN_TTL_SECONDS: z.coerce.number().int().min(60).max(86400).default(900),
  REFRESH_TOKEN_TTL_DAYS: z.coerce.number().int().min(1).max(365).default(30),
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
    googleClientIds: data.GOOGLE_CLIENT_IDS.split(',')
      .map((id) => id.trim())
      .filter(Boolean),
    adminEmails: data.ADMIN_EMAILS.split(',')
      .map((e) => e.trim().toLowerCase())
      .filter(Boolean),
    corsOrigins: data.CORS_ORIGINS.split(',')
      .map((o) => o.trim().replace(/\/+$/, ''))
      .filter(Boolean),
    jwtSecret: data.JWT_SECRET || null,
    accessTtlSeconds: data.ACCESS_TOKEN_TTL_SECONDS,
    refreshTtlDays: data.REFRESH_TOKEN_TTL_DAYS,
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
