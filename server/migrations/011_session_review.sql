ALTER TABLE space_posts ADD COLUMN IF NOT EXISTS source_note_id uuid;
ALTER TABLE space_sessions ADD COLUMN IF NOT EXISTS review jsonb;
