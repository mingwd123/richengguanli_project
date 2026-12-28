ALTER TABLE schedule
  ADD COLUMN source_type VARCHAR(20) NOT NULL DEFAULT 'personal',
  ADD COLUMN source_team_task_id BIGINT NULL,
  ADD COLUMN follow_team_time BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN active_team_task_id BIGINT GENERATED ALWAYS AS (
    CASE WHEN source_team_task_id IS NOT NULL AND deleted_at IS NULL AND status <> 'cancelled'
         THEN source_team_task_id ELSE NULL END
  );

CREATE UNIQUE INDEX uk_schedule_active_team_task ON schedule (user_id, active_team_task_id);
CREATE INDEX idx_schedule_source_team_task ON schedule (source_team_task_id);

ALTER TABLE team_task_assignee ADD COLUMN completed_fatigue_weight_snapshot DECIMAL(8,3) NULL;
