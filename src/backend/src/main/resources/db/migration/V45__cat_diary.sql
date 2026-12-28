ALTER TABLE cat_companion ADD COLUMN personality VARCHAR(16) NOT NULL DEFAULT 'gentle';
ALTER TABLE cat_companion ADD COLUMN room VARCHAR(12) NOT NULL DEFAULT 'classic';

CREATE TABLE cat_activity (
  user_id BIGINT NOT NULL,
  kind VARCHAR(12) NOT NULL,
  ended_at BIGINT NOT NULL,
  local_date DATE NOT NULL,
  minutes INT NOT NULL,
  PRIMARY KEY (user_id, kind, ended_at)
);
CREATE INDEX idx_cat_activity_day ON cat_activity(user_id,local_date);
