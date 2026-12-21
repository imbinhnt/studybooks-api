-- Bộ mô phỏng thanh toán: mỗi phiên là một lần thử, mã giao dịch duy nhất
-- để phản hồi gửi trùng chỉ xử lý một lần. Không lưu thông tin ngân hàng.
CREATE TABLE payment_sessions (
    id          BIGSERIAL PRIMARY KEY,
    txn_code    VARCHAR(40) NOT NULL UNIQUE,
    order_id    BIGINT NOT NULL REFERENCES orders(id),
    amount_vnd  BIGINT NOT NULL CHECK (amount_vnd > 0),
    method      VARCHAR(20) NOT NULL,
    status      VARCHAR(20) NOT NULL DEFAULT 'PENDING'
                CHECK (status IN ('PENDING','SUCCEEDED','FAILED','TIMED_OUT')),
    expires_at  TIMESTAMPTZ NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at TIMESTAMPTZ
);
CREATE INDEX idx_payment_sessions_order ON payment_sessions(order_id, created_at);
