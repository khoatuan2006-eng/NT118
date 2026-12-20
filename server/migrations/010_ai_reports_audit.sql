-- Agentic Harness & Web Admin: nhật ký gọi AI, kho @Skill mặc định, báo cáo vi phạm, nhật ký quản trị.

-- Mỗi lần gọi /ai/* hoặc /ai/agent/run ghi một dòng (thay cho bộ đếm trong RAM mất khi tắt server).
-- tool_steps: [{ "tool": "search_notes", "ok": true, "ms": 12 }, ...] của vòng lặp Agent.
CREATE TABLE IF NOT EXISTS ai_usage_logs (
    id           BIGSERIAL PRIMARY KEY,
    user_uid     VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL,
    space_id     UUID REFERENCES spaces(id) ON DELETE SET NULL,
    action       VARCHAR(20) NOT NULL
                 CHECK (action IN ('chat', 'summarize', 'explain', 'check', 'agent_run')),
    skill_slug   VARCHAR(60),
    model        VARCHAR(80),
    tool_steps   JSONB NOT NULL DEFAULT '[]'::jsonb,
    status_code  SMALLINT NOT NULL,
    error_code   VARCHAR(40),
    latency_ms   INTEGER NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_ai_usage_created ON ai_usage_logs (created_at);
CREATE INDEX IF NOT EXISTS idx_ai_usage_user ON ai_usage_logs (user_uid, created_at);

-- Kho mẫu @Skill do Admin cấu hình, đẩy xuống mọi người dùng qua GET /api/v1/ai/skills.
-- prompt_template có thể chứa {{input}} (chỗ chèn yêu cầu của người dùng).
CREATE TABLE IF NOT EXISTS system_skills (
    id               UUID PRIMARY KEY,
    slug             VARCHAR(60) NOT NULL,
    title            VARCHAR(120) NOT NULL,
    description      TEXT NOT NULL DEFAULT '',
    prompt_template  TEXT NOT NULL,
    is_active        BOOLEAN NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_system_skills_slug UNIQUE (slug)
);

INSERT INTO system_skills (id, slug, title, description, prompt_template) VALUES
(
    gen_random_uuid(),
    'chot-bien-ban-hop',
    'Chốt biên bản họp',
    'Tổng hợp buổi họp thành biên bản: quyết định, việc cần làm, hạn chót.',
    'Hãy chốt biên bản cho buổi họp. Dùng công cụ get_space_digest để đọc Bản tổng hợp chuẩn và các thẻ được 👍 nhiều nhất của buổi. '
    || 'Trình bày: ## Mục tiêu, ## Quyết định đã chốt, ## Việc cần làm (người phụ trách, hạn chót), ## Vấn đề còn mở. '
    || 'Nếu có hạn chót rõ ràng, đề xuất đặt nhắc lịch bằng propose_reminder.' || E'\n\n' || 'Yêu cầu thêm: {{input}}'
),
(
    gen_random_uuid(),
    'de-cuong-on-thi',
    'Soạn đề cương ôn thi',
    'Gom ghi chú cũ và tài liệu trong phòng thành đề cương ôn tập.',
    'Soạn đề cương ôn thi. Dùng search_notes để tìm ghi chú cũ liên quan và get_space_digest nếu đang ở trong phòng nhóm. '
    || 'Trình bày: ## Khái niệm chính, ## Công thức cần nhớ (viết trong $$...$$), ## Dạng bài thường gặp, ## 5 câu hỏi tự kiểm tra.'
    || E'\n\n' || 'Chủ đề: {{input}}'
),
(
    gen_random_uuid(),
    'doi-chieu-mau-thuan',
    'Đối chiếu mâu thuẫn',
    'So ghi chú cá nhân với Bản tổng hợp chuẩn của buổi, chỉ ra chỗ lệch.',
    'So sánh ghi chú đang mở của người dùng (dùng read_note) với Bản tổng hợp chuẩn của buổi (dùng get_space_digest). '
    || 'Liệt kê từng chỗ mâu thuẫn hoặc thiếu sót kèm trích dẫn ngắn. Nếu cần sửa ghi chú, dùng propose_note_edit để đề xuất bản sửa; '
    || 'không tự ghi đè.' || E'\n\n' || 'Ghi chú thêm: {{input}}'
)
ON CONFLICT (slug) DO NOTHING;

-- Báo cáo vi phạm trong Phòng nhóm. space_id lưu sẵn để lọc và đếm báo cáo theo phòng.
-- Mỗi người chỉ có một báo cáo đang chờ cho cùng một nội dung.
CREATE TABLE IF NOT EXISTS content_reports (
    id               UUID PRIMARY KEY,
    reporter_uid     VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL,
    space_id         UUID REFERENCES spaces(id) ON DELETE CASCADE,
    target_type      VARCHAR(10) NOT NULL CHECK (target_type IN ('space', 'post', 'comment')),
    target_id        UUID NOT NULL,
    reason           TEXT NOT NULL,
    status           VARCHAR(12) NOT NULL DEFAULT 'pending'
                     CHECK (status IN ('pending', 'resolved', 'dismissed')),
    action           VARCHAR(20) CHECK (action IN ('none', 'remove_content', 'lock_space')),
    resolution_note  TEXT,
    resolved_by      VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    resolved_at      TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_content_reports_status ON content_reports (status, created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_content_reports_target ON content_reports (target_type, target_id);
CREATE INDEX IF NOT EXISTS idx_content_reports_space ON content_reports (space_id) WHERE status = 'pending';
CREATE UNIQUE INDEX IF NOT EXISTS uq_content_reports_pending
    ON content_reports (reporter_uid, target_type, target_id) WHERE status = 'pending';

-- Nhật ký thao tác của Admin (khóa tài khoản, đổi quyền, xử lý báo cáo, dọn dung lượng...).
CREATE TABLE IF NOT EXISTS admin_audit_logs (
    id           BIGSERIAL PRIMARY KEY,
    admin_uid    VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL,
    action       VARCHAR(40) NOT NULL,
    target_type  VARCHAR(20),
    target_id    VARCHAR(128),
    detail       JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_admin_audit_created ON admin_audit_logs (created_at DESC, id DESC);
