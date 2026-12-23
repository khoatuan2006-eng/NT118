const { createHmac, randomInt, timingSafeEqual } = require('node:crypto');

const CODE_LENGTH = 6;

/** Email hiển thị: giữ nguyên cách người dùng gõ, chỉ bỏ khoảng trắng đầu và cuối. */
function displayEmail(email) {
  if (typeof email !== 'string') return null;
  const value = email.trim();
  return value || null;
}

/** Khóa so khớp email: không phân biệt hoa thường. Không bỏ dấu chấm hay phần "+..." của Gmail. */
function emailKey(email) {
  return displayEmail(email)?.toLowerCase() ?? null;
}

/** Mã 6 chữ số, sinh bằng nguồn ngẫu nhiên an toàn. */
function newCode() {
  return String(randomInt(0, 10 ** CODE_LENGTH)).padStart(CODE_LENGTH, '0');
}

/** HMAC của mã gắn với email: lộ bảng email_login_codes cũng không dò ngược được mã. */
function hashCode(secret, key, code) {
  return createHmac('sha256', secret).update(`${key}:${code}`).digest('hex');
}

/** Khóa HMAC: EMAIL_CODE_SECRET, hoặc suy ra từ JWT_SECRET (khóa riêng cho mục đích này). */
function codeSecret({ emailCodeSecret, jwtSecret } = {}) {
  if (emailCodeSecret) return emailCodeSecret;
  if (!jwtSecret) return null;
  return createHmac('sha256', jwtSecret).update('notecraft-email-login-code').digest('hex');
}

function sameHash(a, b) {
  const left = Buffer.from(String(a), 'utf8');
  const right = Buffer.from(String(b), 'utf8');
  return left.length === right.length && timingSafeEqual(left, right);
}

module.exports = { CODE_LENGTH, displayEmail, emailKey, newCode, hashCode, codeSecret, sameHash };
