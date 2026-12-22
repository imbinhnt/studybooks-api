-- Nhu cau chon sach cu the: sach chuan cua mon hoac ten sach ngoai danh muc.
ALTER TABLE book_wants ADD COLUMN book_id BIGINT REFERENCES books(id);
ALTER TABLE book_wants ADD COLUMN book_title VARCHAR(400);
