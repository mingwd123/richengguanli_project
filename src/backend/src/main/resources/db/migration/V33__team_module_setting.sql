-- 团队模块功能开关：数据库单行配置，供管理端超级管理员开/关团队与团队任务。
-- 与 ticket_setting（V29）、registration_setting 同一套写法。
--
-- 默认 TRUE：团队模块是既有在用功能，默认关闭会让所有既有用户的团队数据凭空消失。
-- 关闭时历史数据保留（team / team_member / team_task 等表不动），仅隐藏用户端入口并让用户端接口返回 503。
-- 管理端运维接口不受开关限制。
--
-- 遵循项目约定：时间存 UTC；不修改已执行迁移。

CREATE TABLE IF NOT EXISTS team_setting (
  id TINYINT NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  version BIGINT NOT NULL DEFAULT 0,
  updated_by BIGINT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  CONSTRAINT chk_team_setting_singleton CHECK (id = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO team_setting (id, enabled) VALUES (1, TRUE);
