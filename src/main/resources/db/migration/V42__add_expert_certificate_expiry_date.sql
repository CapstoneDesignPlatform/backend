ALTER TABLE expert_certificates
    ADD COLUMN expiry_date DATE NULL AFTER issue_date;

UPDATE expert_certificates
SET expiry_date = expired_at
WHERE expiry_date IS NULL
  AND expired_at IS NOT NULL;
