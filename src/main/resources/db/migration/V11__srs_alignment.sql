-- SRS 1.0: may trang thai don 12 trang thai (FR-ORD-06), ba loai tin (D1),
-- ghi nhan thanh toan hai ben (D3), bang phu cho quan tam/canh bao/danh gia/bao cao/nhat ky.

ALTER TABLE listings ALTER COLUMN status TYPE VARCHAR(32);
UPDATE listings SET status = CASE status
    WHEN 'ACTIVE' THEN 'AVAILABLE'
    WHEN 'RESERVED' THEN 'IN_TRANSACTION'
    WHEN 'SOLD' THEN 'COMPLETED'
    ELSE status END;
ALTER TABLE listings ALTER COLUMN status SET DEFAULT 'AVAILABLE';
ALTER TABLE listings ALTER COLUMN book_id DROP NOT NULL;
ALTER TABLE listings DROP CONSTRAINT IF EXISTS listings_price_vnd_check;
ALTER TABLE listings
    ADD COLUMN type VARCHAR(20) NOT NULL DEFAULT 'SELL' CHECK (type IN ('SELL','EXCHANGE','GIFT')),
    ADD COLUMN title TEXT,
    ADD COLUMN author TEXT,
    ADD COLUMN isbn TEXT,
    ADD COLUMN originality VARCHAR(20) NOT NULL DEFAULT 'ORIGINAL' CHECK (originality IN ('ORIGINAL','PHOTO')),
    ADD COLUMN accept_cash BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN accept_transfer BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN campus_area TEXT,
    ADD COLUMN expires_at TIMESTAMPTZ NOT NULL DEFAULT now() + interval '30 days',
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD CONSTRAINT listings_price_by_type CHECK ((type <> 'SELL' OR price_vnd > 0) AND (type <> 'GIFT' OR price_vnd = 0));

CREATE TABLE listing_courses (
    listing_id BIGINT NOT NULL REFERENCES listings(id) ON DELETE CASCADE,
    course_id BIGINT NOT NULL REFERENCES courses(id),
    PRIMARY KEY (listing_id, course_id)
);
INSERT INTO listing_courses (listing_id, course_id)
SELECT l.id, cb.course_id FROM listings l JOIN course_books cb ON cb.book_id = l.book_id
ON CONFLICT DO NOTHING;

CREATE TABLE listing_images (
    id BIGSERIAL PRIMARY KEY,
    listing_id BIGINT NOT NULL REFERENCES listings(id) ON DELETE CASCADE,
    path TEXT NOT NULL,
    sort_order INT NOT NULL DEFAULT 0
);

ALTER TABLE orders ALTER COLUMN status TYPE VARCHAR(32);
UPDATE orders SET status = CASE status
    WHEN 'RESERVED' THEN 'ACCEPTED'
    WHEN 'CONFIRMED' THEN 'AWAITING_HANDOVER'
    ELSE status END;
ALTER TABLE orders ALTER COLUMN status SET DEFAULT 'REQUESTED';
ALTER TABLE orders
    ADD COLUMN payment_method VARCHAR(20) CHECK (payment_method IN ('CASH','BANK_TRANSFER','EWALLET')),
    ADD COLUMN offered_listing_id BIGINT REFERENCES listings(id),
    ADD COLUMN top_up_vnd BIGINT NOT NULL DEFAULT 0 CHECK (top_up_vnd >= 0),
    ADD COLUMN expires_at TIMESTAMPTZ,
    ADD COLUMN handover_point TEXT,
    ADD COLUMN cancel_reason TEXT,
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now();
UPDATE orders SET expires_at = reserved_until WHERE expires_at IS NULL;
ALTER TABLE orders ALTER COLUMN expires_at SET NOT NULL;
ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_price_vnd_check;
ALTER TABLE orders ADD CONSTRAINT orders_amount_non_negative CHECK (price_vnd >= 0);

