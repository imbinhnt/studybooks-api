-- V10: link textbooks of shared general-education courses across faculties.
-- Courses with the same normalized name (accents and punctuation ignored)
-- are the same general-education course taught in many faculties.
INSERT INTO course_books (course_id, book_id)
SELECT c2.id, cb.book_id
FROM course_books cb
JOIN courses c1 ON c1.id = cb.course_id
JOIN courses c2
  ON regexp_replace(c2.name_unaccented, '[^a-z0-9]', '', 'g')
   = regexp_replace(c1.name_unaccented, '[^a-z0-9]', '', 'g')
 AND c2.id <> c1.id
ON CONFLICT DO NOTHING;
