DROP TABLE IF EXISTS fatigue_progress_event;
DROP TABLE IF EXISTS execution_round;
DROP TABLE IF EXISTS execution_sheet;
DROP TABLE IF EXISTS cat_activity;
DROP TABLE IF EXISTS cat_companion;
DROP TABLE IF EXISTS schedule_attachment;
DROP TABLE IF EXISTS community_folder;
DROP TABLE IF EXISTS community_message;
DROP TABLE IF EXISTS community_application;
DROP TABLE IF EXISTS community_recruitment;
DROP TABLE IF EXISTS community_challenge_schedule;
DROP TABLE IF EXISTS community_checkin;
DROP TABLE IF EXISTS community_challenge_member;
DROP TABLE IF EXISTS community_photo;
DROP TABLE IF EXISTS community_topic;
DROP TABLE IF EXISTS community_profile;
DROP TABLE IF EXISTS community_follow;
DROP TABLE IF EXISTS community_report_image;
DROP TABLE IF EXISTS community_case;
DROP TABLE IF EXISTS community_image;
DROP TABLE IF EXISTS community_report;
DROP TABLE IF EXISTS community_block;
DROP TABLE IF EXISTS community_mute;
DROP TABLE IF EXISTS community_import;
DROP TABLE IF EXISTS community_comment;
DROP TABLE IF EXISTS community_reaction;
DROP TABLE IF EXISTS community_post;
DROP TABLE IF EXISTS community_setting;
DROP TABLE IF EXISTS admin_analytics_state;
DROP TABLE IF EXISTS user_activity_daily;
DROP TABLE IF EXISTS security_event;
DROP TABLE IF EXISTS ai_key_call_log;
DROP TABLE IF EXISTS ai_quota_setting;
DROP TABLE IF EXISTS ai_model_price;
DROP TABLE IF EXISTS ai_quota_daily;
DROP TABLE IF EXISTS ai_quota_alert;
DROP TABLE IF EXISTS ai_config;
DROP TABLE IF EXISTS ai_api_key;
DROP TABLE IF EXISTS ai_key_pool_state;
DROP TABLE IF EXISTS ai_usage_log;
DROP TABLE IF EXISTS auth_revoked_access_token;
DROP TABLE IF EXISTS auth_refresh_token;
DROP TABLE IF EXISTS auth_email_otp;
DROP TABLE IF EXISTS registration_setting;
DROP TABLE IF EXISTS admin_operation_log;
DROP TABLE IF EXISTS admin_user;
DROP TABLE IF EXISTS notification;
DROP TABLE IF EXISTS fatigue_alert_log;
DROP TABLE IF EXISTS fatigue_survey_prompt_log;
DROP TABLE IF EXISTS fatigue_survey_skip;
DROP TABLE IF EXISTS fatigue_survey;
DROP TABLE IF EXISTS fatigue_daily_summary;
DROP TABLE IF EXISTS user_fatigue_profile;
DROP TABLE IF EXISTS notification_preference;
DROP TABLE IF EXISTS reminder_preset;
DROP TABLE IF EXISTS reminder;
DROP TABLE IF EXISTS team_task_reminder_plan;
DROP TABLE IF EXISTS team_task_event;
DROP TABLE IF EXISTS team_task_assignee;
DROP TABLE IF EXISTS team_task;
DROP TABLE IF EXISTS schedule_progress_daily;
DROP TABLE IF EXISTS schedule;
DROP TABLE IF EXISTS schedule_series_exdate;
DROP TABLE IF EXISTS ticket_idempotency;
DROP TABLE IF EXISTS ticket_event;
DROP TABLE IF EXISTS ticket_reaction;
DROP TABLE IF EXISTS ticket_follow;
DROP TABLE IF EXISTS ticket_attachment;
DROP TABLE IF EXISTS ticket_message;
DROP TABLE IF EXISTS ticket;
DROP TABLE IF EXISTS ticket_setting;
DROP TABLE IF EXISTS push_device;
DROP TABLE IF EXISTS team_setting;
DROP TABLE IF EXISTS task_group;
DROP TABLE IF EXISTS team_member;
DROP TABLE IF EXISTS team;
DROP TABLE IF EXISTS `user`;

CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR "com.dayliane.TestSqlFunctions.utcTimestamp";

CREATE TABLE `user` (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  phone VARCHAR(20) UNIQUE,
  email VARCHAR(254),
  email_verified_at DATETIME,
  password_hash VARCHAR(255) NOT NULL,
  nickname VARCHAR(50) NOT NULL,
  avatar_url VARCHAR(500),
  timezone VARCHAR(50) NOT NULL DEFAULT 'Asia/Shanghai',
  status VARCHAR(20) NOT NULL DEFAULT 'active',
  token_version INT NOT NULL DEFAULT 0,
  profile_version BIGINT NOT NULL DEFAULT 0,
  ai_record_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  subscribe_token VARCHAR(64),
  deleted_at DATETIME,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX uk_user_email ON `user`(email);
CREATE UNIQUE INDEX uk_user_subscribe_token ON `user`(subscribe_token);

CREATE TABLE auth_email_otp (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT,
  email VARCHAR(254) NOT NULL,
  purpose VARCHAR(32) NOT NULL,
  code_digest VARCHAR(64) NOT NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'issued',
  attempt_count TINYINT NOT NULL DEFAULT 0,
  max_attempts TINYINT NOT NULL DEFAULT 5,
  sent_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  expires_at DATETIME NOT NULL,
  consumed_at DATETIME,
  invalidated_at DATETIME,
  request_ip VARCHAR(45),
  user_agent TEXT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_auth_email_otp_lookup ON auth_email_otp(email, purpose, status, expires_at);
CREATE INDEX idx_auth_email_otp_user_status ON auth_email_otp(user_id, status);
CREATE INDEX idx_auth_email_otp_expires_at ON auth_email_otp(expires_at);
CREATE INDEX idx_auth_email_otp_email_sent_at ON auth_email_otp(email, sent_at);
CREATE INDEX idx_auth_email_otp_ip_sent_at ON auth_email_otp(request_ip, sent_at);

CREATE TABLE auth_refresh_token (
  jti VARCHAR(64) NOT NULL PRIMARY KEY,
  user_id BIGINT NOT NULL,
  expires_at DATETIME NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE auth_revoked_access_token (
  jti VARCHAR(64) NOT NULL PRIMARY KEY,
  expires_at DATETIME NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE team (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  invite_code VARCHAR(10) NOT NULL UNIQUE,
  invite_code_expire_at DATETIME NOT NULL,
  owner_id BIGINT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'active',
  deleted_at DATETIME,
  deleted_by BIGINT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE team_member (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  team_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  role VARCHAR(20) NOT NULL DEFAULT 'member',
  status VARCHAR(20) NOT NULL DEFAULT 'active',
  joined_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  removed_at DATETIME,
  removed_by BIGINT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (team_id, user_id)
);

CREATE TABLE task_group (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT,
  team_id BIGINT,
  scope VARCHAR(20) NOT NULL,
  name VARCHAR(50) NOT NULL,
  sort_order INT NOT NULL DEFAULT 0,
  is_default BOOLEAN NOT NULL DEFAULT FALSE,
  deleted_at DATETIME,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE schedule (
  recovery_type VARCHAR(24),
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  title VARCHAR(200) NOT NULL,
  description TEXT,
  group_name VARCHAR(50) NOT NULL DEFAULT 'Default',
  group_id BIGINT,
  sort_order INT NOT NULL DEFAULT 0,
  time_type VARCHAR(30) NOT NULL,
  start_time DATETIME,
  end_time DATETIME,
  deadline_time DATETIME,
  status VARCHAR(20) NOT NULL DEFAULT 'pending',
  urgency_level TINYINT NOT NULL DEFAULT 3,
  fatigue_level TINYINT NOT NULL DEFAULT 3,
  completed_at DATETIME,
  completed_fatigue_level TINYINT,
  completed_fatigue_weight DECIMAL(8,3),
  rrule VARCHAR(500),
  series_id VARCHAR(36),
  occurrence_date DATE,
  progress_tracking_enabled BOOLEAN NOT NULL DEFAULT FALSE,
  expected_minutes INT,
  fatigue_level_source VARCHAR(20) NOT NULL DEFAULT 'user',
  progress_percent DECIMAL(6,3) NOT NULL DEFAULT 0,
  progress_completed_date DATE,
  deleted_at DATETIME,
  deleted_by BIGINT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT chk_schedule_urgency_level CHECK (urgency_level BETWEEN 1 AND 5),
  CONSTRAINT chk_schedule_fatigue_level CHECK (fatigue_level BETWEEN 1 AND 5),
  CONSTRAINT chk_schedule_completed_fatigue_level CHECK (completed_fatigue_level IS NULL OR completed_fatigue_level BETWEEN 1 AND 5),
  CONSTRAINT chk_schedule_completed_fatigue_weight CHECK (completed_fatigue_weight IS NULL OR completed_fatigue_weight > 0),
  CONSTRAINT chk_schedule_progress_percent CHECK (progress_percent >= 0 AND progress_percent <= 100)
);

CREATE INDEX idx_schedule_series_id ON schedule(series_id, occurrence_date);
CREATE UNIQUE INDEX uk_schedule_series_occurrence ON schedule(series_id, occurrence_date);

CREATE TABLE schedule_series_exdate (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  series_id VARCHAR(36) NOT NULL,
  excluded_date DATE NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_series_exdate UNIQUE (series_id, excluded_date)
);

CREATE TABLE schedule_progress_daily (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  schedule_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  progress_date DATE NOT NULL,
  progress_delta DECIMAL(6,3) NOT NULL DEFAULT 0,
  cumulative_progress DECIMAL(6,3) NOT NULL DEFAULT 0,
  fatigue_level TINYINT,
  fatigue_weight_snapshot DECIMAL(8,3),
  completed_load DECIMAL(10,3) NOT NULL DEFAULT 0,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_schedule_progress_daily UNIQUE (schedule_id, user_id, progress_date),
  CONSTRAINT chk_schedule_progress_daily_delta CHECK (progress_delta >= 0),
  CONSTRAINT chk_schedule_progress_daily_cumulative CHECK (cumulative_progress >= 0 AND cumulative_progress <= 100),
  CONSTRAINT chk_schedule_progress_daily_level CHECK (fatigue_level IS NULL OR fatigue_level BETWEEN 1 AND 5),
  CONSTRAINT chk_schedule_progress_daily_weight CHECK (fatigue_weight_snapshot IS NULL OR fatigue_weight_snapshot > 0)
);

CREATE INDEX idx_schedule_progress_daily_user_date ON schedule_progress_daily(user_id, progress_date);

CREATE TABLE reminder (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  target_type VARCHAR(30) NOT NULL,
  target_id BIGINT NOT NULL,
  remind_at DATETIME NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'pending',
  sent_at DATETIME,
  error_message TEXT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE team_task (
  time_type VARCHAR(20),
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  team_id BIGINT NOT NULL,
  creator_id BIGINT NOT NULL,
  title VARCHAR(200) NOT NULL,
  description TEXT,
  group_name VARCHAR(50),
  group_id BIGINT,
  sort_order INT NOT NULL DEFAULT 0,
  start_time DATETIME,
  deadline_time DATETIME,
  status VARCHAR(30) NOT NULL DEFAULT 'active',
  approval_status VARCHAR(20) NOT NULL DEFAULT 'approved',
  reviewed_by BIGINT,
  reviewed_at DATETIME,
  unassigned_count INT NOT NULL DEFAULT 0,
  updated_by BIGINT,
  time_updated_at DATETIME,
  deleted_at DATETIME,
  deleted_by BIGINT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE team_task_assignee (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  task_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  assign_round INT NOT NULL DEFAULT 1,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  active_user_id BIGINT GENERATED ALWAYS AS (CASE WHEN is_active THEN user_id ELSE NULL END),
  status VARCHAR(20) NOT NULL DEFAULT 'pending',
  accepted_at DATETIME,
  rejected_at DATETIME,
  completed_at DATETIME,
  completed_fatigue_level TINYINT,
  completed_fatigue_weight DECIMAL(8,3),
  reassigned_from_user_id BIGINT,
  assigned_by BIGINT,
  assigned_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  status_updated_by BIGINT,
  status_updated_at DATETIME,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (task_id, user_id, assign_round),
  UNIQUE (task_id, active_user_id),
  CONSTRAINT chk_team_assignee_completed_fatigue_level CHECK (completed_fatigue_level IS NULL OR completed_fatigue_level BETWEEN 1 AND 5),
  CONSTRAINT chk_team_assignee_completed_fatigue_weight CHECK (completed_fatigue_weight IS NULL OR completed_fatigue_weight > 0)
);

CREATE INDEX idx_team_assignee_user_completed_at
  ON team_task_assignee(user_id, completed_at, completed_fatigue_weight);

CREATE TABLE team_task_event (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  task_id BIGINT NOT NULL,
  actor_id BIGINT,
  actor_type VARCHAR(20) NOT NULL DEFAULT 'user',
  event_type VARCHAR(50) NOT NULL,
  content VARCHAR(500),
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE team_task_reminder_plan (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  task_id BIGINT NOT NULL,
  remind_at DATETIME NOT NULL,
  UNIQUE (task_id, remind_at)
);

CREATE TABLE notification (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  type VARCHAR(50) NOT NULL,
  title VARCHAR(200) NOT NULL,
  content TEXT,
  related_type VARCHAR(30),
  related_id BIGINT,
  reminder_id BIGINT,
  is_read BOOLEAN NOT NULL DEFAULT FALSE,
  read_at DATETIME,
  local_date DATE,
  target_route VARCHAR(200),
  data_revision BIGINT,
  deleted_at DATETIME,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE notification_preference (
  user_id BIGINT NOT NULL PRIMARY KEY,
  browser_enabled BOOLEAN NOT NULL DEFAULT FALSE,
  task_assigned_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  task_status_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  reminder_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  fatigue_alert_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  fatigue_survey_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  quiet_start_time TIME,
  quiet_end_time TIME,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE user_fatigue_profile (
  user_id BIGINT NOT NULL PRIMARY KEY,
  level_1_weight DECIMAL(8,3) NOT NULL DEFAULT 1,
  level_2_weight DECIMAL(8,3) NOT NULL DEFAULT 2,
  level_3_weight DECIMAL(8,3) NOT NULL DEFAULT 3,
  level_4_weight DECIMAL(8,3) NOT NULL DEFAULT 5,
  level_5_weight DECIMAL(8,3) NOT NULL DEFAULT 8,
  capacity_75 DECIMAL(8,3) NOT NULL DEFAULT 18,
  model_stage VARCHAR(20) NOT NULL DEFAULT 'default',
  valid_survey_days INT NOT NULL DEFAULT 0,
  algorithm_version INT NOT NULL DEFAULT 1,
  fatigue_tracking_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  fatigue_alert_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  survey_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  survey_time TIME NOT NULL DEFAULT '21:30:00',
  capacity_locked BOOLEAN NOT NULL DEFAULT FALSE,
  initial_capacity_source VARCHAR(20) NULL,
  data_revision BIGINT NOT NULL DEFAULT 0,
  last_calibrated_at DATETIME,
  last_weight_calibrated_at DATETIME,
  survey_snoozed_until DATETIME,
  survey_skipped_date DATE,
  alert_suppressed_date DATE,
  alert_suppressed_band VARCHAR(20),
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE fatigue_daily_summary (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  local_date DATE NOT NULL,
  timezone_snapshot VARCHAR(64) NOT NULL,
  planned_load DECIMAL(10,3) NOT NULL DEFAULT 0,
  completed_load DECIMAL(10,3) NOT NULL DEFAULT 0,
  capacity_snapshot DECIMAL(10,3) NULL,
  predicted_score SMALLINT NOT NULL DEFAULT 0,
  pending_count INT NOT NULL DEFAULT 0,
  completed_count INT NOT NULL DEFAULT 0,
  algorithm_version INT NOT NULL DEFAULT 1,
  data_revision BIGINT NOT NULL DEFAULT 0,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (user_id, local_date)
);

CREATE TABLE fatigue_survey (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  local_date DATE NOT NULL,
  timezone_snapshot VARCHAR(64) NOT NULL,
  score TINYINT NOT NULL,
  external_factor_level TINYINT NOT NULL DEFAULT 0,
  external_factor_tags VARCHAR(2000),
  completed_load_snapshot DECIMAL(10,3) NOT NULL DEFAULT 0,
  weights_snapshot VARCHAR(500) NOT NULL,
  capacity_before DECIMAL(10,3) NOT NULL DEFAULT 18,
  capacity_after DECIMAL(10,3),
  model_eligible BOOLEAN NOT NULL DEFAULT FALSE,
  ineligible_reason VARCHAR(100),
  learning_weight DECIMAL(4,3) NOT NULL DEFAULT 1,
  duration_snapshot INT NULL,
  completed_level_counts JSON,
  algorithm_version INT NOT NULL DEFAULT 1,
  submitted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (user_id, local_date)
);

CREATE TABLE fatigue_survey_skip (
  user_id BIGINT NOT NULL,
  local_date DATE NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, local_date)
);

CREATE TABLE fatigue_survey_prompt_log (
  user_id BIGINT NOT NULL,
  local_date DATE NOT NULL,
  algorithm_version INT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, local_date)
);

CREATE TABLE fatigue_alert_log (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  local_date DATE NOT NULL,
  source_type VARCHAR(20) NOT NULL,
  threshold_band VARCHAR(20) NOT NULL,
  score_snapshot SMALLINT NOT NULL,
  algorithm_version INT NOT NULL DEFAULT 1,
  notified_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (user_id, local_date, source_type, threshold_band, algorithm_version)
);

CREATE TABLE reminder_preset (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  offset_minutes INT NOT NULL,
  sort_order INT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (user_id, offset_minutes)
);

CREATE TABLE admin_user (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(50) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NOT NULL,
  role VARCHAR(20) NOT NULL DEFAULT 'admin',
  status VARCHAR(20) NOT NULL DEFAULT 'active',
  last_login_at DATETIME,
  last_login_ip VARCHAR(45),
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE registration_setting (
  id TINYINT NOT NULL PRIMARY KEY,
  registration_enabled BOOLEAN NOT NULL,
  updated_by BIGINT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT chk_registration_setting_singleton CHECK (id = 1)
);

CREATE TABLE admin_operation_log (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  admin_id BIGINT NOT NULL,
  action VARCHAR(50) NOT NULL,
  target_type VARCHAR(30),
  target_id BIGINT,
  before_data JSON,
  after_data JSON,
  ip_address VARCHAR(45),
  user_agent TEXT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE ai_usage_log (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT,
  feature_type VARCHAR(30) NOT NULL,
  input_text TEXT,
  output_text TEXT,
  status VARCHAR(20) NOT NULL,
  error_message TEXT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE ai_config (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  provider VARCHAR(30) NOT NULL,
  model_name VARCHAR(50) NOT NULL,
  api_base_url VARCHAR(500),
  api_key_masked VARCHAR(100),
  api_key_ciphertext TEXT,
  enabled BOOLEAN NOT NULL DEFAULT FALSE,
  remark TEXT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE ai_api_key (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  api_key_masked VARCHAR(100) NOT NULL,
  api_key_ciphertext TEXT NOT NULL,
  api_base_url VARCHAR(500),
  priority INT NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  remark TEXT,
  last_test_status VARCHAR(20),
  last_tested_at DATETIME,
  last_error VARCHAR(500),
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_ai_api_key_order ON ai_api_key(priority, id);
CREATE INDEX idx_ai_api_key_enabled ON ai_api_key(enabled);

CREATE TABLE ai_key_pool_state (
  id TINYINT NOT NULL PRIMARY KEY,
  revision BIGINT NOT NULL DEFAULT 0,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO ai_key_pool_state (id, revision) VALUES (1, 0);

-- ==================== 工单模块（V29） ====================

CREATE TABLE ticket_setting (
  id TINYINT NOT NULL PRIMARY KEY,
  enabled BOOLEAN NOT NULL DEFAULT FALSE,
  version BIGINT NOT NULL DEFAULT 0,
  updated_by BIGINT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT chk_ticket_setting_singleton CHECK (id = 1)
);

INSERT INTO ticket_setting (id, enabled) VALUES (1, FALSE);

CREATE TABLE ticket (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  ticket_no VARCHAR(20) NOT NULL UNIQUE,
  author_id BIGINT NOT NULL,
  title VARCHAR(120) NOT NULL,
  category VARCHAR(30) NOT NULL,
  module VARCHAR(30) NOT NULL,
  description TEXT NOT NULL,
  steps TEXT,
  expected_result TEXT,
  environment_json TEXT,
  page_path VARCHAR(500),
  status VARCHAR(30) NOT NULL DEFAULT 'open',
  priority VARCHAR(20) NOT NULL DEFAULT 'normal',
  assignee_admin_id BIGINT,
  resolution TEXT,
  fixed_version VARCHAR(50),
  close_reason VARCHAR(30),
  close_note TEXT,
  duplicate_of_id BIGINT,
  merged_at DATETIME,
  pinned BOOLEAN NOT NULL DEFAULT FALSE,
  hidden_at DATETIME,
  hidden_by BIGINT,
  version BIGINT NOT NULL DEFAULT 0,
  last_activity_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT chk_ticket_status CHECK (status IN ('open','in_progress','waiting_reporter','resolved','closed')),
  CONSTRAINT chk_ticket_priority CHECK (priority IN ('low','normal','high','urgent')),
  CONSTRAINT chk_ticket_close_reason CHECK (close_reason IS NULL OR close_reason IN
    ('resolved','duplicate','user_withdrawn','insufficient_info','not_supported','violation','other'))
);

CREATE INDEX idx_ticket_status_activity ON ticket(status, last_activity_at DESC, id);
CREATE INDEX idx_ticket_author ON ticket(author_id, created_at DESC);
CREATE INDEX idx_ticket_assignee ON ticket(assignee_admin_id);
CREATE INDEX idx_ticket_duplicate_of ON ticket(duplicate_of_id);

CREATE TABLE ticket_message (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  ticket_id BIGINT NOT NULL,
  actor_type VARCHAR(20) NOT NULL,
  actor_id BIGINT NOT NULL,
  visibility VARCHAR(20) NOT NULL DEFAULT 'public',
  content TEXT NOT NULL,
  hidden_at DATETIME,
  hidden_by BIGINT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT chk_ticket_message_actor CHECK (actor_type IN ('user','admin')),
  CONSTRAINT chk_ticket_message_visibility CHECK (visibility IN ('public','internal'))
);

CREATE INDEX idx_ticket_message_ticket ON ticket_message(ticket_id, created_at, id);

CREATE TABLE ticket_attachment (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  uploader_type VARCHAR(20) NOT NULL,
  uploader_id BIGINT NOT NULL,
  ticket_id BIGINT,
  message_id BIGINT,
  storage_key VARCHAR(64) NOT NULL UNIQUE,
  original_name VARCHAR(255),
  mime_type VARCHAR(100) NOT NULL,
  size_bytes BIGINT NOT NULL,
  width INT,
  height INT,
  state VARCHAR(20) NOT NULL DEFAULT 'temporary',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  bound_at DATETIME,
  CONSTRAINT chk_ticket_attachment_state CHECK (state IN ('temporary','bound')),
  CONSTRAINT chk_ticket_attachment_uploader CHECK (uploader_type IN ('user','admin'))
);

CREATE INDEX idx_ticket_attachment_cleanup ON ticket_attachment(state, created_at);
CREATE INDEX idx_ticket_attachment_ticket ON ticket_attachment(ticket_id);
CREATE INDEX idx_ticket_attachment_message ON ticket_attachment(message_id);

CREATE TABLE ticket_follow (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  ticket_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_ticket_follow UNIQUE (ticket_id, user_id)
);

CREATE TABLE ticket_reaction (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  ticket_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  reaction_type VARCHAR(20) NOT NULL DEFAULT 'same_issue',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_ticket_reaction UNIQUE (ticket_id, user_id, reaction_type)
);

CREATE TABLE ticket_event (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  ticket_id BIGINT NOT NULL,
  actor_type VARCHAR(20) NOT NULL,
  actor_id BIGINT,
  action VARCHAR(40) NOT NULL,
  from_status VARCHAR(30),
  to_status VARCHAR(30),
  note TEXT,
  visibility VARCHAR(20) NOT NULL DEFAULT 'public',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT chk_ticket_event_visibility CHECK (visibility IN ('public','internal'))
);

CREATE INDEX idx_ticket_event_ticket ON ticket_event(ticket_id, created_at, id);

CREATE TABLE ticket_idempotency (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  action VARCHAR(40) NOT NULL,
  idempotency_key VARCHAR(80) NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  result_json TEXT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_ticket_idempotency UNIQUE (user_id, action, idempotency_key)
);

CREATE INDEX idx_ticket_idempotency_created ON ticket_idempotency(created_at);
DROP TABLE IF EXISTS ai_quota_override;

-- ==================== 团队模块开关（V33） ====================

CREATE TABLE team_setting (
  id TINYINT NOT NULL PRIMARY KEY,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  version BIGINT NOT NULL DEFAULT 0,
  updated_by BIGINT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT chk_team_setting_singleton CHECK (id = 1)
);

INSERT INTO team_setting (id, enabled) VALUES (1, TRUE);

ALTER TABLE schedule ADD COLUMN source_type VARCHAR(20) NOT NULL DEFAULT 'personal';
ALTER TABLE schedule ADD COLUMN source_team_task_id BIGINT;
ALTER TABLE schedule ADD COLUMN follow_team_time BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE schedule ADD COLUMN active_team_task_id BIGINT GENERATED ALWAYS AS (
  CASE WHEN source_team_task_id IS NOT NULL AND deleted_at IS NULL AND status <> 'cancelled'
       THEN source_team_task_id ELSE NULL END
);
CREATE UNIQUE INDEX uk_schedule_active_team_task ON schedule (user_id, active_team_task_id);
CREATE INDEX idx_schedule_source_team_task ON schedule (source_team_task_id);
ALTER TABLE team_task_assignee ADD COLUMN completed_fatigue_weight_snapshot DECIMAL(8,3);

-- ==================== 推送设备登记（V34） ====================

CREATE TABLE push_device (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  platform VARCHAR(20) NOT NULL,
  token VARCHAR(512) NOT NULL,
  app_version VARCHAR(40) NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  last_seen_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_push_device_token UNIQUE (token),
  CONSTRAINT chk_push_device_platform CHECK (platform IN ('android','ios'))
);

CREATE INDEX idx_push_device_user ON push_device (user_id, enabled);

DROP TABLE IF EXISTS fatigue_recovery;
CREATE TABLE fatigue_recovery (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  local_date DATE NOT NULL,
  recovery_type VARCHAR(24) NOT NULL,
  minutes INT NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted_at TIMESTAMP NULL
);

CREATE TABLE cat_companion (
  user_id BIGINT NOT NULL PRIMARY KEY,
  nickname VARCHAR(48) NOT NULL DEFAULT '黛黛',
  coat VARCHAR(12) NOT NULL DEFAULT 'ginger',
  accessory VARCHAR(12) NOT NULL DEFAULT 'scarf',
  visits INT NOT NULL DEFAULT 0,
  last_visit DATE NULL
);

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
