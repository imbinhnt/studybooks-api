-- Cả bốn tin đều do sinh viên HCMUE đăng. Riêng S3 gắn với học phần của Trường X.
INSERT INTO universities (code, name, slug) VALUES ('TRUONGX', 'Trường X', 'truong-x');
INSERT INTO faculties (university_id, code, name, slug)
SELECT id, 'FIT', 'Khoa CNTT', 'truong-x-fit' FROM universities WHERE code = 'TRUONGX';
INSERT INTO courses (faculty_id, code, name, slug)
SELECT id, 'COMP1018', 'Cơ sở dữ liệu X', 'truong-x-comp1018' FROM faculties WHERE slug = 'truong-x-fit';

INSERT INTO users (email, password_hash, display_name, university_id)
SELECT 'school-search@student.hcmue.edu.vn', 'test', 'Người bán', id FROM universities WHERE code = 'HCMUE';
INSERT INTO listings (seller_id, title, author, type, condition_grade, price_vnd, originality, status)
SELECT u.id, v.*, 'AVAILABLE' FROM users u CROSS JOIN (VALUES
    ('S1', 'Nhóm kiểm thử 02', 'SELL',     'GOOD', 100000, 'ORIGINAL'),
    ('S2', 'Nhóm kiểm thử 02', 'SELL',     'FAIR',  80000, 'ORIGINAL'),
    ('S3', 'Nhóm kiểm thử 02', 'EXCHANGE', 'GOOD',      0, 'ORIGINAL'),
    ('S4', 'Nhóm kiểm thử 02', 'GIFT',     'GOOD',      0, 'PHOTO')
) v WHERE u.email = 'school-search@student.hcmue.edu.vn';

INSERT INTO listing_courses (listing_id, course_id)
SELECT l.id, c.id FROM listings l
JOIN courses c ON c.code = CASE WHEN l.title = 'S4' THEN 'COMP1801' ELSE 'COMP1018' END
JOIN faculties f ON f.id = c.faculty_id
JOIN universities uni ON uni.id = f.university_id
WHERE l.author = 'Nhóm kiểm thử 02' AND f.code = 'FIT'
  AND uni.code = CASE WHEN l.title = 'S3' THEN 'TRUONGX' ELSE 'HCMUE' END;
