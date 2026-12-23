const os = require('node:os');
const http = require('node:http');
const https = require('node:https');
const fs = require('node:fs');
const path = require('node:path');
const { loadEnv } = require('./config/env');
const { createPool, pingDb } = require('./config/db');
const { scheduleMaintenance } = require('./services/jobs');
const { resolveAdminWebDir } = require('./routes/admin-web');
const { createGoogleVerifier } = require('./auth/google');
const { createTokenService } = require('./auth/tokens');
const { codeSecret } = require('./auth/email-code');
const { createMailer } = require('./services/mailer');
const { createApp } = require('./app');
const { createGemini } = require('./gemini');
const { startDiscovery, DISCOVERY_PORT } = require('./discovery');

/** Liệt kê các địa chỉ IPv4 của laptop để biết điện thoại cần gọi địa chỉ nào. */
function lanAddresses() {
  const result = [];
  for (const [name, list] of Object.entries(os.networkInterfaces())) {
    for (const a of list || []) {
      if (a.family !== 'IPv4' || a.internal) continue;
      let note = '';
      if (a.address.startsWith('192.168.137.'))
        note = '<- laptop đang phát Mobile Hotspot: điện thoại dùng địa chỉ này';
      else if (/vEthernet|WSL|VirtualBox|VMware|OpenVPN|Tailscale/i.test(name)) note = '(mạng ảo, bỏ qua)';
      result.push({ name, address: a.address, note });
    }
  }
  return result;
}

function loadLanTlsCredentials() {
  const keyPath = path.join(__dirname, '../.tls/server.key');
  const certPath = path.join(__dirname, '../.tls/server.pem');
  if (!fs.existsSync(keyPath) || !fs.existsSync(certPath)) {
    throw new Error(
      'Thiếu chứng chỉ LAN trong server/.tls/. Hãy chạy "npm run cert" hoặc đặt TLS_MODE=http trong .env.',
    );
  }
  return {
    key: fs.readFileSync(keyPath),
    cert: fs.readFileSync(certPath),
    minVersion: 'TLSv1.2',
  };
}

function createServer(env = loadEnv()) {
  const gemini = createGemini(env.gemini);
  const pool = env.databaseUrl ? createPool(env.databaseUrl, { ssl: env.dbSsl, max: env.dbPoolMax }) : null;

  const tokens = env.jwtSecret
    ? createTokenService({
        secret: env.jwtSecret,
        accessTtlSeconds: env.accessTtlSeconds,
        refreshTtlDays: env.refreshTtlDays,
      })
    : null;
  const verifyGoogle = createGoogleVerifier(env.googleClientIds);
  const mailer = createMailer({ ...env.smtp, production: env.nodeEnv === 'production' });
  const app = createApp(gemini, buildAppOptions({ env, pool, tokens, verifyGoogle, mailer }));

  const server =
    env.tlsMode === 'http' ? http.createServer(app) : https.createServer(loadLanTlsCredentials(), app);

  return { app, server, gemini, pool, env, tokens, verifyGoogle, mailer };
}

function buildAppOptions({ env, pool, tokens, verifyGoogle, mailer = null }) {
  return {
    trustProxy: env.trustProxy,
    pgPool: pool,
    tokens,
    verifyGoogle,
    mailer,
    emailCodeSecret: codeSecret(env),
    adminEmails: env.adminEmails,
    corsOrigins: env.corsOrigins,
    adminWebDir: env.adminWebDir,
    statsTimezone: env.statsTimezone,
    agentMaxSteps: env.agentMaxSteps,
  };
}

