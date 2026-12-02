ALTER TABLE expert_subscriptions
    ADD COLUMN renewal_consent_at DATETIME(6) NULL;

ALTER TABLE expert_subscriptions
    ADD COLUMN renewal_consent_version VARCHAR(50) NULL;

ALTER TABLE subscription_payments
    ADD COLUMN renewal_retry_count INT NOT NULL DEFAULT 0;

ALTER TABLE subscription_payments
    ADD COLUMN renewal_attempt_count INT NOT NULL DEFAULT 0;

ALTER TABLE subscription_payments
    ADD COLUMN renewal_retry_at DATETIME(6) NULL;

CREATE INDEX ix_expert_subscriptions_due_renewal
    ON expert_subscriptions (status, auto_renew, next_billing_at);

CREATE INDEX ix_subscription_payments_renewal_retry
    ON subscription_payments (subscription_id, cycle_number, status, renewal_retry_at);
