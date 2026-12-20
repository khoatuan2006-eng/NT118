-- Chạy ngay trước 010_ai_reports_audit.sql (thứ tự theo tên file).
-- Database từng chạy bản cũ của nhánh Phòng/Buổi đã có content_reports và ai_usage_logs theo thiết kế
-- khác; 010 chỉ "CREATE TABLE IF NOT EXISTS" nên sẽ vấp khi tạo chỉ mục trên cột chưa có.
-- Ở đây đưa hai bảng đó về đúng thiết kế của 010. Database mới hoặc database đã chạy 010 thì không đổi gì.
DO $$
BEGIN
  -- Nhật ký AI chỉ phục vụ thống kê: bảng kiểu cũ (id UUID, có agent_id) thì bỏ để 010 tạo lại.
  IF EXISTS (SELECT 1 FROM information_schema.columns
              WHERE table_schema = current_schema() AND table_name = 'ai_usage_logs' AND column_name = 'agent_id') THEN
    DROP TABLE ai_usage_logs;
  END IF;

  -- Báo cáo vi phạm kiểu cũ (chưa có space_id): giữ dữ liệu, bổ sung cột còn thiếu.
  IF EXISTS (SELECT 1 FROM information_schema.tables
              WHERE table_schema = current_schema() AND table_name = 'content_reports')
     AND NOT EXISTS (SELECT 1 FROM information_schema.columns
              WHERE table_schema = current_schema() AND table_name = 'content_reports' AND column_name = 'space_id') THEN
    ALTER TABLE content_reports
      ADD COLUMN space_id UUID REFERENCES spaces(id) ON DELETE CASCADE,
      ADD COLUMN action VARCHAR(20) CHECK (action IN ('none', 'remove_content', 'lock_space')),
      ADD COLUMN resolution_note TEXT,
      ALTER COLUMN reporter_uid DROP NOT NULL;
    ALTER TABLE content_reports DROP CONSTRAINT IF EXISTS content_reports_reporter_uid_fkey;
    ALTER TABLE content_reports
      ADD CONSTRAINT content_reports_reporter_uid_fkey FOREIGN KEY (reporter_uid) REFERENCES users(uid) ON DELETE SET NULL;
    UPDATE content_reports r SET space_id = CASE r.target_type
        WHEN 'space' THEN r.target_id
        WHEN 'post' THEN (SELECT ss.space_id FROM space_posts p JOIN space_sessions ss ON ss.id = p.session_id
                           WHERE p.id = r.target_id)
        ELSE (SELECT ss.space_id FROM space_post_comments c JOIN space_posts p ON p.id = c.post_id
                JOIN space_sessions ss ON ss.id = p.session_id WHERE c.id = r.target_id)
      END;
    -- 010 tạo chỉ mục duy nhất cho báo cáo đang chờ: gộp các báo cáo trùng trước.
    DELETE FROM content_reports r USING content_reports o
     WHERE r.status = 'pending' AND o.status = 'pending' AND r.reporter_uid = o.reporter_uid
       AND r.target_type = o.target_type AND r.target_id = o.target_id
       AND (r.created_at, r.id) > (o.created_at, o.id);
  END IF;
END $$;