function main() {
  const { app, server, gemini, pool, env, tokens, verifyGoogle, mailer } = createServer();
  const scheme = env.tlsMode === 'http' ? 'http' : 'https';

  server.on('error', (error) => {
    console.error(
      error.code === 'EADDRINUSE' ? 'Cổng đang bận. Hãy đóng máy chủ cũ rồi thử lại.' : error.code,
    );
    process.exitCode = 1;
  });

  let discoverySocket = null;
  // http: chạy sau proxy trên cùng máy nên chỉ nghe localhost. Trong Docker phải đặt HOST=0.0.0.0.
  const host = env.host ?? (env.tlsMode === 'http' ? '127.0.0.1' : '0.0.0.0');
  server.listen(env.port, host, async () => {
    if (env.tlsMode === 'lan') {
      discoverySocket = startDiscovery(env.port);
    }
    console.log(`\n=== NoteCraft server đang chạy (${env.tlsMode.toUpperCase()}) ===\n`);
    const addresses = host === '0.0.0.0' ? lanAddresses() : [{ address: host, name: 'HOST', note: '' }];
    for (const a of addresses) {
      console.log(`  ${scheme}://${a.address}:${env.port}   [${a.name}] ${a.note}`);
    }
    if (env.tlsMode === 'lan') {
      console.log(`\nApp có nút "Tự tìm" (UDP ${DISCOVERY_PORT}) nên thường không cần nhập tay.`);
    }
    console.log(`Health check: ${scheme}://localhost:${env.port}/health\n`);

    if (pool) {
      const dbStatus = await pingDb(pool);
      console.log(dbStatus.ok ? '[OK] Đã kết nối PostgreSQL' : `[!] Lỗi PostgreSQL: ${dbStatus.message}`);
      const interrupted = await app.locals.agentExecutor?.recover().catch((err) => {
        console.error('[Agent] Lỗi kiểm tra run dở dang:', err.message);
        return 0;
      });
      if (interrupted)
        console.log(`[Agent] ${interrupted} lần chạy bị gián đoạn khi máy chủ tắt, đã đánh dấu failed`);
      if (env.backgroundJobs) scheduleMaintenance(pool, { aiLogRetentionDays: env.aiLogRetentionDays });
      else
        console.log('[i] BACKGROUND_JOBS=false: dọn dẹp định kỳ do cron bên ngoài chạy (npm run jobs:once)');
    } else {
      console.log('[!] Chưa cấu hình DATABASE_URL (các API ghi chú/đồng bộ sẽ trả 503)');
    }

    console.log(
      tokens && verifyGoogle
        ? `[OK] Đăng nhập Google sẵn sàng (${env.googleClientIds.length} client ID)`
        : `[!] Chưa cấu hình đăng nhập: thiếu ${[!tokens && 'JWT_SECRET', !verifyGoogle && 'GOOGLE_CLIENT_IDS'].filter(Boolean).join(', ')}`,
    );

    if (!mailer) {
      console.log('[!] Chưa cấu hình SMTP_HOST: đăng nhập bằng mã email đang tắt');
    } else if (mailer.kind === 'console') {
      console.log(
        '[i] Chưa cấu hình SMTP_HOST: mã đăng nhập email được in ra console (chỉ dùng khi phát triển)',
      );
    } else {
      mailer
        .verify()
        .then(() => console.log(`[OK] Gửi email qua ${env.smtp.host}:${env.smtp.port}`))
        .catch((err) => console.log(`[!] Không kết nối được SMTP ${env.smtp.host}: ${err.message}`));
    }

    const webDir = resolveAdminWebDir(env.adminWebDir);
    if (webDir) {
      console.log(
        fs.existsSync(path.join(webDir, 'index.html'))
          ? `[OK] Web Admin: ${scheme}://localhost:${env.port}/admin/`
          : `[!] Chưa build Web Admin (${webDir}): chạy "npm ci && npm run build" trong web-admin`,
      );
    }
    console.log(
      env.adminEmails.length
        ? `[OK] ADMIN_EMAILS: ${env.adminEmails.length} email được cấp quyền Admin khi đăng nhập`
        : '[i] Chưa đặt ADMIN_EMAILS: chỉ tài khoản đã cấp quyền bằng "npm run admin -- promote <email>" vào được Web Admin',
    );

    const status = await app.locals.checkModel();
    console.log(
      gemini.mock
        ? 'Chế độ AI mẫu'
        : status.ok
          ? '[OK] Đã truy cập model Gemini'
          : '[!] Không truy cập được model Gemini',
    );
  });

  const shutdown = async () => {
    console.log('\nĐang tắt NoteCraft server...');
    if (discoverySocket && typeof discoverySocket.close === 'function') {
      discoverySocket.close();
    }
    server.close(async () => {
      if (pool) await pool.end().catch(() => {});
      process.exit(0);
    });
  };

  process.once('SIGINT', shutdown);
  process.once('SIGTERM', shutdown);
}

if (require.main === module) main();
module.exports = { createServer, buildAppOptions };
