CREATE TABLE client_announcement_files (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_user_id BIGINT NOT NULL,
    announcement_id BIGINT NULL,
    original_name VARCHAR(255) NOT NULL,
    stored_name VARCHAR(100) NOT NULL,
    file_path VARCHAR(500) NOT NULL,
    file_size BIGINT NOT NULL,
    mime_type VARCHAR(30) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NULL,
    CONSTRAINT uk_client_announcement_files_stored_name UNIQUE (stored_name),
    CONSTRAINT fk_client_announcement_files_owner FOREIGN KEY (owner_user_id) REFERENCES users(id),
    CONSTRAINT fk_client_announcement_files_announcement FOREIGN KEY (announcement_id) REFERENCES announcement(id),
    INDEX idx_client_announcement_files_owner (owner_user_id, announcement_id)
);
