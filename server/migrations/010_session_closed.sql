-- Hỗ trợ đóng buổi học / phiên họp (chủ phòng khóa thả thẻ mới khi chốt biên bản)
ALTER TABLE space_sessions
    ADD COLUMN IF NOT EXISTS is_closed BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE space_sessions
    ADD COLUMN IF NOT EXISTS closed_at TIMESTAMPTZ;
