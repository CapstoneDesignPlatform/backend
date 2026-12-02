CREATE TABLE phone_verification (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  phone VARCHAR(15) NOT NULL,
  ip VARCHAR(45) NOT NULL,
  code_hash VARCHAR(100) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  attempt_count INT NOT NULL DEFAULT 0,
  verified_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  INDEX idx_phone_verification_phone_created (phone, created_at),
  INDEX idx_phone_verification_ip_created (ip, created_at),
  INDEX idx_phone_verification_created (created_at)
);

ALTER TABLE announcement ADD COLUMN open_reminder_sent_at DATETIME(6) NULL;

-- Avoid a first-run reminder blast: mark requests already older than 7 days as reminded
UPDATE announcement SET open_reminder_sent_at = NOW(6) WHERE status = 'ACTIVE' AND created_at < NOW(6) - INTERVAL 7 DAY;
