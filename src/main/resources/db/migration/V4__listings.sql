-- Tin bán sách cũ của người dùng
CREATE TABLE listings (
    id              BIGSERIAL PRIMARY KEY,
    seller_id       BIGINT      NOT NULL REFERENCES users(id),
    book_id         BIGINT      NOT NULL REFERENCES books(id),
    price_vnd       BIGINT      NOT NULL CHECK (price_vnd > 0),
    condition_grade VARCHAR(20) NOT NULL,
    note            TEXT        NOT NULL DEFAULT '',
    status          VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE listing_condition_items (
    listing_id BIGINT      NOT NULL REFERENCES listings(id) ON DELETE CASCADE,
    item_code  VARCHAR(40) NOT NULL,
    value_code VARCHAR(40) NOT NULL,
    PRIMARY KEY (listing_id, item_code)
);

CREATE INDEX idx_listings_book_status ON listings(book_id, status);
CREATE INDEX idx_listings_seller ON listings(seller_id);
