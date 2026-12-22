-- Liên kết tùy chọn giữa thư mục cá nhân và phòng học theo từng tài khoản.
-- Thành viên khác trong phòng không thấy ánh xạ hay nội dung thư mục này.
CREATE TABLE IF NOT EXISTS space_folder_links (
  user_uid   VARCHAR(128) NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
  space_id   UUID         NOT NULL REFERENCES spaces(id) ON DELETE CASCADE,
  folder_id  UUID         NOT NULL REFERENCES folders(id) ON DELETE CASCADE,
  updated_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
  PRIMARY KEY (user_uid, space_id)
);

CREATE INDEX IF NOT EXISTS idx_space_folder_links_folder
  ON space_folder_links (user_uid, folder_id);

-- Tự gỡ ánh xạ khi thành viên rời phòng hoặc xóa mềm thư mục, giữ nguyên phòng và ghi chú.
CREATE OR REPLACE FUNCTION revoke_space_folder_link() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_TABLE_NAME = 'space_members' THEN
    DELETE FROM space_folder_links
     WHERE space_id = OLD.space_id AND user_uid = OLD.user_uid;
  ELSE
    DELETE FROM space_folder_links
     WHERE folder_id = NEW.id AND user_uid = NEW.owner_uid;
  END IF;
  RETURN NULL;
END $$;

DROP TRIGGER IF EXISTS trg_revoke_folder_link_on_leave ON space_members;
CREATE TRIGGER trg_revoke_folder_link_on_leave
  AFTER DELETE ON space_members
  FOR EACH ROW EXECUTE FUNCTION revoke_space_folder_link();

DROP TRIGGER IF EXISTS trg_revoke_folder_link_on_folder_trash ON folders;
CREATE TRIGGER trg_revoke_folder_link_on_folder_trash
  AFTER UPDATE OF is_deleted ON folders
  FOR EACH ROW WHEN (NEW.is_deleted AND NOT OLD.is_deleted)
  EXECUTE FUNCTION revoke_space_folder_link();
