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
  // Khóa ký access token. Tạo bằng: node -e "console.log(require('crypto').randomBytes(48).toString('base64url'))"
  JWT_SECRET: z.string().trim().default(''),
  ACCESS_TOKEN_TTL_SECONDS: z.coerce.number().int().min(60).max(86400).default(900),
  REFRESH_TOKEN_TTL_DAYS: z.coerce.number().int().min(1).max(365).default(30),
  DB_POOL_MAX: z.coerce.number().int().min(1).max(50).default(10),
  GEMINI_API_KEY: z.string().trim().default(''),
  // Các khóa xoay vòng, cách nhau bởi dấu phẩy, mỗi khóa một project Google (hạn mức tính theo project).
  GEMINI_API_KEYS: z.string().trim().default(''),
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

  // ----- Đăng nhập bằng mã email (SMTP) -----
  // Gmail: SMTP_HOST=smtp.gmail.com, SMTP_PORT=587, SMTP_USER=<gmail>, SMTP_PASS=<App Password 16 ký tự>.
  // Không đặt SMTP_HOST: máy dev in mã ra console; production thì tắt đăng nhập bằng email.
  SMTP_HOST: z.string().trim().default(''),
  SMTP_PORT: z.coerce.number().int().min(1).max(65535).default(587),
  // true = TLS ngay từ đầu (cổng 465). Mặc định: tự chọn theo cổng.
  SMTP_SECURE: z.enum(['true', 'false', '']).default(''),
  SMTP_USER: z.string().trim().default(''),
  SMTP_PASS: z.string().default(''),
  // Người gửi hiển thị, vd. "NoteCraft <notecraft.nhom31@gmail.com>". Trống = SMTP_USER.
  MAIL_FROM: z.string().trim().default(''),
  // Khóa HMAC cho mã đăng nhập (≥ 32 ký tự). Trống = suy ra từ JWT_SECRET.
  EMAIL_CODE_SECRET: z.string().trim().default(''),

  // ----- Web Admin -----
  // Email được tự gán role = 'admin' khi đăng nhập Google (cách nhau bởi dấu phẩy). Chỉ nâng quyền, không hạ.
  ADMIN_EMAILS: z.string().trim().default(''),
  // Origin được gọi API từ trình duyệt (vd. Web Admin chạy riêng ở http://localhost:5173). Trống = tắt CORS.
  CORS_ORIGINS: z.string().trim().default(''),
  // Thư mục bản build Web Admin (vite build) để phục vụ tại /admin. Trống = tự tìm ../web-admin/dist.
  // Đặt "off" để không phục vụ (vd. Web Admin đã deploy riêng trên CDN).
  ADMIN_WEB_DIR: z.string().trim().default(''),
  // Múi giờ chia ngày cho biểu đồ thống kê.
  STATS_TIMEZONE: z
    .string()
    .trim()
    .default('Asia/Ho_Chi_Minh')
    .refine((tz) => {
      try {
        new Intl.DateTimeFormat('en-US', { timeZone: tz });
        return true;
      } catch {
        return false;
      }
    }, 'múi giờ IANA không hợp lệ'),

  // ----- Agentic Harness -----
  AGENT_MAX_STEPS: z.coerce.number().int().min(1).max(10).default(5),

  // ----- Tác vụ nền (dọn Thùng rác 30 ngày, phiên hết hạn, nhật ký AI cũ) -----
  // TODO(infra): khi chạy nhiều bản server, đặt false ở các bản phụ và chạy "npm run jobs:once" bằng cron.
  BACKGROUND_JOBS: boolFromEnv(true),
  AI_LOG_RETENTION_DAYS: z.coerce.number().int().min(7).max(3650).default(180),
});

const csv = (raw) =>
  raw
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean);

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
    googleClientIds: csv(data.GOOGLE_CLIENT_IDS),
    jwtSecret: data.JWT_SECRET || null,
    accessTtlSeconds: data.ACCESS_TOKEN_TTL_SECONDS,
    refreshTtlDays: data.REFRESH_TOKEN_TTL_DAYS,
    dbPoolMax: data.DB_POOL_MAX,
    gemini: {
      apiKey: data.GEMINI_API_KEY,
      apiKeys: csv(data.GEMINI_API_KEYS),
      backupKey: data.GEMINI_BACKUP_KEY,
      model: data.NOTECRAFT_PRIMARY_MODEL || data.GEMINI_MODEL || 'gemini-3.5-flash-lite',
      fallback: data.GEMINI_FALLBACK_MODEL,
      limits: data.GEMINI_RPM,
    },
    smtp: {
      host: data.SMTP_HOST,
      port: data.SMTP_PORT,
      secure: data.SMTP_SECURE === '' ? undefined : data.SMTP_SECURE === 'true',
      user: data.SMTP_USER,
      pass: data.SMTP_PASS,
      from: data.MAIL_FROM,
    },
    emailCodeSecret: data.EMAIL_CODE_SECRET || null,
    adminEmails: csv(data.ADMIN_EMAILS).map((email) => email.toLowerCase()),
    corsOrigins: csv(data.CORS_ORIGINS).map((origin) => origin.replace(/\/+$/, '')),
    adminWebDir: data.ADMIN_WEB_DIR,
    statsTimezone: data.STATS_TIMEZONE,
    agentMaxSteps: data.AGENT_MAX_STEPS,
    backgroundJobs: data.BACKGROUND_JOBS,
    aiLogRetentionDays: data.AI_LOG_RETENTION_DAYS,
  };
}

module.exports = { loadEnv };
