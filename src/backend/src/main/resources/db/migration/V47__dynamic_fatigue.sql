-- A survey's edit time must survive unrelated calibration updates.
ALTER TABLE fatigue_survey ADD COLUMN rated_at_ms BIGINT NULL;
ALTER TABLE fatigue_recovery ADD COLUMN occurred_ms BIGINT NULL;
ALTER TABLE fatigue_recovery ADD COLUMN request_key VARCHAR(64) NULL;
CREATE UNIQUE INDEX uk_recovery_request ON fatigue_recovery(user_id,request_key);
ALTER TABLE fatigue_recovery ADD COLUMN recovery_feedback VARCHAR(12) NULL;
ALTER TABLE schedule ADD COLUMN recovery_feedback VARCHAR(12) NULL;
ALTER TABLE schedule MODIFY COLUMN completed_at DATETIME(6) NULL;
ALTER TABLE team_task_assignee MODIFY COLUMN completed_at DATETIME(6) NULL;

-- A daily aggregate alone cannot place work before/after a break or a rating.
CREATE TABLE fatigue_progress_event (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  daily_id BIGINT NOT NULL,
  occurred_ms BIGINT NULL,
  delta DECIMAL(6,3) NOT NULL,
  weight DECIMAL(8,3) NOT NULL,
  CONSTRAINT fk_dynamic_progress FOREIGN KEY (daily_id) REFERENCES schedule_progress_daily(id) ON DELETE CASCADE
);
CREATE INDEX idx_dynamic_progress ON fatigue_progress_event(daily_id,occurred_ms);

-- Existing daily progress has no per-submission times. Fall back to created_at.
INSERT INTO fatigue_progress_event(daily_id,occurred_ms,delta,weight)
SELECT id,NULL,progress_delta,COALESCE(fatigue_weight_snapshot,0) FROM schedule_progress_daily WHERE progress_delta>0;
