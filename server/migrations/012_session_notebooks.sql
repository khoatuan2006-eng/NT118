-- NULL denotes the old, explicitly posted excerpt. Never expand it to the whole note.
ALTER TABLE space_posts
  ADD COLUMN visibility text CHECK (visibility IN ('private','ai','room')),
  ADD COLUMN frozen_version bigint,
  ADD CONSTRAINT linked_note_required CHECK (visibility IS NULL OR source_note_id IS NOT NULL);
ALTER TABLE space_posts ALTER COLUMN title TYPE text;
CREATE UNIQUE INDEX one_notebook_per_session ON space_posts (session_id,author_uid)
  WHERE visibility IS NOT NULL AND NOT is_deleted;
CREATE INDEX session_note_links ON space_posts(source_note_id) WHERE visibility IS NOT NULL AND NOT is_deleted;

-- Stable post id for comments and citations. An open session reads the current synced
-- version. Once closed it uses the snapshot taken by updateSession.
CREATE VIEW session_sources AS
 SELECT p.id,p.session_id,p.author_uid,p.source_note_id,p.visibility,p.created_at,
        p.upvote_count,p.is_deleted,
        CASE WHEN p.visibility IS NULL OR ss.is_closed THEN p.title ELSE n.title END AS title,
        CASE WHEN p.visibility IS NULL OR ss.is_closed THEN p.content ELSE n.content END AS content,
        CASE WHEN p.visibility IS NULL OR ss.is_closed THEN p.updated_at ELSE n.updated_at END AS updated_at,
        CASE WHEN p.visibility IS NULL THEN 0 WHEN ss.is_closed THEN p.frozen_version ELSE n.version END AS revision
 FROM space_posts p JOIN space_sessions ss ON ss.id=p.session_id
 LEFT JOIN notes n ON n.id=p.source_note_id AND n.owner_uid=p.author_uid AND p.visibility IS NOT NULL
 WHERE NOT p.is_deleted AND (
   p.visibility IS NULL OR (p.visibility IN ('ai','room') AND NOT n.is_deleted AND NOT n.is_purged
    AND EXISTS (SELECT 1 FROM space_members m WHERE m.space_id=ss.space_id AND m.user_uid=p.author_uid))
 );

-- Leaving or trashing a note revokes the link even if the user rejoins or restores it.
CREATE FUNCTION revoke_session_notebook() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_TABLE_NAME='space_members' THEN
   UPDATE space_posts p SET is_deleted=true,title='',content=''
   FROM space_sessions ss WHERE p.session_id=ss.id AND ss.space_id=OLD.space_id
     AND p.author_uid=OLD.user_uid AND p.visibility IS NOT NULL AND NOT p.is_deleted;
 ELSE
   UPDATE space_posts SET is_deleted=true,title='',content=''
   WHERE source_note_id=OLD.id AND author_uid=OLD.owner_uid AND visibility IS NOT NULL AND NOT is_deleted;
 END IF;
 RETURN NULL;
END $$;
CREATE TRIGGER revoke_on_leave AFTER DELETE ON space_members
 FOR EACH ROW EXECUTE FUNCTION revoke_session_notebook();
CREATE TRIGGER revoke_on_trash AFTER UPDATE OF is_deleted ON notes
 FOR EACH ROW WHEN (NEW.is_deleted AND NOT OLD.is_deleted) EXECUTE FUNCTION revoke_session_notebook();
CREATE TRIGGER revoke_on_delete AFTER DELETE ON notes
 FOR EACH ROW EXECUTE FUNCTION revoke_session_notebook();
