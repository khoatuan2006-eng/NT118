/**
 * CORS tối giản cho Web Admin chạy khác origin (vd. Vite http://localhost:5173 hoặc một CDN).
 * Chỉ origin nằm trong CORS_ORIGINS mới được trả header; API dùng Bearer token nên không cần cookie
 * (không bật Access-Control-Allow-Credentials).
 *
 * Khi Web Admin được phục vụ tại /admin trên cùng server thì không cần CORS.
 */
const ALLOW_HEADERS = 'Authorization, Content-Type, If-Match, If-None-Match';
const EXPOSE_HEADERS = 'ETag, Location, Retry-After, X-Request-Id, RateLimit, RateLimit-Policy';

function cors(origins = []) {
  const allowed = new Set(origins);
  return (req, res, next) => {
    const origin = req.get('origin');
    if (!origin || !allowed.has(origin)) return next();
    res.vary('Origin');
    res.set({ 'Access-Control-Allow-Origin': origin, 'Access-Control-Expose-Headers': EXPOSE_HEADERS });
    if (req.method === 'OPTIONS' && req.get('access-control-request-method')) {
      res.set({
        'Access-Control-Allow-Methods': 'GET, POST, PUT, PATCH, DELETE',
        'Access-Control-Allow-Headers': ALLOW_HEADERS,
        'Access-Control-Max-Age': '600',
      });
      return res.status(204).end();
    }
    next();
  };
}

module.exports = { cors };
