CREATE TABLE notifications (
    id BIGSERIAL PRIMARY KEY,
    recipient_id BIGINT NOT NULL REFERENCES users(id),
    type VARCHAR(40) NOT NULL,
    order_id BIGINT NOT NULL REFERENCES orders(id),
    message VARCHAR(500) NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (recipient_id, type, order_id)
);
CREATE INDEX idx_notifications_recipient ON notifications(recipient_id, created_at DESC);
