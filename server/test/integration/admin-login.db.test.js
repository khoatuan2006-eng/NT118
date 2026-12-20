const test = require('node:test');
const assert = require('node:assert/strict');
const { setupDbApp } = require('../helpers/db-app');
const { hashPassword } = require('../../src/auth/passwords');
const { createLoginThrottle } = require('../../src/services/login-throttle');

const DB_URL = process.env.DATABASE_URL;
const enc = encodeURIComponent;

test(
  'Web Admin đăng nhập bằng email + mật khẩu: chỉ Admin, lỗi như nhau, chặn dò, khóa và hạ quyền',
  { skip: !DB_URL },
  async (t) => {
    // Bộ đếm riêng cho test để không phụ thuộc thứ tự chạy; cho sai tối đa 3 lần/email.
    const loginThrottles = {
      email: createLoginThrottle({ maxFailures: 3 }),
      ip: createLoginThrottle({ maxFailures: 100 }),
    };
    const { call, login, people, pool } = await setupDbApp(t, ['a', 'b'], { loginThrottles });
    await login('a');
    await login('b');
    const PASS = 'mat-khau-thu-nghiem-1';
    const hash = await hashPassword(PASS);
    await pool.query(`UPDATE users SET role = 'admin', password_hash = $2 WHERE uid = $1`, [
      people.a.uid,
      hash,
    ]);
    // B là người thường nhưng có password_hash (vd. dữ liệu cũ): vẫn không được vào.
    await pool.query(`UPDATE users SET password_hash = $2 WHERE uid = $1`, [people.b.uid, hash]);

    const signIn = (email, password) => call('/api/v1/auth/admin-login', { body: { email, password } });

    // Đúng mật khẩu (email khác hoa thường) → phiên dùng được cho /admin/*
    const ok = await signIn(people.a.email.toUpperCase(), PASS);
    assert.equal(ok.status, 200);
    assert.ok(ok.data.accessToken && ok.data.refreshToken);
    assert.ok(!('user' in ok.data));
    const me = await call('/api/v1/admin/me', { token: ok.data.accessToken });
    assert.equal(me.data.email, people.a.email);
    const audit = await pool.query(
      `SELECT detail FROM admin_audit_logs WHERE admin_uid = $1 AND action = 'admin.login'`,
      [people.a.uid],
    );
    assert.equal(audit.rows[0]?.detail.method, 'password');
    // Làm mới phiên như app
    assert.equal(
      (await call('/api/v1/auth/refresh', { body: { refreshToken: ok.data.refreshToken } })).status,
      200,
    );

    // Không phải Admin, email không tồn tại, sai mật khẩu: cùng một lỗi
    for (const [email, password] of [
      [people.b.email, PASS],
      [`khong-co-${people.a.email}`, PASS],
      [people.a.email, 'sai-mat-khau-123'],
    ]) {
      const res = await signIn(email, password);
      assert.equal(res.status, 401);
      assert.equal(res.data.code, 'INVALID_CREDENTIALS');
      assert.equal(res.data.detail, 'Email hoặc mật khẩu không đúng.');
    }

    // Body sai dạng
    assert.equal((await call('/api/v1/auth/admin-login', { body: { email: people.a.email } })).status, 400);

    // Sai thêm 2 lần nữa (tổng 3 lần cho email A) → bị chặn, kể cả khi nhập đúng
    await signIn(people.a.email, 'sai-mat-khau-456');
    await signIn(people.a.email, 'sai-mat-khau-789');
    const blocked = await signIn(people.a.email, PASS);
    assert.equal(blocked.status, 429);
    assert.equal(blocked.data.code, 'LOGIN_THROTTLED');
    assert.ok(Number(blocked.headers.get('retry-after')) > 0);
    loginThrottles.email.reset(people.a.email.toLowerCase());

    // Tài khoản bị khóa: đúng mật khẩu vẫn không vào
    await pool.query(`UPDATE users SET is_locked = TRUE WHERE uid = $1`, [people.a.uid]);
    const locked = await signIn(people.a.email, PASS);
    assert.equal(locked.status, 403);
    assert.equal(locked.data.code, 'ACCOUNT_LOCKED');
    await pool.query(`UPDATE users SET is_locked = FALSE WHERE uid = $1`, [people.a.uid]);

    // Admin khác hạ quyền A qua Web Admin → mật khẩu Web Admin của A bị xóa
    await pool.query(`UPDATE users SET role = 'admin' WHERE uid = $1`, [people.b.uid]);
    const lb = await login('b');
    const demote = await call(`/api/v1/admin/users/${enc(people.a.uid)}`, {
      token: lb.accessToken,
      method: 'PATCH',
      body: { role: 'user' },
    });
    assert.equal(demote.status, 200);
    const row = await pool.query('SELECT password_hash FROM users WHERE uid = $1', [people.a.uid]);
    assert.equal(row.rows[0].password_hash, null);
    assert.equal((await signIn(people.a.email, PASS)).data.code, 'INVALID_CREDENTIALS');
  },
);
