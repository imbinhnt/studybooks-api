-- Đơn giữ chỗ mua sách cũ
CREATE TABLE orders (
    id              BIGSERIAL PRIMARY KEY,
    listing_id      BIGINT      NOT NULL REFERENCES listings(id),
    buyer_id        BIGINT      NOT NULL REFERENCES users(id),
    seller_id       BIGINT      NOT NULL REFERENCES users(id),
    price_vnd       BIGINT      NOT NULL CHECK (price_vnd > 0),
    status          VARCHAR(20) NOT NULL DEFAULT 'RESERVED',
    reserved_until  TIMESTAMPTZ NOT NULL,
    idempotency_key VARCHAR(120),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (buyer_id <> seller_id)
);

CREATE UNIQUE INDEX uq_order_active_listing ON orders(listing_id)
    WHERE status IN ('RESERVED', 'CONFIRMED');
CREATE UNIQUE INDEX uq_order_idempotency ON orders(buyer_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX idx_orders_buyer ON orders(buyer_id);
CREATE INDEX idx_orders_seller ON orders(seller_id);
CREATE INDEX idx_orders_expiry ON orders(status, reserved_until);
