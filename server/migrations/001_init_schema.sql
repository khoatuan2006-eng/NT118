-- Extension hỗ trợ tìm kiếm tiếng Việt không dấu và tìm chuỗi con (kể cả ký hiệu LaTeX)
CREATE EXTENSION IF NOT EXISTS unaccent;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Bọc unaccent thành IMMUTABLE để dùng an toàn trong expression index và trigger
CREATE OR REPLACE FUNCTION public.immutable_unaccent(text)
RETURNS text
LANGUAGE sql
IMMUTABLE PARALLEL SAFE STRICT AS
$$
    SELECT public.unaccent('public.unaccent', $1);
$$;

-- Sequence toàn cục tăng đơn điệu dùng làm con trỏ đồng bộ gia tăng (GET /api/v1/sync/pull)
CREATE SEQUENCE IF NOT EXISTS sync_seq_global START 1;

-- 1. Người dùng (ánh xạ trực tiếp Firebase Auth UID)
CREATE TABLE IF NOT EXISTS users (
    uid            VARCHAR(128) PRIMARY KEY,
    email          VARCHAR(320),
    display_name   VARCHAR(200),
    photo_url      TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_login_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 2. Thư mục (hỗ trợ đa cấp và màu sắc)
CREATE TABLE IF NOT EXISTS folders (
    id             UUID PRIMARY KEY,
    owner_uid      VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    parent_id      UUID REFERENCES folders(id) ON DELETE SET NULL,
    name           VARCHAR(120) NOT NULL,
    color_hex      VARCHAR(9),
    version        BIGINT NOT NULL DEFAULT 1,
    server_seq     BIGINT NOT NULL DEFAULT nextval('sync_seq_global'),
    is_deleted     BOOLEAN NOT NULL DEFAULT FALSE,
    deleted_at     TIMESTAMPTZ,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_folder_not_self_parent CHECK (parent_id IS NULL OR parent_id <> id)
);

-- 3. Ghi chú trung tâm (giữ cả category cho tương thích NoteEntity hiện tại và folder_id cho mở rộng)
CREATE TABLE IF NOT EXISTS notes (
    id               UUID PRIMARY KEY,
    owner_uid        VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    folder_id        UUID REFERENCES folders(id) ON DELETE SET NULL,
    category         VARCHAR(120) NOT NULL DEFAULT '',
    title            VARCHAR(500) NOT NULL DEFAULT '',
    content          TEXT NOT NULL DEFAULT '',
    content_hash     CHAR(64) NOT NULL,
    is_pinned        BOOLEAN NOT NULL DEFAULT FALSE,
    is_conflict_copy BOOLEAN NOT NULL DEFAULT FALSE,
    conflict_of_id   UUID REFERENCES notes(id) ON DELETE SET NULL,
    version          BIGINT NOT NULL DEFAULT 1,
    server_seq       BIGINT NOT NULL DEFAULT nextval('sync_seq_global'),
    is_deleted       BOOLEAN NOT NULL DEFAULT FALSE,
    deleted_at       TIMESTAMPTZ,
    is_purged        BOOLEAN NOT NULL DEFAULT FALSE,
    purged_at        TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    search_vector    TSVECTOR,
    CONSTRAINT chk_purge_implies_deleted CHECK (NOT is_purged OR is_deleted)
);

-- 4. Bảng khóa chống trùng request (Idempotency-Key & opId của Outbox)
CREATE TABLE IF NOT EXISTS idempotency_keys (
    owner_uid        VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    idempotency_key  VARCHAR(128) NOT NULL,
    endpoint         VARCHAR(120) NOT NULL,
    request_hash     CHAR(64) NOT NULL,
    status_code      SMALLINT NOT NULL,
    response_body    JSONB NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at       TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (owner_uid, idempotency_key)
);

-- Chỉ mục tối ưu cho danh sách, thùng rác, đồng bộ và tìm kiếm tiếng Việt
CREATE INDEX IF NOT EXISTS idx_notes_owner_active
    ON notes (owner_uid, is_pinned DESC, updated_at DESC, id DESC)
    WHERE is_deleted = FALSE AND is_purged = FALSE;

CREATE INDEX IF NOT EXISTS idx_notes_owner_trash
    ON notes (owner_uid, deleted_at DESC, id DESC)
    WHERE is_deleted = TRUE AND is_purged = FALSE;

CREATE INDEX IF NOT EXISTS idx_notes_owner_sync
    ON notes (owner_uid, server_seq ASC);

CREATE INDEX IF NOT EXISTS idx_notes_owner_folder
    ON notes (owner_uid, folder_id)
    WHERE is_deleted = FALSE AND is_purged = FALSE;

CREATE INDEX IF NOT EXISTS idx_folders_owner_sync
    ON folders (owner_uid, server_seq ASC);

CREATE INDEX IF NOT EXISTS idx_notes_search_gin
    ON notes USING GIN (search_vector);

CREATE INDEX IF NOT EXISTS idx_notes_title_trgm
    ON notes USING GIN (lower(public.immutable_unaccent(title)) gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_idempotency_expires
    ON idempotency_keys (expires_at);