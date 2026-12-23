const express = require('express');
const limits = require('../config/limits');
const {
  googleLoginSchema,
  adminLoginSchema,
  emailStartSchema,
  emailVerifySchema,
  refreshSchema,
  logoutBodySchema,
  profileSchema,
} = require('../schemas/auth.schema');
const { requireUser, limitRequests } = require('../middleware/access');
const { ApiError } = require('../errors');
const { validate, requireJson } = require('../middleware/validate');
const { withTransaction } = require('../config/db');
const usersRepo = require('../repositories/users.repo');
const sessionsRepo = require('../repositories/sessions.repo');
const codesRepo = require('../repositories/login-codes.repo');
const { emailKey, newCode, hashCode, sameHash } = require('../auth/email-code');
const { loginCodeMessage } = require('../services/mailer');
const { accountLocked } = require('../services/accounts');
const { verifyPassword } = require('../auth/passwords');
const { createLoginThrottle } = require('../services/login-throttle');

/**
 * Đăng nhập không dùng Firebase:
 *   app lấy Google ID token (Credential Manager) → POST /auth/google → server kiểm tra với Google,
 *   tạo/cập nhật users, cấp access token (JWT 15 phút) + refresh token (30 ngày, xoay vòng).
 * Hoặc bằng email: POST /auth/email/start gửi mã 6 số → POST /auth/email/verify đổi mã lấy phiên.
 * Một email (không phân biệt hoa thường) là một tài khoản: đăng nhập Google và đăng nhập bằng mã
 * với cùng email vào chung tài khoản, theo cả hai thứ tự (xem users.repo.js).
 */

/** Hai request cùng tạo tài khoản cho một email: một bên vấp unique email_key (23505), chạy lại một lần. */
async function retryOnConflict(fn) {
  try {
    return await fn();
  } catch (err) {
    if (err?.code !== '23505') throw err;
    return fn();
  }
}

const adminNeedsPassword = () =>
  new ApiError(
    403,
    'ADMIN_EMAIL_LOGIN',
    'Tài khoản quản trị không đăng nhập bằng mã email. Hãy dùng Google hoặc mật khẩu Web Admin.',
  );
