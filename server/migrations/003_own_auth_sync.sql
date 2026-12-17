-- Chặng 5: bỏ Firebase. Máy chủ tự cấp phiên đăng nhập, đồng bộ ghi chú/thư mục/ảnh bằng PostgreSQL.
-- Dữ liệu cũ chỉ là dữ liệu thử nên được xóa sạch (uid Firebase không còn dùng được).

TRUNCATE users CASCADE;

-- Phiên đăng nhập: mỗi thiết bị một dòng. Chỉ lưu SHA-256 của refresh token, không lưu token gốc.
CREATE TABLE IF NOT EXISTS sessions (
    id            UUID PRIMARY KEY,
    owner_uid     VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    refresh_hash  CHAR(64) NOT NULL UNIQUE,
    device_name   VARCHAR(120),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_used_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at    TIMESTAMPTZ NOT NULL,
    revoked_at    TIMESTAMPTZ,
    replaced_by   UUID
);
CREATE INDEX IF NOT EXISTS idx_sessions_owner ON sessions (owner_uid) WHERE revoked_at IS NULL;

-- Nhà cung cấp đăng nhập của tài khoản (google, sau này facebook).
ALTER TABLE users ADD COLUMN IF NOT EXISTS provider VARCHAR(20) NOT NULL DEFAULT 'google';

-- Ghi chú: thêm giờ nhắc ôn tập. Thư mục chỉ còn gán bằng folder_id (bỏ category dạng chuỗi).
ALTER TABLE notes ADD COLUMN IF NOT EXISTS reminder_at TIMESTAMPTZ;
ALTER TABLE notes DROP COLUMN IF EXISTS category CASCADE;

CREATE OR REPLACE FUNCTION public.notes_update_search_vector()
RETURNS trigger
LANGUAGE plpgsql AS
$$
BEGIN
    IF NEW.is_purged THEN
        NEW.search_vector := NULL;
    ELSE
        NEW.search_vector :=
            setweight(to_tsvector('simple', public.immutable_unaccent(coalesce(NEW.title, ''))), 'A') ||
            setweight(to_tsvector('simple', public.immutable_unaccent(coalesce(NEW.content, ''))), 'B');
    END IF;
    RETURN NEW;
END;
$$;
DROP TRIGGER IF EXISTS trg_notes_search_vector ON notes;
CREATE TRIGGER trg_notes_search_vector
BEFORE INSERT OR UPDATE OF title, content, is_purged
ON notes
FOR EACH ROW
EXECUTE FUNCTION public.notes_update_search_vector();

-- Thư mục: tên không trùng trong cùng một tài khoản (không tính thư mục đã xóa).
CREATE UNIQUE INDEX IF NOT EXISTS uq_folders_owner_name
    ON folders (owner_uid, lower(name)) WHERE is_deleted = FALSE;

-- Ảnh chèn trong ghi chú, định danh bằng tên file app đặt (<uuid>.jpg, giống link trong Markdown).
-- Tên là bất biến: một tên chỉ ứng với một ảnh, nên tải lại cùng tên được bỏ qua.
CREATE TABLE IF NOT EXISTS photos (
    owner_uid   VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    name        VARCHAR(64) NOT NULL,
    bytes       BYTEA NOT NULL,
    size_bytes  INTEGER NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (owner_uid, name)
);

-- Đồng bộ không dùng Idempotency-Key (gửi lại cùng nội dung đã an toàn nhờ so content_hash).
DROP TABLE IF EXISTS idempotency_keys;
