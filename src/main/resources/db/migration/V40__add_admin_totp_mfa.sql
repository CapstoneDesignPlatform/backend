CREATE TABLE admin_mfa (
    user_id BIGINT NOT NULL PRIMARY KEY,
    totp_secret VARCHAR(64) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    challenge_hash VARCHAR(64) NULL,
    challenge_type VARCHAR(20) NULL,
    challenge_expires_at DATETIME(6) NULL,
    challenge_attempt_count INT NOT NULL DEFAULT 0,
    last_used_time_step BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NULL,
    CONSTRAINT uk_admin_mfa_challenge_hash UNIQUE (challenge_hash),
    CONSTRAINT fk_admin_mfa_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);
