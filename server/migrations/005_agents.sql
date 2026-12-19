-- Agent con (docs/thiet-ke-subagent.md, mục 7).
-- Một run là một lần giao việc cho agent. Mỗi bước (lượt gọi model, lời gọi công cụ) ghi vào agent_steps
-- để app xem lại tiến độ. Kết quả agent là gợi ý (agent_outputs): người dùng chấp nhận hoặc bỏ qua,
-- agent không bao giờ tự ghi đè ghi chú.
CREATE TABLE IF NOT EXISTS agent_runs (
    id            UUID PRIMARY KEY,
    uid           VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    agent         VARCHAR(40)  NOT NULL,
    entry         VARCHAR(10)  NOT NULL CHECK (entry IN ('direct', 'event', 'open')),
    request       TEXT         NOT NULL,
    note_ids      UUID[]       NOT NULL DEFAULT '{}',
    status        VARCHAR(12)  NOT NULL DEFAULT 'running'
                  CHECK (status IN ('running', 'done', 'incomplete', 'failed')),
    reason        VARCHAR(40),
    budget_used   INT          NOT NULL DEFAULT 0,
    budget_limit  INT          NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    finished_at   TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_agent_runs_uid ON agent_runs (uid, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_runs_running ON agent_runs (status) WHERE status = 'running';

CREATE TABLE IF NOT EXISTS agent_steps (
    run_id      UUID NOT NULL REFERENCES agent_runs(id) ON DELETE CASCADE,
    seq         INT  NOT NULL,
    payload     JSONB NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (run_id, seq)
);

CREATE TABLE IF NOT EXISTS agent_outputs (
    id          UUID PRIMARY KEY,
    run_id      UUID NOT NULL UNIQUE REFERENCES agent_runs(id) ON DELETE CASCADE,
    uid         VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    agent       VARCHAR(40)  NOT NULL,
    -- Ghi chú chính mà kết quả gắn vào (để app hiện thẻ gợi ý dưới ghi chú đó). Có thể NULL.
    note_id     UUID REFERENCES notes(id) ON DELETE SET NULL,
    content     JSONB NOT NULL,
    status      VARCHAR(10) NOT NULL DEFAULT 'suggested' CHECK (status IN ('suggested', 'accepted', 'dismissed')),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    decided_at  TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_agent_outputs_note ON agent_outputs (uid, note_id, created_at DESC);
