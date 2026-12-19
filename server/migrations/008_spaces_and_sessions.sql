-- Không gian ghi chú nhóm (Phòng -> Buổi -> Thẻ ghi chú, Upvote, Bình luận, Fork)
-- Kèm các cột/bảng nền tảng cho Web Admin (phân quyền user, khóa tài khoản/phòng, báo cáo vi phạm).

-- 1. Mở rộng users cho Web Admin
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS role VARCHAR(16) NOT NULL DEFAULT 'user';
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS is_locked BOOLEAN NOT NULL DEFAULT FALSE;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_users_role'
    ) THEN
        ALTER TABLE users
            ADD CONSTRAINT chk_users_role CHECK (role IN ('user', 'admin'));
    END IF;
END $$;

-- 2. Phòng nhóm (Lớp học / Nhóm đồ án / Dự án họp)
CREATE TABLE IF NOT EXISTS spaces (
    id          UUID PRIMARY KEY,
    owner_uid   VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    name        VARCHAR(160) NOT NULL,
    description VARCHAR(500) NOT NULL DEFAULT '',
    join_code   VARCHAR(12)  NOT NULL UNIQUE,
    is_archived BOOLEAN      NOT NULL DEFAULT FALSE,
    is_locked   BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- 3. Thành viên trong phòng
CREATE TABLE IF NOT EXISTS space_members (
    space_id  UUID         NOT NULL REFERENCES spaces(id) ON DELETE CASCADE,
    user_uid  VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    role      VARCHAR(12)  NOT NULL CHECK (role IN ('host', 'member')),
    joined_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    PRIMARY KEY (space_id, user_uid)
);

CREATE INDEX IF NOT EXISTS idx_space_members_user ON space_members (user_uid);

-- 4. Buổi học / Phiên họp bên trong phòng
CREATE TABLE IF NOT EXISTS space_sessions (
    id                UUID PRIMARY KEY,
    space_id          UUID         NOT NULL REFERENCES spaces(id) ON DELETE CASCADE,
    created_by        VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    title             VARCHAR(240) NOT NULL,
    master_markdown   TEXT,
    master_updated_at TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_sessions_space ON space_sessions (space_id, created_at DESC);

-- 5. Thẻ ghi chú thả nhanh trong từng buổi
CREATE TABLE IF NOT EXISTS space_posts (
    id           UUID PRIMARY KEY,
    session_id   UUID         NOT NULL REFERENCES space_sessions(id) ON DELETE CASCADE,
    author_uid   VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    title        VARCHAR(300) NOT NULL DEFAULT '',
    content      TEXT         NOT NULL,
    upvote_count INTEGER      NOT NULL DEFAULT 0,
    is_deleted   BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_posts_session
    ON space_posts (session_id, upvote_count DESC, created_at ASC)
    WHERE is_deleted = FALSE;

-- 6. Upvote thẻ ghi chú chất lượng
CREATE TABLE IF NOT EXISTS space_post_votes (
    post_id    UUID         NOT NULL REFERENCES space_posts(id) ON DELETE CASCADE,
    user_uid   VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    PRIMARY KEY (post_id, user_uid)
);

-- 7. Bình luận / hỏi đáp gắn trực tiếp vào từng thẻ ghi chú
CREATE TABLE IF NOT EXISTS space_post_comments (
    id         UUID PRIMARY KEY,
    post_id    UUID         NOT NULL REFERENCES space_posts(id) ON DELETE CASCADE,
    author_uid VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    content    TEXT         NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_comments_post ON space_post_comments (post_id, created_at ASC);

-- 8. Báo cáo nội dung vi phạm trong phòng nhóm (cho Web Admin kiểm duyệt)
CREATE TABLE IF NOT EXISTS content_reports (
    id           UUID PRIMARY KEY,
    reporter_uid VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    target_type  VARCHAR(16)  NOT NULL CHECK (target_type IN ('space', 'post', 'comment')),
    target_id    UUID         NOT NULL,
    reason       TEXT         NOT NULL,
    status       VARCHAR(16)  NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'resolved', 'dismissed')),
    resolved_by  VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    resolved_at  TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_reports_status ON content_reports (status, created_at DESC);

-- 9. Ghi vết khi người dùng Fork một thẻ ghi chú từ phòng nhóm về bảng notes cá nhân
ALTER TABLE notes
    ADD COLUMN IF NOT EXISTS forked_from_post_id UUID REFERENCES space_posts(id) ON DELETE SET NULL;
