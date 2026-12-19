-- Bản ghi âm gắn vào ghi chú (audio/<uuid>.m4a), lưu giống bảng photos.
CREATE TABLE IF NOT EXISTS audio_files (
    owner_uid   VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    name        VARCHAR(64) NOT NULL,
    bytes       BYTEA NOT NULL,
    size_bytes  INTEGER NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (owner_uid, name)
);
