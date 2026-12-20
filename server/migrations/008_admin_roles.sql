-- Web Admin: phân quyền quản trị và khóa tài khoản.
-- role: 'user' | 'admin'. Email trong biến môi trường ADMIN_EMAILS được tự gán 'admin' khi đăng nhập.
-- Khóa tài khoản: không đăng nhập/làm mới phiên được, mọi API trả 403 ACCOUNT_LOCKED.
ALTER TABLE users ADD COLUMN IF NOT EXISTS role VARCHAR(16) NOT NULL DEFAULT 'user'
    CONSTRAINT chk_users_role CHECK (role IN ('user', 'admin'));
ALTER TABLE users ADD COLUMN IF NOT EXISTS is_locked BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS locked_reason TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS locked_at TIMESTAMPTZ;

-- Danh sách người dùng trên Web Admin: mới tạo trước, phân trang keyset (created_at, uid).
CREATE INDEX IF NOT EXISTS idx_users_created ON users (created_at DESC, uid DESC);
CREATE INDEX IF NOT EXISTS idx_users_admins ON users (role) WHERE role = 'admin';

-- Thống kê người dùng hoạt động theo ngày (mỗi lần làm mới phiên tạo một dòng sessions mới)
-- và dọn phiên đã hết hạn.
CREATE INDEX IF NOT EXISTS idx_sessions_created ON sessions (created_at);
CREATE INDEX IF NOT EXISTS idx_sessions_expires ON sessions (expires_at);
