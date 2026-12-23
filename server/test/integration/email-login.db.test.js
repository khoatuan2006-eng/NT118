const test = require('node:test');
const assert = require('node:assert/strict');
const { setupDbApp } = require('../helpers/db-app');

const DB_URL = process.env.DATABASE_URL;

/** Hộp thư giả: giữ thư đã gửi; fail = số lần tới sẽ gửi lỗi. */
function fakeMailer() {
  const box = { sent: [], fail: 0 };
  box.kind = 'test';
  box.send = async (message) => {
    if (box.fail > 0) {
      box.fail -= 1;
      throw new Error('SMTP tạm hỏng');
    }
    box.sent.push(message);
  };
  box.lastCode = (to) => {
    const message = box.sent.findLast((m) => m.to === to);
    return message?.subject.match(/^(\d{6})/)?.[1] ?? null;
  };
  return box;
}

test(
  'Đăng nhập bằng mã email: gửi mã, sai/khóa/hết hạn, dùng một lần, gộp tài khoản với Google theo cả hai chiều',
  { skip: !DB_URL },
  async (t) => {
    const mailer = fakeMailer();
    const { call, login, people, pool, run } = await setupDbApp(t, ['a', 'b', 'c', 'd'], {
      mailer,
      emailCodeSecret: 'email-code-secret-'.padEnd(40, 'x'),
      emailLimits: {
        perIp: 1000,
        codeTtlSec: 600,
        resendSec: 60,
        maxPerHour: 5,
        maxPerIpPerHour: 1000,
        maxAttempts: 5,
      },
    });
    const start = (email) => call('/api/v1/auth/email/start', { body: { email } });
    const verify = (email, code) =>
      call('/api/v1/auth/email/verify', { body: { email, code, deviceName: 'Pixel thử' } });
    const wrong = (code) => String((Number(code) + 1) % 1_000_000).padStart(6, '0');
    const fresh = (name) => `${name}-${run}@Example.com`;

    try {
      // 1. Email mới: gửi mã, mã sai thì còn lượt, mã đúng tạo tài khoản mới, mã chỉ dùng một lần.
      const newbie = fresh('Moi');
      const sent = await start(`  ${newbie}  `);
      assert.equal(sent.status, 200);
      assert.deepEqual(sent.data, { resendAfterSec: 60, expiresInSec: 600 });
      assert.equal(mailer.sent.at(-1).to, newbie, 'gửi tới đúng email đã trim, giữ hoa thường');
      const code = mailer.lastCode(newbie);
      assert.match(code, /^\d{6}$/);

      const bad = await verify(newbie, wrong(code));
      assert.equal(bad.status, 400);
      assert.equal(bad.data.code, 'CODE_INVALID');
      assert.equal(bad.data.attemptsLeft, 4);

      const ok = await verify(newbie, code);
      assert.equal(ok.status, 200);
      assert.equal(ok.data.isNewUser, true);
      assert.match(ok.data.user.uid, /^email:[0-9a-f-]{36}$/);
      assert.equal(ok.data.user.email, newbie, 'email lưu đúng như người dùng gõ');
      assert.deepEqual(ok.data.user.providers, ['email']);
      assert.ok(ok.data.accessToken && ok.data.refreshToken);
      const me = await call('/api/v1/users/me', { token: ok.data.accessToken });
      assert.equal(me.status, 200);
      assert.deepEqual(me.data.providers, ['email']);

      const reused = await verify(newbie, code);
      assert.equal(reused.data.code, 'CODE_EXPIRED');

      // Xin mã lại trong 60 giây → 429, có Retry-After.
      const tooSoon = await start(newbie);
      assert.equal(tooSoon.status, 429);
      assert.equal(tooSoon.data.code, 'EMAIL_CODE_THROTTLED');
      assert.ok(tooSoon.data.retryAfterSec > 0 && tooSoon.data.retryAfterSec <= 60);
      assert.ok(Number(tooSoon.headers.get('retry-after')) > 0);

      // 2. Google trước → mã email sau: vào đúng tài khoản Google, gắn thêm cách đăng nhập email.
      const google = await login('a');
      assert.equal(google.isNewUser, true);
      assert.deepEqual(google.user.providers, ['google']);
      await start(people.a.email.toUpperCase());
      const intoGoogle = await verify(people.a.email, mailer.lastCode(people.a.email.toUpperCase()));
      assert.equal(intoGoogle.status, 200);
      assert.equal(intoGoogle.data.isNewUser, false);
      assert.equal(intoGoogle.data.user.uid, people.a.uid);
      assert.equal(intoGoogle.data.user.email, people.a.email);
      assert.deepEqual(intoGoogle.data.user.providers, ['email', 'google']);

      // 3. Mã email trước → Google sau: Google vào tài khoản email (uid không đổi), giữ email đã gõ.
      const typed = people.b.email.toUpperCase();
      await start(typed);
      const emailFirst = await verify(typed, mailer.lastCode(typed));
      assert.equal(emailFirst.data.isNewUser, true);
      await pool.query('UPDATE users SET display_name = $2 WHERE uid = $1', [
        emailFirst.data.user.uid,
        'Tên tự đặt',
      ]);
      const googleLater = await login('b');
      assert.equal(googleLater.isNewUser, false);
      assert.equal(googleLater.user.uid, emailFirst.data.user.uid);
      assert.equal(googleLater.user.email, typed);
      assert.equal(googleLater.user.displayName, 'Tên tự đặt', 'không ghi đè tên người dùng tự đặt');
      assert.deepEqual(googleLater.user.providers, ['email', 'google']);
      // Lần Google sau: tìm thẳng qua identity, không tạo thêm tài khoản google:<sub>.
      assert.equal((await login('b')).user.uid, emailFirst.data.user.uid);
      const ghost = await pool.query('SELECT 1 FROM users WHERE uid = $1', [people.b.uid]);
      assert.equal(ghost.rowCount, 0);

      // 4. Sai 5 lần thì mã bị khóa, kể cả nhập đúng sau đó.
      const locked = fresh('Khoa');
      await start(locked);
      const lockedCode = mailer.lastCode(locked);
      for (let left = 4; left >= 1; left--) {
        assert.equal((await verify(locked, wrong(lockedCode))).data.attemptsLeft, left);
      }
      assert.equal((await verify(locked, wrong(lockedCode))).data.code, 'CODE_LOCKED');
      assert.equal((await verify(locked, lockedCode)).data.code, 'CODE_LOCKED');

      // 5. Hết hạn.
      const late = fresh('Tre');
      await start(late);
      await pool.query(
        `UPDATE email_login_codes SET expires_at = NOW() - interval '1 second' WHERE email_key = $1`,
        [late.toLowerCase()],
      );
      assert.equal((await verify(late, mailer.lastCode(late))).data.code, 'CODE_EXPIRED');

      // 6. Hai request cùng lúc với một mã đúng: chỉ một bên đăng nhập được.
      const twice = fresh('Doi');
      await start(twice);
      const both = await Promise.all([
        verify(twice, mailer.lastCode(twice)),
        verify(twice, mailer.lastCode(twice)),
      ]);
      assert.deepEqual(both.map((r) => r.status).sort(), [200, 400]);
      const accounts = await pool.query('SELECT COUNT(*)::int AS n FROM users WHERE email_key = $1', [
        twice.toLowerCase(),
      ]);
      assert.equal(accounts.rows[0].n, 1);

      // 7. Gửi email lỗi → 503, mã bị xóa nên xin lại được ngay.
      const flaky = fresh('Loi');
      mailer.fail = 1;
      const failed = await start(flaky);
      assert.equal(failed.status, 503);
      assert.equal(failed.data.code, 'EMAIL_SEND_FAILED');
      assert.equal((await start(flaky)).status, 200);

      // 8. Tài khoản quản trị không vào bằng mã; tài khoản bị khóa báo ACCOUNT_LOCKED. Mã vẫn còn dùng được.
      await login('c');
      await pool.query(`UPDATE users SET role = 'admin' WHERE uid = $1`, [people.c.uid]);
      await start(people.c.email);
      const admin = await verify(people.c.email, mailer.lastCode(people.c.email));
      assert.equal(admin.status, 403);
      assert.equal(admin.data.code, 'ADMIN_EMAIL_LOGIN');
      await login('d');
      await pool.query('UPDATE users SET is_locked = TRUE WHERE uid = $1', [people.d.uid]);
      await start(people.d.email);
      const blocked = await verify(people.d.email, mailer.lastCode(people.d.email));
      assert.equal(blocked.status, 403);
      assert.equal(blocked.data.code, 'ACCOUNT_LOCKED');

      // 9. Dữ liệu vào không hợp lệ.
      assert.equal((await start('khong-phai-email')).data.code, 'VALIDATION_ERROR');
      assert.equal((await verify(newbie, '12ab56')).data.code, 'VALIDATION_ERROR');

      // Không lưu mã gốc trong DB.
      const stored = await pool.query('SELECT code_hash FROM email_login_codes WHERE email_key = $1', [
        newbie.toLowerCase(),
      ]);
      assert.ok(stored.rows.every((r) => /^[0-9a-f]{64}$/.test(r.code_hash) && !r.code_hash.includes(code)));
    } finally {
      const pattern = `%${run}%`;
      await pool.query('DELETE FROM email_login_codes WHERE email_key LIKE $1', [pattern]);
      await pool.query(`DELETE FROM users WHERE uid LIKE 'email:%' AND email_key LIKE $1`, [pattern]);
    }
  },
);
