// Quản lý quyền Admin từ dòng lệnh (người chạy cần quyền truy cập DATABASE_URL):
//   npm run admin -- list                  liệt kê quản trị viên
//   npm run admin -- create <email> [tên]  tạo tài khoản Admin chỉ dùng Web Admin (không cần Google)
//   npm run admin -- password <email>      đặt / đổi mật khẩu đăng nhập Web Admin (hỏi ẩn, nhập 2 lần)
//   npm run admin -- promote <email>       cấp quyền Admin (tài khoản phải đăng nhập app/web ít nhất 1 lần)
//   npm run admin -- demote <email>        thu quyền Admin (xóa luôn mật khẩu Web Admin)
//   npm run admin -- unlock <email>        mở khóa tài khoản
//   npm run admin -- token <email>         tạo phiên mới, in refresh token (chỉ dùng khi phát triển)
// Không chạy trong terminal tương tác (CI, Docker): truyền mật khẩu qua stdin, ví dụ
//   echo "mat-khau-dai" | node scripts/admin.js password ban@uit.edu.vn
// Lưu ý: email có trong ADMIN_EMAILS sẽ được cấp lại quyền Admin ở lần đăng nhập Google kế tiếp.
const { loadEnv } = require('../src/config/env');
const { createPool } = require('../src/config/db');
const { createTokenService } = require('../src/auth/tokens');
const { createSession } = require('../src/repositories/sessions.repo');
const { hashPassword, passwordProblem } = require('../src/auth/passwords');
const crypto = require('node:crypto');
const readline = require('node:readline');

/** Hỏi mật khẩu không hiện chữ trên terminal; không phải terminal thì đọc dòng đầu của stdin. */
function askHidden(question) {
  return new Promise((resolve, reject) => {
    const rl = readline.createInterface({
      input: process.stdin,
      output: process.stdout,
      terminal: process.stdin.isTTY,
    });
    if (process.stdin.isTTY) {
      rl._writeToOutput = (text) => {
        if (text.includes(question)) process.stdout.write(question);
      };
    }
    rl.question(question, (answer) => {
      resolve(answer); // trước rl.close(): close bắn sự kiện 'close' ngay lập tức
      rl.close();
      if (process.stdin.isTTY) process.stdout.write('\n');
    });
    rl.on('close', () => resolve('')); // hết stdin mà chưa có dòng nào
    rl.on('error', reject);
  });
}

async function readNewPassword() {
  if (!process.stdin.isTTY) {
    const piped = await askHidden('');
    const problem = passwordProblem(piped);
    if (problem) throw new Error(problem);
    return piped;
  }
  const first = await askHidden('Mật khẩu mới (ít nhất 10 ký tự): ');
  const problem = passwordProblem(first);
  if (problem) throw new Error(problem);
  const second = await askHidden('Nhập lại mật khẩu: ');
  if (first !== second) throw new Error('Hai lần nhập không khớp.');
  return first;
}

async function setPassword(pool, user, password) {
  const hash = await hashPassword(password ?? (await readNewPassword()));
  await pool.query('UPDATE users SET password_hash = $2, password_updated_at = NOW() WHERE uid = $1', [
    user.uid,
    hash,
  ]);
  // Đổi mật khẩu thì đăng xuất mọi phiên Web Admin cũ.
  const revoked = await pool.query(
    `UPDATE sessions SET revoked_at = NOW() WHERE owner_uid = $1 AND revoked_at IS NULL
       AND device_name LIKE 'Web Admin%'`,
    [user.uid],
  );
  await audit(pool, 'user.password', user.uid, { revokedWebSessions: revoked.rowCount });
  console.log(
    `[OK] Đã đặt mật khẩu Web Admin cho ${user.email} (đăng xuất ${revoked.rowCount} phiên Web Admin cũ)`,
  );
}

async function findUser(pool, email) {
  if (!email) throw new Error('Thiếu email. Ví dụ: npm run admin -- promote ban@uit.edu.vn');
  const res = await pool.query(
    'SELECT uid, email, display_name, role, is_locked FROM users WHERE lower(email) = lower($1)',
    [email],
  );
  if (!res.rowCount)
    throw new Error(`Chưa có tài khoản ${email}. Tạo mới bằng: npm run admin -- create ${email}`);
  if (res.rowCount > 1)
    throw new Error(`Có ${res.rowCount} tài khoản cùng email ${email}, hãy xử lý bằng SQL.`);
  return res.rows[0];
}