DROP INDEX IF EXISTS uq_order_active_listing;
CREATE UNIQUE INDEX uq_one_open_request_per_buyer_listing ON orders(buyer_id, listing_id)
    WHERE status IN ('REQUESTED','SUSPENDED','ACCEPTED','AWAITING_PAYMENT','BUYER_REPORTED_PAID','SELLER_CONFIRMED_RECEIVED','AWAITING_HANDOVER','DISPUTED');
CREATE UNIQUE INDEX uq_one_accepted_per_listing ON orders(listing_id)
    WHERE status IN ('ACCEPTED','AWAITING_PAYMENT','BUYER_REPORTED_PAID','SELLER_CONFIRMED_RECEIVED','AWAITING_HANDOVER','DISPUTED','COMPLETED');
CREATE INDEX idx_orders_status_expiry ON orders(status, expires_at);

ALTER TABLE payments
    ADD COLUMN buyer_reported_paid_at TIMESTAMPTZ,
    ADD COLUMN seller_confirmed_received_at TIMESTAMPTZ;
UPDATE payments SET method = 'CASH' WHERE method = 'COD';
ALTER TABLE payments ADD CONSTRAINT payments_method_check
    CHECK (method IN ('CASH','BANK_TRANSFER','EWALLET'));

ALTER TABLE users
    ADD COLUMN email_verified_at TIMESTAMPTZ,
    ADD COLUMN locked_at TIMESTAMPTZ,
    ADD COLUMN lock_reason TEXT,
    ADD COLUMN trusted_seller BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN anonymized_at TIMESTAMPTZ;

CREATE TABLE watchlists (
    user_id BIGINT NOT NULL REFERENCES users(id),
    listing_id BIGINT NOT NULL REFERENCES listings(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, listing_id)
);

CREATE TABLE book_alerts (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    course_id BIGINT REFERENCES courses(id),
    keyword_normalized TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (course_id IS NOT NULL OR keyword_normalized IS NOT NULL)
);

CREATE TABLE ratings (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES orders(id),
    rater_id BIGINT NOT NULL REFERENCES users(id),
    ratee_id BIGINT NOT NULL REFERENCES users(id),
    stars INT NOT NULL CHECK (stars BETWEEN 1 AND 5),
    comment TEXT,
    matches_description BOOLEAN,
    hidden_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (order_id, rater_id)
);

CREATE TABLE reports (
    id BIGSERIAL PRIMARY KEY,
    reporter_id BIGINT NOT NULL REFERENCES users(id),
    listing_id BIGINT REFERENCES listings(id),
    order_id BIGINT REFERENCES orders(id),
    reason TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','RESOLVED','DISMISSED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (listing_id IS NOT NULL OR order_id IS NOT NULL)
);

CREATE TABLE audit_log (
    id BIGSERIAL PRIMARY KEY,
    entity_type VARCHAR(40) NOT NULL,
    entity_id BIGINT NOT NULL,
    from_status VARCHAR(32),
    to_status VARCHAR(32),
    actor_id BIGINT REFERENCES users(id),
    reason TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_audit_entity ON audit_log(entity_type, entity_id, created_at);

CREATE TABLE contact_shares (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES orders(id),
    user_id BIGINT NOT NULL REFERENCES users(id),
    contact_text TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    purge_after TIMESTAMPTZ,
    UNIQUE (order_id, user_id)
);

CREATE TABLE handovers (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL UNIQUE REFERENCES orders(id),
    meeting_point TEXT,
    requester_confirmed_at TIMESTAMPTZ,
    seller_confirmed_at TIMESTAMPTZ
);

CREATE TABLE search_demands (
    id BIGSERIAL PRIMARY KEY,
    course_id BIGINT REFERENCES courses(id),
    keyword_normalized TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE handover_points (
    id BIGSERIAL PRIMARY KEY,
    campus TEXT NOT NULL,
    name TEXT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE
);
