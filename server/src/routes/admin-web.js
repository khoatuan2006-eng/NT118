const fs = require('node:fs');
const path = require('node:path');
const express = require('express');
const helmet = require('helmet');
const { ApiError } = require('../errors');

const SERVER_ROOT = path.resolve(__dirname, '../..');

/**
 * Thư mục bản build Web Admin: '' = tự tìm ../web-admin/dist cạnh thư mục server, 'off' = không phục vụ,
 * còn lại là đường dẫn (tương đối thì tính từ thư mục server).
 */
function resolveAdminWebDir(setting = '') {
  if (setting === 'off') return null;
  return path.resolve(SERVER_ROOT, setting || '../web-admin/dist');
}

/**
 * Phục vụ Web Admin (bản build tĩnh của Vite) tại /admin trên cùng máy chủ API, nên không cần CORS.
 * Web dùng HashRouter (/admin/#/users) nên chỉ cần trả index.html và thư mục assets.
 *
 * Đăng nhập bằng email + mật khẩu (POST /api/v1/auth/admin-login) nên CSP chỉ cho phép tài nguyên cùng origin:
 * không script, iframe hay kết nối ra ngoài. Ảnh avatar Google của người dùng vẫn được hiện.
 */
function adminWeb(setting) {
  const dir = resolveAdminWebDir(setting);
  if (!dir) return null;

  const router = express.Router();
  router.use(
    helmet.contentSecurityPolicy({
      useDefaults: true,
      directives: {
        'script-src': ["'self'"],
        'style-src': ["'self'", "'unsafe-inline'"],
        'connect-src': ["'self'"],
        'form-action': ["'self'"],
        'img-src': ["'self'", 'data:', 'blob:', 'https://*.googleusercontent.com'],
        'frame-ancestors': ["'none'"],
        // Chạy thử qua http://localhost (TLS_MODE=http) thì không được ép tải tài nguyên qua https.
        'upgrade-insecure-requests': null,
      },
    }),
  );

  const indexFile = path.join(dir, 'index.html');
  router.use((req, res, next) => {
    if (fs.existsSync(indexFile)) return next();
    next(
      new ApiError(
        503,
        'ADMIN_WEB_NOT_BUILT',
        'Chưa có bản build Web Admin. Chạy "npm ci && npm run build" trong thư mục web-admin rồi khởi động lại.',
      ),
    );
  });

  router.use(
    express.static(dir, {
      index: 'index.html',
      redirect: true, // /admin -> /admin/ để đường dẫn tương đối ./assets/... đúng chỗ
      dotfiles: 'ignore',
      setHeaders(res, file) {
        // Tên file trong assets/ có mã băm nội dung (Vite) nên cache lâu được; index.html luôn hỏi lại.
        const hashed = file.includes(`${path.sep}assets${path.sep}`);
        res.set('Cache-Control', hashed ? 'public, max-age=31536000, immutable' : 'no-cache');
      },
    }),
  );
  return router;
}

module.exports = { adminWeb, resolveAdminWebDir };
