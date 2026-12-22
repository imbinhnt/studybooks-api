-- Anh ba khau: file luu thu muc local (uploads/listings|handovers|reviews),
-- metadata luu PostgreSQL. listing_images da co tu V11, bo sung cot mo ta.
ALTER TABLE listing_images ADD COLUMN IF NOT EXISTS file_size BIGINT;
ALTER TABLE listing_images ADD COLUMN IF NOT EXISTS content_type VARCHAR(64);
ALTER TABLE listing_images ADD COLUMN IF NOT EXISTS uploaded_by BIGINT REFERENCES users(id);
ALTER TABLE listing_images ADD COLUMN IF NOT EXISTS is_illustration BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE listing_images ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ NOT NULL DEFAULT now();

CREATE TABLE handover_images (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    side VARCHAR(10) NOT NULL CHECK (side IN ('BUYER', 'SELLER')),
    path TEXT NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    file_size BIGINT,
    content_type VARCHAR(64),
    uploaded_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_handover_images_order ON handover_images(order_id, side, sort_order);

CREATE TABLE rating_images (
    id BIGSERIAL PRIMARY KEY,
    rating_id BIGINT NOT NULL REFERENCES ratings(id) ON DELETE CASCADE,
    path TEXT NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    file_size BIGINT,
    content_type VARCHAR(64),
    uploaded_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_rating_images_rating ON rating_images(rating_id, sort_order);
CREATE INDEX idx_listing_images_listing ON listing_images(listing_id, sort_order);
