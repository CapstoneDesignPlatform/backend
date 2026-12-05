ALTER TABLE announcement_deliverables
  ADD COLUMN review_status VARCHAR(30) NOT NULL DEFAULT 'PENDING_REVIEW',
  ADD COLUMN revision_no INT NOT NULL DEFAULT 1,
  ADD COLUMN replaces_deliverable_id BIGINT NULL,
  ADD COLUMN withdrawn_at DATETIME(6) NULL,
  ADD INDEX idx_announcement_deliverables_review (announcement_id, review_status, id),
  ADD CONSTRAINT fk_announcement_deliverable_replaces
    FOREIGN KEY (replaces_deliverable_id) REFERENCES announcement_deliverables(id);

UPDATE announcement_deliverables d
JOIN announcement a ON a.id = d.announcement_id
SET d.review_status = 'DRAFT'
WHERE a.progress_step = 'STEP_4_DIAGNOSIS_STARTED';

CREATE TABLE announcement_deliverable_revision_requests (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  deliverable_id BIGINT NOT NULL,
  requested_by_user_id BIGINT NULL,
  requester_type VARCHAR(20) NOT NULL,
  message VARCHAR(1000) NOT NULL,
  status VARCHAR(20) NOT NULL,
  replacement_deliverable_id BIGINT NULL,
  resolved_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_deliverable_revision_request_deliverable
    FOREIGN KEY (deliverable_id) REFERENCES announcement_deliverables(id),
  CONSTRAINT fk_deliverable_revision_request_user
    FOREIGN KEY (requested_by_user_id) REFERENCES users(id),
  CONSTRAINT fk_deliverable_revision_replacement
    FOREIGN KEY (replacement_deliverable_id) REFERENCES announcement_deliverables(id),
  INDEX idx_deliverable_revision_request_deliverable (deliverable_id, id),
  INDEX idx_deliverable_revision_request_status (status, id)
);
