-- Giai đoạn 4: @Memory, Kho @Skill hệ thống, lịch sử gọi AI/Agent (ai_usage_logs) cho Web Admin.

-- 1. Nhật ký gọi AI & Agent (bền vững trong PostgreSQL, thay cho chỉ đếm RAM)
CREATE TABLE IF NOT EXISTS ai_usage_logs (
    id          UUID         PRIMARY KEY,
    user_uid    VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL,
    action      VARCHAR(32)  NOT NULL,
    agent_id    VARCHAR(64),
    model       VARCHAR(80),
    tool_steps  SMALLINT     NOT NULL DEFAULT 0,
    status_code SMALLINT     NOT NULL DEFAULT 200,
    latency_ms  INTEGER      NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ai_logs_created ON ai_usage_logs (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ai_logs_user ON ai_usage_logs (user_uid, created_at DESC);

-- 2. Kho mẫu @Skill mặc định do Admin quản lý trên Web Admin
CREATE TABLE IF NOT EXISTS system_skills (
    id              UUID         PRIMARY KEY,
    slug            VARCHAR(64)  NOT NULL UNIQUE,
    title           VARCHAR(120) NOT NULL,
    description     VARCHAR(400) NOT NULL DEFAULT '',
    prompt_template TEXT         NOT NULL,
    target_agent    VARCHAR(32)  NOT NULL DEFAULT 'dieu-phoi',
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- Seed sẵn 3 mẫu @Skill phổ biến (chạy lại an toàn nhờ ON CONFLICT)
INSERT INTO system_skills (id, slug, title, description, prompt_template, target_agent)
VALUES
    (
        '00000000-0000-4000-8000-000000000001',
        'bien-ban-hop',
        'Biên bản họp',
        'Tóm tắt quyết định chính, việc cần làm theo người phụ trách và đề xuất nhắc lịch.',
        'Hãy đọc các ghi chú họp liên quan, tách rõ Quyết định đã chốt, Việc cần làm (ai làm, hạn nào), và đề xuất lời nhắc cho các hạn chót quan trọng.',
        'thu-ky'
    ),
    (
        '00000000-0000-4000-8000-000000000002',
        'de-cuong-on-thi',
        'Đề cương ôn thi',
        'Tổng hợp kiến thức trọng tâm, lỗ hổng cần xem lại và câu hỏi ôn tập theo mức độ.',
        'Hãy tìm các ghi chú cùng chủ đề môn học, chỉ ra phần kiến thức còn thiếu hoặc dễ nhầm, sau đó lập câu hỏi ôn tập từ dễ đến khó kèm đáp án ngắn gọn.',
        'hoc-tap'
    ),
    (
        '00000000-0000-4000-8000-000000000003',
        'kiem-tra-mau-thuan',
        'Soát lỗi & mâu thuẫn',
        'Đối chiếu ngày tháng, số liệu và công thức giữa các ghi chú để phát hiện điểm lệch nhau.',
        'Hãy rà kỹ các ghi chú liên quan để tìm mâu thuẫn (ngày hạn, số liệu, dấu công thức), thông tin lỗi thời hoặc sai rõ ràng, và đề xuất đoạn sửa ngắn gọn.',
        'kiem-tra'
    )
ON CONFLICT (slug) DO NOTHING;
