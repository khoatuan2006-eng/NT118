const crypto = require('node:crypto');
const { promisify } = require('node:util');

const scrypt = promisify(crypto.scrypt);

/**
 * Băm mật khẩu Admin bằng scrypt (có sẵn trong Node, không cần thư viện ngoài).
 * Lưu dạng "scrypt$N$r$p$<salt base64url>$<hash base64url>" để sau này tăng N mà không phá mật khẩu cũ.
 */
const PARAMS = { N: 2 ** 15, r: 8, p: 1 };
const KEY_LEN = 32;
const MIN_LENGTH = 10;
const MAX_LENGTH = 200;

const options = ({ N, r, p }) => ({ N, r, p, maxmem: 128 * N * r * 2 });

/** Trả lý do mật khẩu chưa đạt, hoặc null nếu dùng được. */
function passwordProblem(password) {
  if (typeof password !== 'string') return 'Mật khẩu không hợp lệ.';
  if (password.length < MIN_LENGTH) return `Mật khẩu cần ít nhất ${MIN_LENGTH} ký tự.`;
  if (password.length > MAX_LENGTH) return `Mật khẩu tối đa ${MAX_LENGTH} ký tự.`;
  if (!password.trim()) return 'Mật khẩu không được toàn khoảng trắng.';
  return null;
}

async function hashPassword(password) {
  const problem = passwordProblem(password);
  if (problem) throw new Error(problem);
  const salt = crypto.randomBytes(16);
  const hash = await scrypt(password.normalize('NFC'), salt, KEY_LEN, options(PARAMS));
  return [
    'scrypt',
    PARAMS.N,
    PARAMS.r,
    PARAMS.p,
    salt.toString('base64url'),
    hash.toString('base64url'),
  ].join('$');
}

// Băm giả để thời gian trả lời như nhau dù email có tồn tại hay không (chống dò tài khoản).
let dummy;
const dummyHash = () => (dummy ??= hashPassword(crypto.randomBytes(18).toString('base64url')));

/** So khớp mật khẩu với chuỗi đã lưu. stored = null vẫn tốn thời gian như thật rồi trả false. */
async function verifyPassword(password, stored) {
  const target = stored || (await dummyHash());
  const [scheme, N, r, p, saltText, hashText] = String(target).split('$');
  if (scheme !== 'scrypt' || !saltText || !hashText || typeof password !== 'string') return false;
  if (password.length > MAX_LENGTH) return false;
  const expected = Buffer.from(hashText, 'base64url');
  let actual;
  try {
    actual = await scrypt(
      password.normalize('NFC'),
      Buffer.from(saltText, 'base64url'),
      expected.length,
      options({ N: Number(N), r: Number(r), p: Number(p) }),
    );
  } catch {
    return false;
  }
  return Boolean(stored) && crypto.timingSafeEqual(actual, expected);
}

module.exports = { hashPassword, verifyPassword, passwordProblem, MIN_LENGTH, MAX_LENGTH };
