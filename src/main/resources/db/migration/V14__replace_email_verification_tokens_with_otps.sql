ALTER TABLE email_verification_tokens RENAME TO email_verification_otps;
ALTER TABLE email_verification_otps RENAME COLUMN token_hash TO otp_hash;
ALTER TABLE email_verification_otps
    ADD COLUMN attempt_count INT NOT NULL DEFAULT 0;

ALTER TABLE email_verification_otps
    RENAME CONSTRAINT email_verification_tokens_token_hash_key
    TO email_verification_otps_otp_hash_key;
ALTER TABLE email_verification_otps
    DROP CONSTRAINT email_verification_otps_otp_hash_key;

ALTER INDEX idx_email_verification_tokens_user
    RENAME TO idx_email_verification_otps_user;

ALTER INDEX idx_email_verification_tokens_created_at
    RENAME TO idx_email_verification_otps_created_at;

CREATE INDEX idx_email_verification_otps_expires_at
    ON email_verification_otps(expires_at);
