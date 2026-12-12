const express = require('express');
const { randomUUID } = require('node:crypto');
const helmet = require('helmet');
const { aiRoutes } = require('./routes/ai');
const { ApiError, handleError } = require('./middleware/errors');

function createApp(gemini, options) {
  const app = express();
  app.disable('x-powered-by');
  app.use(helmet());
  app.use((req, res, next) => {
    req.id = randomUUID();
    const start = Date.now();
    res.set({ 'X-Request-Id': req.id, 'Cache-Control': 'no-store' });
    res.on('finish', () => console.log(req.id, req.method, req.route?.path || '-', res.statusCode, Date.now() - start, 'ms'));
    next();
  });

  // Gộp các lần kiểm tra đồng thời và tránh gọi Google liên tục từ /health.
  let cached, expires = 0;
  app.locals.checkModel = () => {
    if (!cached || Date.now() >= expires) {
      expires = Date.now() + 30000;
      cached = Promise.resolve().then(() => gemini.check()).catch(() => ({ ok: false }));
    }
    return cached;
  };
  app.get('/api/health', async (req, res) => {
    const status = await app.locals.checkModel();
    res.json({
      ok: true, name: 'NoteCraft', model: gemini.model, mock: gemini.mock,
      authRequired: !gemini.mock, gemini: !gemini.mock && status.ok === true,
    });
  });
  app.use('/api', aiRoutes(gemini, options));
  app.use((req, res, next) => next(new ApiError(404, 'NOT_FOUND', 'Không tìm thấy API')));
  app.use(handleError);
  return app;
}

module.exports = { createApp };
