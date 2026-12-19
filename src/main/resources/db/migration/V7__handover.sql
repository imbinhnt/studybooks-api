-- Mã bàn giao và ghi nhận thanh toán trực tiếp
CREATE TABLE handover_codes (
    id            BIGSERIAL PRIMARY KEY,
    order_id      BIGINT      NOT NULL REFERENCES orders(id),
    code_hash     VARCHAR(64) NOT NULL,
    attempts      INT         NOT NULL DEFAULT 0,
    expires_at    TIMESTAMPTZ NOT NULL,
    used_at       TIMESTAMPTZ,
    superseded_at TIMESTAMPTZ,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_handover_order ON handover_codes(order_id);

CREATE TABLE payments (
    id           BIGSERIAL PRIMARY KEY,
    order_id     BIGINT      NOT NULL UNIQUE REFERENCES orders(id),
    method       VARCHAR(20) NOT NULL,
    amount_vnd   BIGINT      NOT NULL CHECK (amount_vnd > 0),
    status       VARCHAR(30) NOT NULL DEFAULT 'RECORDED',
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    confirmed_at TIMESTAMPTZ
);
