ALTER TABLE payment_webhook_events
  ADD COLUMN manual_replay_allowance INT NOT NULL DEFAULT 0;

CREATE TABLE payment_webhook_admin_actions (
  id BIGINT NOT NULL AUTO_INCREMENT,
  event_id BIGINT NOT NULL,
  admin_user_id BIGINT NOT NULL,
  request_key_hash VARCHAR(64) NOT NULL,
  reason_code VARCHAR(50) NOT NULL,
  attempt_count_before INT NOT NULL,
  attempt_count_after INT NULL,
  result_code VARCHAR(30) NOT NULL,
  result_event_state VARCHAR(20) NULL,
  result_dead_letter BOOLEAN NULL,
  result_failure_code VARCHAR(40) NULL,
  completed_at TIMESTAMP(6) NULL,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT uk_webhook_admin_action_event_key UNIQUE (event_id, request_key_hash),
  CONSTRAINT fk_webhook_admin_action_event FOREIGN KEY (event_id)
    REFERENCES payment_webhook_events(id) ON DELETE RESTRICT,
  CONSTRAINT fk_webhook_admin_action_admin FOREIGN KEY (admin_user_id)
    REFERENCES users(id) ON DELETE RESTRICT,
  INDEX ix_webhook_admin_action_created (event_id, created_at, id)
);
