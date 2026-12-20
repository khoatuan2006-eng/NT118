-- Gộp nhánh Phòng/Buổi với main (PR #20: Web Admin, đăng nhập mật khẩu, nhật ký AI).
-- Hai bên từng tạo các bảng Phòng nhóm với cột khác nhau; tùy database đã chạy bên nào trước,
-- file này bổ sung để mọi database có đủ cột cho cả code Phòng/Buổi lẫn Web Admin.

-- Web Admin khóa phòng kèm lý do.
ALTER TABLE spaces ADD COLUMN IF NOT EXISTS locked_reason TEXT;

-- Bản tổng hợp: Web Admin đọc version và người sửa cuối; Phòng/Buổi ghi NULL khi chưa có bản chung.
ALTER TABLE space_sessions ADD COLUMN IF NOT EXISTS master_version INTEGER NOT NULL DEFAULT 0;
ALTER TABLE space_sessions
  ADD COLUMN IF NOT EXISTS master_updated_by VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL;
ALTER TABLE space_sessions ALTER COLUMN master_markdown DROP NOT NULL;
ALTER TABLE space_sessions ALTER COLUMN master_markdown DROP DEFAULT;
UPDATE space_sessions SET master_markdown = NULL WHERE master_markdown = '';

-- Admin gỡ thẻ và bình luận vi phạm (xóa mềm, ghi người gỡ).
ALTER TABLE space_posts ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;
ALTER TABLE space_posts
  ADD COLUMN IF NOT EXISTS deleted_by VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL;
ALTER TABLE space_posts ALTER COLUMN content SET DEFAULT '';
ALTER TABLE space_post_comments ADD COLUMN IF NOT EXISTS is_deleted BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE space_post_comments ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;
ALTER TABLE space_post_comments
  ADD COLUMN IF NOT EXISTS deleted_by VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL;

-- Kho @Skill: app gợi ý agent phù hợp cho từng mẫu.
ALTER TABLE system_skills ADD COLUMN IF NOT EXISTS target_agent VARCHAR(32) NOT NULL DEFAULT 'dieu-phoi';
UPDATE system_skills SET target_agent = 'thu-ky' WHERE slug IN ('chot-bien-ban-hop', 'bien-ban-hop');
UPDATE system_skills SET target_agent = 'hoc-tap' WHERE slug = 'de-cuong-on-thi';
UPDATE system_skills SET target_agent = 'kiem-tra' WHERE slug IN ('doi-chieu-mau-thuan', 'kiem-tra-mau-thuan');

-- Web Admin nhận diện lỗi trùng theo tên ràng buộc của main; database kiểu cũ dùng tên mặc định.
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'system_skills_slug_key'
              AND conrelid = 'system_skills'::regclass) THEN
    ALTER TABLE system_skills RENAME CONSTRAINT system_skills_slug_key TO uq_system_skills_slug;
  END IF;
  IF EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'spaces_join_code_key'
              AND conrelid = 'spaces'::regclass) THEN
    ALTER TABLE spaces RENAME CONSTRAINT spaces_join_code_key TO uq_spaces_join_code;
  END IF;
END $$;