function authRoutes({
  db,
  tokens,
  verifyGoogle,
  adminEmails = [],
  loginThrottles,
  perIp = limits.auth.perIp,
  perMinute = limits.auth.perUidPerMinute,
  mailer = null,
  emailCodeSecret = null,
  emailLimits = limits.emailLogin,
} = {}) {
  const router = express.Router();
  const parseJson = express.json({ limit: limits.auth.bodyLimit, inflate: false });
  const ipGuard = limitRequests(perIp);
  const uidGuard = limitRequests(perMinute, (req) => req.uid);
  const auth = requireUser(tokens?.verifyAccess);
  const emailGuard = limitRequests(emailLimits.perIp);
  const throttles = loginThrottles ?? {
    email: createLoginThrottle({
      maxFailures: limits.adminLogin.maxFailuresPerEmail,
      windowMs: limits.adminLogin.windowMs,
    }),
    ip: createLoginThrottle({
      maxFailures: limits.adminLogin.maxFailuresPerIp,
      windowMs: limits.adminLogin.windowMs,
    }),
  };

  const ready = (req, res, next) => {
    if (!db) return next(new ApiError(503, 'DB_UNAVAILABLE', 'Cơ sở dữ liệu chưa sẵn sàng.'));
    if (!tokens) return next(new ApiError(503, 'AUTH_UNAVAILABLE', 'Máy chủ chưa cấu hình JWT_SECRET.'));
    next();
  };

  async function issue(uid, deviceName, client = db) {
    const refresh = tokens.newRefreshToken();
    const sessionId = await sessionsRepo.createSession(client, { uid, deviceName, ...refresh });
    return {
      ...(await tokens.signAccess(uid, sessionId)),
      refreshToken: refresh.refreshToken,
      refreshExpiresAt: refresh.refreshExpiresAt,
    };
  }

  // POST /api/v1/auth/google — đổi Google ID token lấy phiên NoteCraft
  router.post(
    '/auth/google',
    ipGuard,
    ready,
    parseJson,
    requireJson,
    validate(googleLoginSchema),
    async (req, res) => {
      if (!verifyGoogle)
        throw new ApiError(503, 'AUTH_UNAVAILABLE', 'Máy chủ chưa cấu hình GOOGLE_CLIENT_IDS.');
      const identity = await verifyGoogle(req.valid.body.idToken);
      const { user: saved, isNewUser } = await retryOnConflict(() =>
        withTransaction((client) => usersRepo.signInWithGoogle(client, identity), db),
      );
      if (saved.isLocked) throw accountLocked();
      // ADMIN_EMAILS chỉ áp cho email Google đã xác minh (email_verified = true trong ID token).
      // So với email Google, không phải email đã lưu (tài khoản gộp từ email giữ email người dùng gõ).
      const promoted = await usersRepo.promoteIfAdminEmail(
        db,
        { ...saved, email: identity.email },
        identity.emailVerified === true ? adminEmails : [],
      );
      const { isLocked: _locked, ...user } = { ...saved, role: promoted.role };
      const session = await issue(user.uid, req.valid.body.deviceName ?? null);
      res.json(await signedIn(session, user, isNewUser));
    },
  );

  async function signedIn(session, user, isNewUser) {
    return {
      ...session,
      user: { ...user, providers: await usersRepo.listProviders(db, user.uid) },
      latestSyncSeq: await usersRepo.getLatestSyncSeq(db, user.uid),
      isNewUser,
    };
  }

  const emailReady = (req, res, next) => {
    if (!mailer) {
      return next(new ApiError(503, 'EMAIL_UNAVAILABLE', 'Máy chủ chưa cấu hình gửi email (SMTP_HOST).'));
    }
    if (!emailCodeSecret) {
      return next(new ApiError(503, 'AUTH_UNAVAILABLE', 'Máy chủ chưa cấu hình EMAIL_CODE_SECRET.'));
    }
    next();
  };

  // POST /api/v1/auth/email/start — gửi mã 6 số tới email (đăng nhập hoặc đăng ký đều dùng route này).
  // Trả cùng một kết quả dù email đã có tài khoản hay chưa.
  router.post(
    '/auth/email/start',
    emailGuard,
    ready,
    emailReady,
    parseJson,
    requireJson,
    validate(emailStartSchema),
    async (req, res) => {
      const { email } = req.valid.body;
      const key = emailKey(email);
      const code = newCode();
      const created = await withTransaction(
        (client) =>
          codesRepo.createCode(client, {
            key,
            codeHash: hashCode(emailCodeSecret, key, code),
            ip: req.ip,
            ttlSec: emailLimits.codeTtlSec,
            resendSec: emailLimits.resendSec,
            maxPerHour: emailLimits.maxPerHour,
            maxPerIpPerHour: emailLimits.maxPerIpPerHour,
          }),
        db,
      );
      if (created.retryAfterSec) {
        const err = new ApiError(
          429,
          'EMAIL_CODE_THROTTLED',
          `Bạn đã xin quá nhiều mã. Hãy thử lại sau ${waitText(created.retryAfterSec)}.`,
          { retryAfterSec: created.retryAfterSec },
        );
        err.headers = { 'Retry-After': String(created.retryAfterSec) };
        throw err;
      }
      try {
        await mailer.send(loginCodeMessage({ to: email, code, minutes: emailLimits.codeTtlSec / 60 }));
      } catch (err) {
        await codesRepo.deleteCode(db, created.id).catch(() => {});
        console.error('[email] Không gửi được mã đăng nhập:', err?.message);
        throw new ApiError(503, 'EMAIL_SEND_FAILED', 'Chưa gửi được email. Hãy thử lại sau ít phút.');
      }
      res.json({ resendAfterSec: emailLimits.resendSec, expiresInSec: emailLimits.codeTtlSec });
    },
  );

  // POST /api/v1/auth/email/verify — đổi mã lấy phiên NoteCraft (trả giống /auth/google, thêm isNewUser).
  router.post(
    '/auth/email/verify',
    emailGuard,
    ready,
    emailReady,
    parseJson,
    requireJson,
    validate(emailVerifySchema),
    async (req, res) => {
      const { email, code, deviceName } = req.valid.body;
      const key = emailKey(email);
      const expected = hashCode(emailCodeSecret, key, code);
      const result = await retryOnConflict(() =>
        withTransaction(async (client) => {
          const check = await codesRepo.checkCode(client, {
            key,
            matches: (stored) => sameHash(stored, expected),
            maxAttempts: emailLimits.maxAttempts,
          });
          if (check.status !== 'ok') return { check };
          const signed = await usersRepo.signInWithEmail(client, email);
          // Ném lỗi ở đây thì transaction hủy, mã vẫn còn nguyên (chưa bị đánh dấu đã dùng).
          if (signed.user.isLocked) throw accountLocked();
          if (signed.user.role === 'admin') throw adminNeedsPassword();
          return { check, signed };
        }, db),
      );

      const { check, signed } = result;
      if (check.status === 'wrong') {
        throw new ApiError(400, 'CODE_INVALID', `Mã chưa đúng. Còn ${check.attemptsLeft} lần thử.`, {
          attemptsLeft: check.attemptsLeft,
        });
      }
      if (check.status === 'locked') {
        throw new ApiError(400, 'CODE_LOCKED', 'Mã này đã bị khóa do nhập sai nhiều lần. Hãy gửi mã mới.');
      }
      if (check.status === 'expired') {
        throw new ApiError(400, 'CODE_EXPIRED', 'Mã đã hết hạn hoặc đã được dùng. Hãy gửi mã mới.');
      }
      const { isLocked: _locked, ...user } = signed.user;
      const session = await issue(user.uid, deviceName ?? null);
      res.json(await signedIn(session, user, signed.isNewUser));
    },
  );

  // POST /api/v1/auth/admin-login — Web Admin đăng nhập bằng email + mật khẩu (không qua Google).
  // Chỉ tài khoản role = 'admin' đã đặt mật khẩu (npm run admin -- password <email>).
  // Mọi trường hợp sai (không có email, không phải Admin, chưa đặt mật khẩu, sai mật khẩu) trả cùng một lỗi.
  router.post(
    '/auth/admin-login',
    limitRequests(limits.adminLogin.perIp),
    ready,
    parseJson,
    requireJson,
    validate(adminLoginSchema),
    async (req, res) => {
      const { email, password, deviceName } = req.valid.body;
      const emailKey = email.toLowerCase();
      const wait = throttles.email.blockedFor(emailKey) || throttles.ip.blockedFor(req.ip);
      if (wait) {
        const err = new ApiError(
          429,
          'LOGIN_THROTTLED',
          `Sai mật khẩu quá nhiều lần. Hãy thử lại sau ${Math.ceil(wait / 60)} phút.`,
        );
        err.headers = { 'Retry-After': String(wait) };
        throw err;
      }

      const found = await db.query(
        `SELECT uid, password_hash, is_locked FROM users
          WHERE lower(email) = $1 AND role = 'admin' AND password_hash IS NOT NULL
          ORDER BY created_at LIMIT 1`,
        [emailKey],
      );
      const user = found.rows[0];
      // verifyPassword vẫn băm khi không có tài khoản để thời gian trả lời không lộ email nào là Admin.
      if (!(await verifyPassword(password, user?.password_hash ?? null))) {
        throttles.email.fail(emailKey);
        throttles.ip.fail(req.ip);
        throw new ApiError(401, 'INVALID_CREDENTIALS', 'Email hoặc mật khẩu không đúng.');
      }
      throttles.email.reset(emailKey);
      if (user.is_locked) throw accountLocked();

      await db.query('UPDATE users SET last_login_at = NOW() WHERE uid = $1', [user.uid]);
      await db.query(
        `INSERT INTO admin_audit_logs (admin_uid, action, target_type, target_id, detail)
         VALUES ($1, 'admin.login', 'user', $1, $2::jsonb)`,
        [user.uid, JSON.stringify({ method: 'password', ip: req.ip })],
      );
      const session = await issue(user.uid, deviceName ?? 'Web Admin');
      res.json(session);
    },
  );

  // POST /api/v1/auth/refresh — xoay vòng refresh token, cấp access token mới
  router.post(
    '/auth/refresh',
    ipGuard,
    ready,
    parseJson,
    requireJson,
    validate(refreshSchema),
    async (req, res) => {
      // Tài khoản bị khóa: báo rõ ACCOUNT_LOCKED (thay vì "phiên hết hạn") để app hiện đúng thông báo.
      if (await usersRepo.isLockedByRefreshHash(db, tokens.hashRefresh(req.valid.body.refreshToken))) {
        throw accountLocked();
      }
      const next = tokens.newRefreshToken();
      const rotated = await withTransaction(
        (client) =>
          sessionsRepo.rotateSession(client, {
            oldHash: tokens.hashRefresh(req.valid.body.refreshToken),
            newHash: next.refreshHash,
            newExpiresAt: next.refreshExpiresAt,
          }),
        db,
      );
      if (rotated.error) {
        throw new ApiError(
          401,
          rotated.error,
          'Phiên đăng nhập đã hết hạn hoặc bị thu hồi. Hãy đăng nhập lại.',
        );
      }
      res.json({
        ...(await tokens.signAccess(rotated.uid, rotated.sessionId)),
        refreshToken: next.refreshToken,
        refreshExpiresAt: next.refreshExpiresAt,
      });
    },
  );

  // POST /api/v1/auth/logout — thu hồi phiên hiện tại hoặc mọi thiết bị
  router.post(
    '/auth/logout',
    ipGuard,
    ready,
    auth,
    uidGuard,
    parseJson,
    requireJson,
    validate(logoutBodySchema),
    async (req, res) => {
      await sessionsRepo.revokeSessions(db, {
        uid: req.uid,
        sessionId: req.identity.sid,
        all: req.valid.body.allDevices,
      });
      res.status(204).end();
    },
  );

  // GET /api/v1/users/me — hồ sơ và thống kê
  router.get('/users/me', ipGuard, ready, auth, uidGuard, async (req, res) => {
    const profile = await usersRepo.getUserWithStats(db, req.uid);
    if (!profile) throw new ApiError(404, 'USER_NOT_FOUND', 'Tài khoản không còn tồn tại.');
    res.json(profile);
  });

  // PATCH /api/v1/users/me — đổi tên hiển thị
  router.patch(
    '/users/me',
    ipGuard,
    ready,
    auth,
    uidGuard,
    parseJson,
    requireJson,
    validate(profileSchema),
    async (req, res) => {
      await usersRepo.updateDisplayName(db, req.uid, req.valid.body.displayName);
      res.json(await usersRepo.getUserWithStats(db, req.uid));
    },
  );

  return router;
}

function waitText(seconds) {
  return seconds < 60 ? `${seconds} giây` : `${Math.ceil(seconds / 60)} phút`;
}

module.exports = { authRoutes };
