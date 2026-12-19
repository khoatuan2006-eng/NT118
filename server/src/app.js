const express = require('express');
const { randomUUID } = require('node:crypto');
const helmet = require('helmet');
const { aiRoutes } = require('./routes/ai.routes');
const { syncRoutes } = require('./routes/sync.routes');
const { authRoutes } = require('./routes/auth.routes');
const { notesRoutes } = require('./routes/notes.routes');
const { sharesRoutes } = require('./routes/shares.routes');
const { spacesRoutes } = require('./routes/spaces.routes');
const { agentRoutes } = require('./routes/agent.routes');
const { ApiError } = require('./errors');
const { handleError } = require('./middleware/errors');
const { pingDb } = require('./config/db');

function createApp(gemini, options = {}) {
  const app = express();
  app.disable('x-powered-by');
  if (options.trustProxy) {
    app.set('trust proxy', options.trustProxy);
  }
  app.use(helmet());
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

  // API v1 (PostgreSQL + phiên đăng nhập riêng của NoteCraft)
  const v1 = { db: pgDb, tokens: options.tokens, verifyGoogle: options.verifyGoogle };
  app.use('/api/v1', authRoutes({ ...v1, perIp: options.authPerIp, perMinute: options.authPerMinute }));
  app.use('/api/v1', syncRoutes(v1));
  app.use('/api/v1', notesRoutes(v1));
  app.use('/api/v1', sharesRoutes(v1));
  app.use('/api/v1', spacesRoutes(v1));
  const agent = agentRoutes(gemini, { ...v1, executor: options.agentExecutor });
  app.locals.agentExecutor = agent.executor;
  app.use('/api/v1/agent', agent);

  // AI (Gemini): /api/v1/ai/* là đường dẫn chính, /api/* giữ cho app bản cũ. Một router nên chung giới hạn tần suất.
  const ai = aiRoutes(gemini, options);
  app.use('/api/v1/ai', ai);
  app.use('/api', ai);

  app.use((req, res, next) => next(new ApiError(404, 'NOT_FOUND', 'Không tìm thấy API')));
  app.use(handleError);
  return app;
}

module.exports = { createApp };
