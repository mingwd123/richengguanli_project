ALTER TABLE schedule ADD COLUMN recovery_type VARCHAR(24) NULL;
CREATE INDEX idx_schedule_recovery ON schedule(user_id,recovery_type,completed_at);
CREATE TABLE fatigue_recovery (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  local_date DATE NOT NULL,
  recovery_type VARCHAR(24) NOT NULL,
  minutes INT NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted_at TIMESTAMP NULL,
  INDEX idx_recovery_day (user_id, local_date)
);
