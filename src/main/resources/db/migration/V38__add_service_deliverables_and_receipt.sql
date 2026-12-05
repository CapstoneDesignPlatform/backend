CREATE TABLE announcement_deliverables (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  announcement_id BIGINT NOT NULL,
  file_id BIGINT NOT NULL,
  uploaded_by_user_id BIGINT NOT NULL,
  document_type VARCHAR(40) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT uk_announcement_deliverables_file UNIQUE (file_id),
  CONSTRAINT fk_announcement_deliverables_announcement FOREIGN KEY (announcement_id) REFERENCES announcement(id),
  CONSTRAINT fk_announcement_deliverables_file FOREIGN KEY (file_id) REFERENCES files(id),
  CONSTRAINT fk_announcement_deliverables_uploader FOREIGN KEY (uploaded_by_user_id) REFERENCES users(id),
  INDEX idx_announcement_deliverables_announcement (announcement_id, id)
);

ALTER TABLE announcement
  ADD COLUMN service_completed_at DATETIME(6) NULL,
  ADD COLUMN service_completion_note VARCHAR(1000) NULL,
  ADD COLUMN service_received_at DATETIME(6) NULL;

UPDATE announcement
SET progress_step = 'STEP_5_SERVICE_PERFORMED'
WHERE progress_step = 'STEP_6_REPORT_SENT';

UPDATE announcement
SET progress_step = 'STEP_4_DIAGNOSIS_STARTED'
WHERE progress_step = 'STEP_5_ASSOCIATION_REVIEW';

UPDATE announcement
SET service_completed_at = COALESCE(service_completed_at, updated_at, created_at),
    service_completion_note = COALESCE(service_completion_note, 'Migrated from the legacy report sent step.')
WHERE progress_step = 'STEP_5_SERVICE_PERFORMED';

UPDATE announcement
SET progress_step = 'STEP_6_RECEIVED'
WHERE progress_step = 'STEP_7_COMPLETED';
