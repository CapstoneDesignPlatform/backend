ALTER TABLE announcement
    ADD COLUMN information_communication JSON NULL,
    MODIFY COLUMN purpose VARCHAR(50) NULL,
    ADD CONSTRAINT chk_announcement_purpose CHECK (
        purpose IS NOT NULL OR (
            industry = 'INFORMATION_COMMUNICATION'
            AND COALESCE(JSON_UNQUOTE(JSON_EXTRACT(information_communication, '$.registrationStatus')), '') IN ('NO', 'UNKNOWN')
        )
    );
