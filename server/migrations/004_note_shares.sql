-- Chia sẻ ghi chú: chủ ghi chú cho người dùng khác xem (view) hoặc sửa (edit).
-- Thu hồi không xóa dòng mà đặt revoked_at, để máy người nhận biết mà gỡ ghi chú (qua /sync).
-- server_seq của dòng chia sẻ tăng mỗi lần tạo/đổi quyền/thu hồi, nên người nhận thấy thay đổi
-- dù bản thân ghi chú không đổi.
CREATE TABLE IF NOT EXISTS note_shares (
    note_id     UUID NOT NULL REFERENCES notes(id) ON DELETE CASCADE,
    owner_uid   VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    user_uid    VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    role        VARCHAR(10) NOT NULL CHECK (role IN ('view', 'edit')),
    server_seq  BIGINT NOT NULL DEFAULT nextval('sync_seq_global'),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    revoked_at  TIMESTAMPTZ,
    PRIMARY KEY (note_id, user_uid),
    CONSTRAINT chk_share_not_self CHECK (owner_uid <> user_uid)
);

CREATE INDEX IF NOT EXISTS idx_note_shares_user ON note_shares (user_uid, server_seq);
CREATE INDEX IF NOT EXISTS idx_note_shares_owner ON note_shares (owner_uid);

-- Tìm người nhận theo email (không phân biệt hoa thường).
CREATE INDEX IF NOT EXISTS idx_users_email_lower ON users (lower(email));
