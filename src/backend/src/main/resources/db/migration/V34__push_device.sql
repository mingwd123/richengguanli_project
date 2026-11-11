-- 移动端推送设备登记。
--
-- 背景：移动端 main.ts 早已在调用 POST/DELETE /api/v1/push/devices，但后端一直没有该接口，
-- 客户端只能静默吞掉 404。本迁移只补「设备归谁、是否还能收」的登记表，
-- 实际 FCM / APNs 投递需要服务商凭证，属于后续独立任务，不在本迁移范围内。
--
-- token 全局唯一：同一台设备换账号登录时，登记会把归属改到新账号（见 PushDeviceService）。
-- 单账号保留数量由服务层限制（默认 10 台），避免异常客户端反复注册把表撑大。
--
-- 遵循项目约定：时间存 UTC；不修改已执行迁移。

CREATE TABLE IF NOT EXISTS push_device (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  platform VARCHAR(20) NOT NULL,
  token VARCHAR(512) NOT NULL,
  app_version VARCHAR(40) NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  last_seen_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  CONSTRAINT uk_push_device_token UNIQUE (token),
  CONSTRAINT chk_push_device_platform CHECK (platform IN ('android','ios'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX idx_push_device_user ON push_device (user_id, enabled);
