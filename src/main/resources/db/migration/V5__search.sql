-- Tìm kiếm không dấu cho sách và môn học
CREATE EXTENSION IF NOT EXISTS unaccent;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

ALTER TABLE books ADD COLUMN title_unaccented TEXT NOT NULL DEFAULT '';
ALTER TABLE books ADD COLUMN author_unaccented TEXT NOT NULL DEFAULT '';
ALTER TABLE courses ADD COLUMN name_unaccented TEXT NOT NULL DEFAULT '';

UPDATE books SET title_unaccented = lower(unaccent(title)),
                 author_unaccented = lower(unaccent(coalesce(author, '')));
UPDATE courses SET name_unaccented = lower(unaccent(name));

CREATE INDEX idx_books_title_trgm ON books USING gin (title_unaccented gin_trgm_ops);
CREATE INDEX idx_courses_name_trgm ON courses USING gin (name_unaccented gin_trgm_ops);

CREATE OR REPLACE FUNCTION sync_unaccented() RETURNS trigger AS $$
BEGIN
    IF TG_TABLE_NAME = 'books' THEN
        NEW.title_unaccented := lower(unaccent(NEW.title));
        NEW.author_unaccented := lower(unaccent(coalesce(NEW.author, '')));
    ELSIF TG_TABLE_NAME = 'courses' THEN
        NEW.name_unaccented := lower(unaccent(NEW.name));
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_books_unaccented BEFORE INSERT OR UPDATE ON books
    FOR EACH ROW EXECUTE FUNCTION sync_unaccented();
CREATE TRIGGER trg_courses_unaccented BEFORE INSERT OR UPDATE ON courses
    FOR EACH ROW EXECUTE FUNCTION sync_unaccented();