async function audit(pool, action, uid, detail) {
  await pool.query(
    `INSERT INTO admin_audit_logs (admin_uid, action, target_type, target_id, detail)
     VALUES (NULL, $1, 'user', $2, $3::jsonb)`,
    [action, uid, JSON.stringify({ ...detail, via: 'cli' })],
  );
}

async function main() {
  const [command, email] = process.argv.slice(2);
  const env = loadEnv();
  if (!env.databaseUrl) throw new Error('Thiếu DATABASE_URL');
  const pool = createPool(env.databaseUrl, { ssl: env.dbSsl, max: 2 });
  try {
    switch (command) {
      case 'list': {
        const res = await pool.query(
          `SELECT email, display_name, is_locked, created_at FROM users WHERE role = 'admin' ORDER BY created_at`,
        );
        if (!res.rowCount) console.log('Chưa có quản trị viên nào.');
        for (const u of res.rows) {
          console.log(
            `- ${u.email} (${u.display_name || 'không tên'})${u.is_locked ? ' [ĐANG BỊ KHÓA]' : ''}`,
          );
        }
        break;
      }
      case 'promote':
      case 'demote': {
        const user = await findUser(pool, email);
        const role = command === 'promote' ? 'admin' : 'user';
        await pool.query(
          `UPDATE users SET role = $2::text,
                  password_hash = CASE WHEN $2::text = 'admin' THEN password_hash END,
                  password_updated_at = CASE WHEN $2::text = 'admin' THEN password_updated_at END
            WHERE uid = $1`,
          [user.uid, role],
        );
        await audit(pool, 'user.role', user.uid, { from: user.role, to: role });
        console.log(`[OK] ${user.email}: ${user.role} -> ${role}`);
        break;
      }
      case 'create': {
        if (!email || !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email))
          throw new Error('Email không hợp lệ. Ví dụ: npm run admin -- create ban@uit.edu.vn "Tên hiển thị"');
        const exists = await pool.query('SELECT 1 FROM users WHERE lower(email) = lower($1)', [email]);
        if (exists.rowCount) throw new Error(`Đã có tài khoản ${email}. Dùng: promote rồi password.`);
        const name = process.argv.slice(4).join(' ').trim() || null;
        const password = await readNewPassword(); // hỏi trước để không để lại tài khoản thiếu mật khẩu
        const uid = `admin-${crypto.randomUUID()}`;
        await pool.query(
          `INSERT INTO users (uid, provider, email, display_name, role) VALUES ($1, 'password', $2, $3, 'admin')`,
          [uid, email.toLowerCase(), name],
        );
        await audit(pool, 'user.create_admin', uid, { email: email.toLowerCase() });
        console.log(`[OK] Đã tạo Admin ${email}.`);
        await setPassword(pool, { uid, email }, password);
        break;
      }
      case 'password': {
        const user = await findUser(pool, email);
        if (user.role !== 'admin') throw new Error(`${user.email} chưa phải Admin (chạy promote trước).`);
        await setPassword(pool, user);
        break;
      }
      case 'unlock': {
        const user = await findUser(pool, email);
        await pool.query(
          'UPDATE users SET is_locked = FALSE, locked_reason = NULL, locked_at = NULL WHERE uid = $1',
          [user.uid],
        );
        await audit(pool, 'user.unlock', user.uid, {});
        console.log(`[OK] Đã mở khóa ${user.email}`);
        break;
      }
      case 'token': {
        if (env.nodeEnv === 'production')
          throw new Error('Không tạo token bằng dòng lệnh khi NODE_ENV=production.');
        if (!env.jwtSecret) throw new Error('Thiếu JWT_SECRET');
        const user = await findUser(pool, email);
        if (user.role !== 'admin') throw new Error(`${user.email} chưa phải Admin (chạy promote trước).`);
        if (user.is_locked) throw new Error(`${user.email} đang bị khóa.`);
        const tokens = createTokenService({
          secret: env.jwtSecret,
          accessTtlSeconds: env.accessTtlSeconds,
          refreshTtlDays: env.refreshTtlDays,
        });
        const refresh = tokens.newRefreshToken();
        await createSession(pool, { uid: user.uid, deviceName: 'Web Admin (CLI)', ...refresh });
        console.log('Refresh token (dán vào ô "Đăng nhập bằng token" của Web Admin, không chia sẻ):');
        console.log(refresh.refreshToken);
        break;
      }
      default:
        console.log(
          'Lệnh: list | create <email> [tên] | password <email> | promote <email> | demote <email> | unlock <email> | token <email>',
        );
        process.exitCode = 1;
    }
  } finally {
    await pool.end();
  }
}

main().catch((err) => {
  console.error('[!]', err.message);
  process.exitCode = 1;
});
