-- 疲劳计量优化：时长先验与冷启动（阶段 3，配合《疲劳计量优化与冷启动修复计划》）
-- 说明：V30/V31 已被管理端可观测性与工作流迁移占用，本迁移顺延为 V32。

-- 日程：预计投入时长（可选）与疲劳等级的来源标记。
-- 等级来源取值：user（用户手选，默认）/ duration_estimated（按预计时长推断）/ default（都未提供，按一般计入）。
-- 存量数据一律视为 user 来源，保持"沉默默认 3 级"在历史数据中的既有解释。
ALTER TABLE schedule ADD COLUMN expected_minutes INT NULL;
ALTER TABLE schedule ADD COLUMN fatigue_level_source VARCHAR(20) NOT NULL DEFAULT 'user';

-- 调查：当日已完成个人日程的总时长快照，用于后续验证"时长是否携带独立信息"。
ALTER TABLE fatigue_survey ADD COLUMN duration_snapshot INT NULL;

-- 疲劳档案：容量初值来源（self_report / default），配合首次开启时的精力水平自评。
ALTER TABLE user_fatigue_profile ADD COLUMN initial_capacity_source VARCHAR(20) NULL;

-- 每日汇总：容量快照，使历史行能按当日容量精确折算成分（此前只能退回当前容量近似）。
ALTER TABLE fatigue_daily_summary ADD COLUMN capacity_snapshot DECIMAL(10,3) NULL;
