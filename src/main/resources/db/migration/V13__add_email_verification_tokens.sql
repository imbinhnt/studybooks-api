CREATE TABLE email_verification_tokens (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    is_resend  BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX idx_email_verification_tokens_user
    ON email_verification_tokens(user_id);

CREATE INDEX idx_email_verification_tokens_created_at
    ON email_verification_tokens(user_id, created_at);
