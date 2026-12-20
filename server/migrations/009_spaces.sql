-- Phòng ghi chú nhóm: Phòng (spaces) → Buổi học/họp (space_sessions) → Thẻ ghi chú (space_posts)
-- → 👍 (space_post_votes) và Hỏi đáp (space_post_comments).
-- Dữ liệu phòng chỉ đọc/ghi trực tuyến qua REST, không đi qua /sync. Riêng "Fork" tạo một dòng notes
-- bình thường của người fork nên điện thoại nhận được ở lần /sync kế tiếp.

CREATE TABLE IF NOT EXISTS spaces (
    id             UUID PRIMARY KEY,
    owner_uid      VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    name           VARCHAR(120) NOT NULL,
    description    TEXT NOT NULL DEFAULT '',
    join_code      CHAR(6) NOT NULL,
    is_archived    BOOLEAN NOT NULL DEFAULT FALSE,  -- chủ phòng lưu trữ: chỉ đọc
    is_locked      BOOLEAN NOT NULL DEFAULT FALSE,  -- Admin khóa vì vi phạm: chỉ đọc, không vào thêm được
    locked_reason  TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_spaces_join_code UNIQUE (join_code)
);
CREATE INDEX IF NOT EXISTS idx_spaces_owner ON spaces (owner_uid);
CREATE INDEX IF NOT EXISTS idx_spaces_created ON spaces (created_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS space_members (
    space_id   UUID NOT NULL REFERENCES spaces(id) ON DELETE CASCADE,
    user_uid   VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    role       VARCHAR(10) NOT NULL DEFAULT 'member' CHECK (role IN ('host', 'member')),
    joined_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (space_id, user_uid)
);
CREATE INDEX IF NOT EXISTS idx_space_members_user ON space_members (user_uid);

-- Mỗi buổi học / cuộc họp có một "Bản tổng hợp chuẩn" (Master Note) ghim đầu buổi.
-- master_version tăng mỗi lần sửa, dùng làm ETag/If-Match khi nhiều host cùng sửa.
CREATE TABLE IF NOT EXISTS space_sessions (
    id                 UUID PRIMARY KEY,
    space_id           UUID NOT NULL REFERENCES spaces(id) ON DELETE CASCADE,
    created_by         VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL,
    title              VARCHAR(200) NOT NULL,
    master_markdown    TEXT NOT NULL DEFAULT '',
    master_version     INTEGER NOT NULL DEFAULT 0,
    master_updated_by  VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL,
    master_updated_at  TIMESTAMPTZ,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_space_sessions_space ON space_sessions (space_id, created_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS space_posts (
    id            UUID PRIMARY KEY,
    session_id    UUID NOT NULL REFERENCES space_sessions(id) ON DELETE CASCADE,
    author_uid    VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    title         VARCHAR(300) NOT NULL DEFAULT '',
    content       TEXT NOT NULL DEFAULT '',
    upvote_count  INTEGER NOT NULL DEFAULT 0 CHECK (upvote_count >= 0),
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,
    deleted_at    TIMESTAMPTZ,
    deleted_by    VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_space_posts_new
    ON space_posts (session_id, created_at DESC, id DESC) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_space_posts_top
    ON space_posts (session_id, upvote_count DESC, created_at DESC, id DESC) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_space_posts_author ON space_posts (author_uid);
CREATE INDEX IF NOT EXISTS idx_space_posts_created ON space_posts (created_at);

CREATE TABLE IF NOT EXISTS space_post_votes (
    post_id     UUID NOT NULL REFERENCES space_posts(id) ON DELETE CASCADE,
    user_uid    VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (post_id, user_uid)
);
CREATE INDEX IF NOT EXISTS idx_space_post_votes_user ON space_post_votes (user_uid);

CREATE TABLE IF NOT EXISTS space_post_comments (
    id          UUID PRIMARY KEY,
    post_id     UUID NOT NULL REFERENCES space_posts(id) ON DELETE CASCADE,
    author_uid  VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    content     TEXT NOT NULL,
    is_deleted  BOOLEAN NOT NULL DEFAULT FALSE,
    deleted_at  TIMESTAMPTZ,
    deleted_by  VARCHAR(128) REFERENCES users(uid) ON DELETE SET NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_space_post_comments_post ON space_post_comments (post_id, created_at, id);
CREATE INDEX IF NOT EXISTS idx_space_post_comments_author ON space_post_comments (author_uid);

-- Ghi chú cá nhân được fork từ một thẻ trong phòng (thẻ bị xóa hẳn thì chỉ mất liên kết).
ALTER TABLE notes ADD COLUMN IF NOT EXISTS forked_from_post_id UUID REFERENCES space_posts(id) ON DELETE SET NULL;
CREATE INDEX IF NOT EXISTS idx_notes_forked_from ON notes (forked_from_post_id) WHERE forked_from_post_id IS NOT NULL;
