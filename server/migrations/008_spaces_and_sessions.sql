-- Không gian ghi chú nhóm (Phòng -> Buổi -> Thẻ ghi chú, Upvote, Bình luận, Fork)
-- Các bảng của Web Admin (phân quyền, báo cáo vi phạm) nằm ở 008_admin_roles và 010_ai_reports_audit.

-- 1. Cột phân quyền và khóa tài khoản của users nằm ở 008_admin_roles.sql.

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

-- 8. Bảng content_reports nằm ở 010_ai_reports_audit.sql.

-- 9. Ghi vết khi người dùng Fork một thẻ ghi chú từ phòng nhóm về bảng notes cá nhân
ALTER TABLE notes
    ADD COLUMN IF NOT EXISTS forked_from_post_id UUID REFERENCES space_posts(id) ON DELETE SET NULL;
