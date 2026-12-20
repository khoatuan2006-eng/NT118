const { OAuth2Client } = require('google-auth-library');
const { ApiError } = require('../errors');

/**
 * Kiểm tra Google ID token do app lấy bằng Credential Manager.
 * audience = Web client ID (cùng ID app truyền vào GetSignInWithGoogleOption).
 */
function createGoogleVerifier(clientIds) {
  if (!clientIds?.length) return null;
  const client = new OAuth2Client();
  return async function verifyGoogle(idToken) {
    let payload;
    try {
      const ticket = await client.verifyIdToken({ idToken, audience: clientIds });
      payload = ticket.getPayload();
    } catch (err) {
      if (/fetch|network|ENOTFOUND|ECONNRESET|ETIMEDOUT/i.test(String(err?.message))) {
        throw new ApiError(503, 'AUTH_UNAVAILABLE', 'Không kết nối được Google để xác thực. Hãy thử lại.');
      }
      throw new ApiError(401, 'INVALID_GOOGLE_TOKEN', 'Tài khoản Google không hợp lệ. Hãy đăng nhập lại.');
    }
    if (!payload?.sub) throw new ApiError(401, 'INVALID_GOOGLE_TOKEN', 'Tài khoản Google không hợp lệ.');
    if (payload.email && payload.email_verified === false) {
      throw new ApiError(403, 'EMAIL_UNVERIFIED', 'Email Google chưa được xác minh.');
    }
    return {
      uid: 'google:' + payload.sub,
      provider: 'google',
      email: payload.email ?? null,
      // Chỉ email Google đã xác minh mới được tự cấp quyền Admin theo ADMIN_EMAILS.
      emailVerified: payload.email_verified === true,
      displayName: payload.name ?? null,
      photoUrl: payload.picture ?? null,
    };
  };
}

module.exports = { createGoogleVerifier };
