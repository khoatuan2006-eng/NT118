-- Tự động cập nhật search_vector tiếng Việt không dấu sau mỗi lần ghi
-- Nếu ghi chú đã bị xóa vĩnh viễn (Tombstone), xóa sạch vector tìm kiếm
CREATE OR REPLACE FUNCTION public.notes_update_search_vector()
RETURNS trigger
LANGUAGE plpgsql AS
$$
BEGIN
    IF NEW.is_purged THEN
        NEW.search_vector := NULL;
    ELSE
        NEW.search_vector :=
            setweight(to_tsvector('simple', public.immutable_unaccent(coalesce(NEW.title, ''))), 'A') ||
            setweight(to_tsvector('simple', public.immutable_unaccent(coalesce(NEW.content, ''))), 'B') ||
            setweight(to_tsvector('simple', public.immutable_unaccent(coalesce(NEW.category, ''))), 'C');
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_notes_search_vector ON notes;

CREATE TRIGGER trg_notes_search_vector
BEFORE INSERT OR UPDATE OF title, content, category, is_purged
ON notes
FOR EACH ROW
EXECUTE FUNCTION public.notes_update_search_vector();