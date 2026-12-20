-- Web Admin đăng nhập bằng email + mật khẩu (không cần Google).
-- Chỉ tài khoản role = 'admin' có mật khẩu; đặt bằng: npm run admin -- password <email>
-- password_hash dạng "scrypt$N$r$p$<salt>$<hash>" (server/src/auth/passwords.js), không bao giờ lưu mật khẩu gốc.
ALTER TABLE users ADD COLUMN IF NOT EXISTS password_hash TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS password_updated_at TIMESTAMPTZ;

-- Tìm Admin theo email khi đăng nhập.
CREATE INDEX IF NOT EXISTS idx_users_admin_email ON users (lower(email)) WHERE role = 'admin';
