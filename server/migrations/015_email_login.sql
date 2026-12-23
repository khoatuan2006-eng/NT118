-- Đăng nhập bằng email + mã 6 số, và gộp tài khoản theo email với đăng nhập Google.
--
-- users.email giữ nguyên cách người dùng gõ (chỉ bỏ khoảng trắng đầu/cuối) để hiển thị.
-- users.email_key = lower(btrim(email)): chỉ dùng để so khớp, mỗi email (không phân biệt hoa thường)
-- thuộc tối đa một tài khoản.
ALTER TABLE users ADD COLUMN IF NOT EXISTS email_key VARCHAR(320);

-- Dữ liệu cũ có thể có nhiều tài khoản cùng email: chỉ tài khoản tạo sớm nhất nhận email_key,
-- các tài khoản còn lại để NULL (vẫn đăng nhập Google như cũ) để migration không lỗi giữa chừng.
UPDATE users u
   SET email_key = lower(btrim(u.email))
 WHERE u.email_key IS NULL
   AND u.email IS NOT NULL
   AND btrim(u.email) <> ''
   AND NOT EXISTS (
     SELECT 1 FROM users o
      WHERE o.uid <> u.uid
        AND o.email IS NOT NULL
        AND lower(btrim(o.email)) = lower(btrim(u.email))
        AND (o.created_at, o.uid) < (u.created_at, u.uid)
   );

CREATE UNIQUE INDEX IF NOT EXISTS uq_users_email_key ON users (email_key);

-- Một tài khoản có thể có nhiều cách đăng nhập. uid của tài khoản không bao giờ đổi
-- (ghi chú, thư mục, phòng... đều trỏ tới uid), nên cách đăng nhập được ghi riêng ở đây.
--   provider = 'google': subject = mã "sub" Google cấp (không đổi kể cả khi đổi email Google)
--   provider = 'email' : subject = email_key
CREATE TABLE IF NOT EXISTS user_identities (
  provider   VARCHAR(20)  NOT NULL,
  subject    VARCHAR(320) NOT NULL,
  uid        VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
  created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
  PRIMARY KEY (provider, subject)
);

CREATE INDEX IF NOT EXISTS idx_user_identities_uid ON user_identities (uid);

-- Tài khoản Google đang có (uid = 'google:<sub>'): thêm sẵn identity, không đổi uid.
INSERT INTO user_identities (provider, subject, uid)
SELECT 'google', substring(uid FROM 8), uid FROM users WHERE uid LIKE 'google:%'
ON CONFLICT DO NOTHING;

-- Mã đăng nhập gửi qua email. Chỉ lưu HMAC-SHA256 của mã, không lưu mã gốc.
CREATE TABLE IF NOT EXISTS email_login_codes (
  id          BIGSERIAL    PRIMARY KEY,
  email_key   VARCHAR(320) NOT NULL,
  code_hash   CHAR(64)     NOT NULL,
  attempts    SMALLINT     NOT NULL DEFAULT 0,
  expires_at  TIMESTAMPTZ  NOT NULL,
  consumed_at TIMESTAMPTZ,
  ip          VARCHAR(64),
  created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_email_login_codes_key ON email_login_codes (email_key, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_email_login_codes_ip ON email_login_codes (ip, created_at DESC);
