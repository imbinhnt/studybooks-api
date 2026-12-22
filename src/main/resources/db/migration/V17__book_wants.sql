-- Tin tim sach (phia nhu cau): sinh vien dang nhu cau theo mon hoc.
CREATE TABLE book_wants (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id       BIGINT NOT NULL REFERENCES users(id),
    course_id     BIGINT NOT NULL REFERENCES courses(id),
    wanted_type   VARCHAR(20) NOT NULL DEFAULT 'ANY'
                  CHECK (wanted_type IN ('ANY','SELL','EXCHANGE','GIFT')),
    max_price_vnd BIGINT CHECK (max_price_vnd IS NULL OR max_price_vnd > 0),
    min_condition VARCHAR(20)
                  CHECK (min_condition IS NULL OR min_condition IN ('LIKE_NEW','GOOD','FAIR')),
    note          TEXT NOT NULL DEFAULT '',
    status        VARCHAR(20) NOT NULL DEFAULT 'OPEN'
                  CHECK (status IN ('OPEN','WITHDRAWN','FULFILLED','EXPIRED')),
    expires_at    TIMESTAMPTZ NOT NULL DEFAULT now() + interval '30 days',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_one_open_want_per_user_course_type
    ON book_wants (user_id, course_id, wanted_type) WHERE status = 'OPEN';
CREATE INDEX idx_book_wants_course_open ON book_wants (course_id) WHERE status = 'OPEN';

-- Chong thong bao khop trung: moi cap nhu cau-tin chi thong bao mot lan moi chieu.
CREATE TABLE want_matches (
    want_id    BIGINT NOT NULL REFERENCES book_wants(id) ON DELETE CASCADE,
    listing_id BIGINT NOT NULL REFERENCES listings(id) ON DELETE CASCADE,
    direction  VARCHAR(20) NOT NULL CHECK (direction IN ('WANTER','SELLER')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (want_id, listing_id, direction)
);

-- Thong bao khop nhu cau khong gan don: order_id duoc phep trong, them listing_id.
ALTER TABLE notifications ALTER COLUMN order_id DROP NOT NULL;
ALTER TABLE notifications ADD COLUMN listing_id BIGINT REFERENCES listings(id);
