CREATE TABLE schedule_attachment (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    schedule_id BIGINT NOT NULL,
    series_id VARCHAR(36) NULL,
    filename VARCHAR(200) NOT NULL,
    mime_type VARCHAR(100) NOT NULL,
    size_bytes INT NOT NULL,
    file_data MEDIUMBLOB NOT NULL,
    CONSTRAINT fk_attachment_schedule FOREIGN KEY (schedule_id) REFERENCES schedule(id) ON DELETE CASCADE
);
CREATE INDEX idx_attachment_series ON schedule_attachment(user_id, series_id);
