const { createHash, randomBytes } = require('node:crypto');
const { SignJWT, jwtVerify } = require('jose');
const { ApiError } = require('../errors');

const ISSUER = 'notecraft';
const AUDIENCE = 'notecraft-app';

/** sha256 hex, dùng để lưu refresh token trong DB (không lưu token gốc). */
const sha256 = (value) => createHash('sha256').update(value).digest('hex');

/**
 * Access token: JWT HS256 sống ngắn (mặc định 15 phút), chỉ chứa uid.
 * Refresh token: chuỗi ngẫu nhiên 256 bit, sống dài, xoay vòng mỗi lần dùng (xem sessions.repo).
 */
function createTokenService({ secret, accessTtlSeconds = 900, refreshTtlDays = 30, now = () => Date.now() }) {
  if (!secret || Buffer.byteLength(secret) < 32) throw new Error('JWT_SECRET phải dài ít nhất 32 ký tự.');
  const key = new TextEncoder().encode(secret);

  async function signAccess(uid, sessionId) {
    const iat = Math.floor(now() / 1000);
    const exp = iat + accessTtlSeconds;
    const token = await new SignJWT({ sid: sessionId })
      .setProtectedHeader({ alg: 'HS256', typ: 'JWT' })
      .setSubject(uid)
      .setIssuer(ISSUER)
      .setAudience(AUDIENCE)
      .setIssuedAt(iat)
      .setExpirationTime(exp)
      .sign(key);
    return { accessToken: token, accessExpiresAt: exp * 1000 };
  }

  /** Dùng cho requireUser: trả về { uid, sid } hoặc ném ApiError 401. */
  async function verifyAccess(token) {
    try {
      const { payload } = await jwtVerify(token, key, {
        issuer: ISSUER,
        audience: AUDIENCE,
        algorithms: ['HS256'],
        currentDate: new Date(now()),
      });
      if (typeof payload.sub !== 'string' || !payload.sub) throw new Error('no sub');
      return { uid: payload.sub, sid: payload.sid };
    } catch (err) {
      const expired = err?.code === 'ERR_JWT_EXPIRED';
      throw new ApiError(
        401,
        expired ? 'TOKEN_EXPIRED' : 'INVALID_TOKEN',
        expired ? 'Phiên đăng nhập đã hết hạn.' : 'Phiên đăng nhập không hợp lệ. Hãy đăng nhập lại.',
      );
    }
  }

  function newRefreshToken() {
    const token = randomBytes(32).toString('base64url');
    return {
      refreshToken: token,
      refreshHash: sha256(token),
      refreshExpiresAt: now() + refreshTtlDays * 86400_000,
    };
  }

  return { signAccess, verifyAccess, newRefreshToken, hashRefresh: sha256 };
}

module.exports = { createTokenService, sha256 };
