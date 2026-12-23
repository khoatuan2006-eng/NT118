const express = require('express');
const { randomUUID } = require('node:crypto');
const helmet = require('helmet');
const { aiRoutes } = require('./routes/ai.routes');
const { syncRoutes } = require('./routes/sync.routes');
const { authRoutes } = require('./routes/auth.routes');
const { notesRoutes } = require('./routes/notes.routes');
const { sharesRoutes } = require('./routes/shares.routes');
const { agentRoutes } = require('./routes/agent.routes');
const { spacesRoutes } = require('./routes/spaces.routes');
const { aiAgentRoutes } = require('./routes/ai-agent.routes');
const { adminRoutes } = require('./routes/admin.routes');
const { adminWeb } = require('./routes/admin-web');
const { ApiError } = require('./errors');
const { handleError } = require('./middleware/errors');
const { cors } = require('./middleware/cors');
const { pingDb } = require('./config/db');
const { createAccountGuard } = require('./services/accounts');
const { createUsageLogger } = require('./services/ai-usage');

function createApp(gemini, options = {}) {
  const app = express();
  app.disable('x-powered-by');
  if (options.trustProxy) {
    app.set('trust proxy', options.trustProxy);
  }
  app.use(helmet());
  app.get('/join', (req, res) => res.sendFile('join.html', { root: __dirname }));
  app.get('/join.js', (req, res) => res.sendFile('join.js', { root: __dirname }));
  // Web Admin chạy khác origin (Vite dev, CDN) mới cần; phục vụ tại /admin cùng server thì để trống.
  if (options.corsOrigins?.length) app.use(cors(options.corsOrigins));
  app.use((req, res, next) => {
    req.id = randomUUID();
    const start = Date.now();
    res.set({ 'X-Request-Id': req.id, 'Cache-Control': 'no-store' });
    res.on('finish', () =>
      console.log(req.id, req.method, req.route?.path || '-', res.statusCode, Date.now() - start, 'ms'),
    );
    next();
  });

  // Gộp các lần kiểm tra đồng thời và tránh gọi Google liên tục từ /api/health.
  let cached,
    expires = 0;
  app.locals.checkModel = () => {
    if (!cached || Date.now() >= expires) {
      expires = Date.now() + 30000;
      cached = Promise.resolve()
        .then(() => gemini.check())
        .catch(() => ({ ok: false }));
    }
    return cached;
  };

  // Endpoint health kiểm tra PostgreSQL (tách riêng pgPool để không đụng options của dataRoutes)
  const pgDb = options.pgPool ?? null;
  app.get('/health', async (req, res) => {
    const dbStatus = pgDb ? await pingDb(pgDb) : { ok: null };
    const healthy = dbStatus.ok !== false;
    res.status(healthy ? 200 : 503).json({
      ok: healthy,
      name: 'NoteCraft',
      db: dbStatus.ok,
      serverTime: new Date().toISOString(),
    });
  });

  // Giữ nguyên /api/health và /api/ping của nhóm
  app.get('/api/health', async (req, res) => {
    const status = await app.locals.checkModel();
    res.json({
      ok: true,
      name: 'NoteCraft',
      model: gemini.model,
      mock: gemini.mock,
      authRequired: !gemini.mock,
      gemini: !gemini.mock && status.ok === true,
    });
  });
  app.get('/api/ping', (req, res) => res.json({ ok: true, name: 'NoteCraft' }));

  // Mọi API cần đăng nhập đều chặn tài khoản bị Admin khóa (kể cả khi access token chưa hết hạn).
  const accountGuard = pgDb && options.tokens ? createAccountGuard(pgDb) : null;
  const tokens = accountGuard
    ? { ...options.tokens, verifyAccess: accountGuard.wrap(options.tokens.verifyAccess) }
    : options.tokens;
  const usageLog = createUsageLogger(pgDb);
  const statsTimezone = options.statsTimezone ?? 'Asia/Ho_Chi_Minh';

  // API v1 (PostgreSQL + phiên đăng nhập riêng của NoteCraft)
  const v1 = { db: pgDb, tokens, verifyGoogle: options.verifyGoogle };
  app.use(
    '/api/v1',
    authRoutes({
      ...v1,
      perIp: options.authPerIp,
      perMinute: options.authPerMinute,
      adminEmails: options.adminEmails,
      loginThrottles: options.loginThrottles,
      mailer: options.mailer,
      emailCodeSecret: options.emailCodeSecret,
      emailLimits: options.emailLimits,
    }),
  );
  app.use(
    '/api/v1',
    adminRoutes(gemini, { ...v1, statsTimezone, accountGuard, checkModel: app.locals.checkModel }),
  );
  app.use('/api/v1', syncRoutes(v1));
  app.use('/api/v1', notesRoutes(v1));
  app.use('/api/v1', sharesRoutes(v1));
  app.use('/api/v1', spacesRoutes(v1));

  // Subagent (docs/thiet-ke-subagent.md): /api/v1/agent/runs, /outputs, /assigned.
  const agent = agentRoutes(gemini, { ...v1, executor: options.agentExecutor });
  app.locals.agentExecutor = agent.executor;
  app.use('/api/v1/agent', agent);

  // Agentic Harness: /api/v1/ai/agent/run, /api/v1/ai/skills (chỉ bản v1, luôn cần đăng nhập).
  app.use(
    '/api/v1/ai',
    aiAgentRoutes(gemini, { ...v1, usageLog, agentMaxSteps: options.agentMaxSteps, statsTimezone }),
  );

  // AI (Gemini): /api/v1/ai/* là đường dẫn chính, /api/* giữ cho app bản cũ. Một router nên chung giới hạn tần suất.
  const ai = aiRoutes(gemini, { ...options, tokens, usageLog });
  app.use('/api/v1/ai', ai);
  app.use('/api', ai);

  // Web Admin (bản build tĩnh) tại /admin. ADMIN_WEB_DIR=off khi đã deploy Web Admin riêng.
  const web = adminWeb(options.adminWebDir ?? 'off');
  if (web) app.use('/admin', web);

  app.use((req, res, next) => next(new ApiError(404, 'NOT_FOUND', 'Không tìm thấy API')));
  app.use(handleError);
  return app;
}

module.exports = { createApp };
