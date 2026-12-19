-- Danh mục học thuật: Trường -> Khoa -> Môn học -> Sách chuẩn
CREATE TABLE universities (
    id         BIGSERIAL PRIMARY KEY,
    code       VARCHAR(20)  NOT NULL UNIQUE,
    name       VARCHAR(200) NOT NULL,
    slug       VARCHAR(120) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE faculties (
    id            BIGSERIAL PRIMARY KEY,
    university_id BIGINT       NOT NULL REFERENCES universities(id),
    code          VARCHAR(20)  NOT NULL,
    name          VARCHAR(200) NOT NULL,
    slug          VARCHAR(160) NOT NULL UNIQUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (university_id, code)
);

CREATE TABLE courses (
    id               BIGSERIAL PRIMARY KEY,
    faculty_id       BIGINT       NOT NULL REFERENCES faculties(id),
    code             VARCHAR(20)  NOT NULL,
    name             VARCHAR(300) NOT NULL,
    slug             VARCHAR(220) NOT NULL UNIQUE,
    credits          INT          NOT NULL DEFAULT 0,
    typical_semester INT,
    course_type      VARCHAR(60),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (faculty_id, code)
);

CREATE TABLE books (
    id                  BIGSERIAL PRIMARY KEY,
    title               VARCHAR(400) NOT NULL,
    author              VARCHAR(300) NOT NULL DEFAULT '',
    publisher           VARCHAR(200) NOT NULL DEFAULT '',
    edition_year        INT,
    isbn                VARCHAR(30)  NOT NULL DEFAULT '',
    verification_status VARCHAR(80)  NOT NULL DEFAULT 'de_xuat_can_admin_kiem_chung',
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE course_books (
    course_id BIGINT NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    book_id   BIGINT NOT NULL REFERENCES books(id) ON DELETE CASCADE,
    PRIMARY KEY (course_id, book_id)
);

CREATE INDEX idx_courses_faculty ON courses(faculty_id);
CREATE INDEX idx_course_books_book ON course_books(book_id);
