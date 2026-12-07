ALTER TABLE expert_profiles
    ADD COLUMN review_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN review_documents_current BOOLEAN NOT NULL DEFAULT FALSE;

-- Adopt the current attachment set for pending reviews carried forward from earlier releases.
UPDATE expert_profiles
SET review_version = 1, review_documents_current = TRUE
WHERE verification_status = 'PENDING';
