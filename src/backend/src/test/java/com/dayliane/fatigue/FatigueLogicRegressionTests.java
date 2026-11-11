package com.dayliane.fatigue;

import com.dayliane.auth.AuthService;
import com.dayliane.common.BusinessException;
import com.dayliane.schedule.ScheduleService;
import com.dayliane.team.TeamService;
import com.dayliane.teamtask.TeamTaskService;
import com.dayliane.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class FatigueLogicRegressionTests {

    private static final ZoneId USER_ZONE = ZoneId.of("Asia/Shanghai");

    @Autowired AuthService authService;
    @Autowired FatigueService fatigueService;
    @Autowired ScheduleService scheduleService;
    @Autowired TeamService teamService;
    @Autowired TeamTaskService teamTaskService;
    @Autowired UserService userService;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        for (String table : List.of(
                "fatigue_alert_log", "fatigue_survey_prompt_log", "fatigue_survey_skip", "fatigue_survey", "fatigue_daily_summary", "user_fatigue_profile",
                "notification", "notification_preference", "reminder_preset", "reminder",
                "team_task_event", "team_task_reminder_plan", "team_task_assignee", "team_task",
                "schedule", "task_group", "team_member", "team", "auth_revoked_access_token",
                "auth_refresh_token", "auth_email_otp", "user")) {
            jdbc.update("delete from " + ("user".equals(table) ? "`user`" : table));
        }
    }

    @Test
    void plannedLoadUsesConfiguredWeightsAndCompletedSchedulesRemainPlanned() {
        long userId = register("15100001001", "Fatigue Weights");
        LocalDate date = LocalDate.now(USER_ZONE);
        for (int level = 1; level <= 5; level++) {
            scheduleService.createSchedule(userId, Map.of(
                    "title", "Level " + level,
                    "timeType", "deadline_task",
                    "deadlineTime", at(date, 12 + level),
                    "fatigueLevel", level,
                    "urgencyLevel", 3));
        }

        Map<String, Object> before = fatigueService.daily(userId, date);
        assertThat(decimal(before, "plannedLoad")).isEqualByComparingTo("19");
        assertThat(before).containsEntry("pendingCount", 5).containsEntry("completedCount", 0);

        long levelFiveId = jdbc.queryForObject("select id from schedule where user_id=? and title=?", Long.class, userId, "Level 5");
        scheduleService.setScheduleStatus(levelFiveId, userId, "completed");

        Map<String, Object> after = fatigueService.daily(userId, date);
        assertThat(decimal(after, "plannedLoad")).isEqualByComparingTo("19");
        assertThat(decimal(after, "completedLoad")).isEqualByComparingTo("8");
        assertThat(after).containsEntry("pendingCount", 4).containsEntry("completedCount", 1);
        assertThat(jdbc.queryForObject("select completed_fatigue_level from schedule where id=?", Integer.class, levelFiveId)).isEqualTo(5);
        assertThat(decimal(jdbc.queryForObject("select completed_fatigue_weight from schedule where id=?", BigDecimal.class, levelFiveId))).isEqualByComparingTo("8");
    }

    @Test
    void completionSnapshotKeepsOriginalWeightWhenScheduleLevelChanges() {
        long userId = register("15100001002", "Snapshot User");
        LocalDate date = LocalDate.now(USER_ZONE);
        long scheduleId = id(scheduleService.createSchedule(userId, Map.of(
                "title", "Snapshot schedule",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 13),
                "fatigueLevel", 2)));

        scheduleService.setScheduleStatus(scheduleId, userId, "completed");
        scheduleService.updateSchedule(scheduleId, userId, Map.of("fatigueLevel", 5));

        assertThat(jdbc.queryForObject("select fatigue_level from schedule where id=?", Integer.class, scheduleId)).isEqualTo(5);
        assertThat(jdbc.queryForObject("select completed_fatigue_level from schedule where id=?", Integer.class, scheduleId)).isEqualTo(2);
        assertThat(decimal(jdbc.queryForObject("select completed_fatigue_weight from schedule where id=?", BigDecimal.class, scheduleId))).isEqualByComparingTo("2");
    }

    @Test
    void durationScheduleCountsOnlyOnItsStartDate() {
        long userId = register("15100001003", "Cross Day User");
        LocalDate date = LocalDate.now(USER_ZONE);
        scheduleService.createSchedule(userId, Map.of(
                "title", "Overnight duration",
                "timeType", "duration_task",
                "startTime", at(date, 23),
                "endTime", at(date.plusDays(1), 1),
                "fatigueLevel", 4));

        assertThat(decimal(fatigueService.daily(userId, date), "plannedLoad")).isEqualByComparingTo("5");
        assertThat(decimal(fatigueService.daily(userId, date.plusDays(1)), "plannedLoad")).isEqualByComparingTo("0");
    }

    @Test
    void teamTasksAreExcludedFromPersonalFatigueLoad() {
        long userId = register("15100001004", "Team Isolation");
        long teamId = id(teamService.createTeam(userId, "Fatigue Isolation Team"));
        LocalDate date = LocalDate.now(USER_ZONE);
        teamTaskService.createTeamTask(userId, Map.of(
                "teamId", teamId,
                "title", "Team-only task",
                "startTime", at(date, 10),
                "deadlineTime", at(date, 11),
                "assigneeUserIds", List.of(userId)));

        Map<String, Object> daily = fatigueService.daily(userId, date);
        assertThat(decimal(daily, "plannedLoad")).isEqualByComparingTo("0");
        assertThat(decimal(daily, "completedLoad")).isEqualByComparingTo("0");
        assertThat(daily).containsEntry("pendingCount", 0).containsEntry("completedCount", 0);
    }

    @Test
    void surveyCanBeModifiedAndInvalidationClearsPreviousCapacityAfter() {
        long userId = register("15100001005", "Survey User");
        LocalDate date = LocalDate.now(USER_ZONE);
        long scheduleId = id(scheduleService.createSchedule(userId, Map.of(
                "title", "Survey workload",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 9),
                "fatigueLevel", 3)));
        scheduleService.setScheduleStatus(scheduleId, userId, "completed");

        Map<String, Object> first = fatigueService.submitSurvey(userId, Map.of(
                "localDate", date.toString(),
                "score", 50,
                "externalFactorLevel", 0,
                "externalFactorTags", List.of()));
        assertThat(first.get("survey")).isNotNull();
        jdbc.update("update fatigue_survey set capacity_after=? where user_id=? and local_date=?", BigDecimal.valueOf(21), userId, date);

        fatigueService.submitSurvey(userId, Map.of(
                "localDate", date.toString(),
                "score", 70,
                "externalFactorLevel", 1,
                "externalFactorTags", List.of("睡眠不足")));

        Map<String, Object> survey = jdbc.queryForMap("select score,external_factor_level,capacity_after,model_eligible,ineligible_reason,learning_weight from fatigue_survey where user_id=? and local_date=?", userId, date);
        assertThat(count("select count(*) from fatigue_survey where user_id=? and local_date=?", userId, date)).isEqualTo(1);
        assertThat(survey).containsEntry("score", 70).containsEntry("external_factor_level", 1).containsEntry("model_eligible", true).containsEntry("ineligible_reason", null);
        assertThat(decimal(survey.get("learning_weight"))).isEqualByComparingTo("0.5");
        assertThat(survey.get("capacity_after")).isNull();
    }

    @Test
    void previewDoesNotPersistDailySummary() {
        long userId = register("15100001006", "Preview User");
        LocalDate date = LocalDate.now(USER_ZONE);

        Map<String, Object> preview = fatigueService.preview(userId, Map.of(
                "localDate", date.toString(),
                "operation", "create",
                "fatigueLevel", 5));

        assertThat(decimal(((Map<String, Object>) preview.get("before")), "plannedLoad")).isEqualByComparingTo("0");
        assertThat(decimal(((Map<String, Object>) preview.get("after")), "plannedLoad")).isEqualByComparingTo("8");
        assertThat(count("select count(*) from fatigue_daily_summary where user_id=? and local_date=?", userId, date)).isZero();
    }

    @Test
    void historyCanInitializeTheProfileOnFirstRead() {
        long userId = register("15100001011", "History User");
        LocalDate date = LocalDate.now(USER_ZONE);
        jdbc.update("delete from user_fatigue_profile where user_id=?", userId);

        Map<String, Object> history = fatigueService.history(userId, date.minusDays(1).toString(), date.toString());

        assertThat(count("select count(*) from user_fatigue_profile where user_id=?", userId)).isEqualTo(1);
        assertThat(history.get("list")).isEqualTo(List.of());
    }

    @Test
    void repeatedExternalFactorsAreFlaggedAsPotentialBaselineSignals() {
        long userId = register("15100001012", "Recurring Factor User");
        LocalDate date = LocalDate.now(USER_ZONE);
        fatigueService.profile(userId);
        for (int index = 0; index < 4; index++) {
            jdbc.update("insert into fatigue_survey (user_id,local_date,timezone_snapshot,score,external_factor_level,external_factor_tags,completed_load_snapshot,weights_snapshot,capacity_before,model_eligible,learning_weight,completed_level_counts,algorithm_version) values (?,?,?,?,1,?,1,'{}',18,true,0.5,'{}',2)",
                    userId, date.minusDays(index), USER_ZONE.getId(), 50, "[\"sleep_loss\"]");
        }

        Map<String, Object> survey = fatigueService.surveyToday(userId, date.toString());
        List<Map<String, Object>> recurring = (List<Map<String, Object>>) survey.get("recurringExternalFactors");

        assertThat(recurring).containsExactly(Map.of("tag", "sleep_loss", "days", 4));
    }

    @Test
    void recalibrationIsDeterministicAcrossRepeatedRuns() {
        long userId = register("15100001007", "Deterministic User");
        LocalDate start = LocalDate.now(USER_ZONE).minusDays(10);
        for (int index = 0; index < 7; index++) {
            jdbc.update("insert into fatigue_survey (user_id,local_date,timezone_snapshot,score,external_factor_level,external_factor_tags,completed_load_snapshot,weights_snapshot,capacity_before,model_eligible,learning_weight,completed_level_counts,algorithm_version) values (?,?,?,?,0,'[]',?,'{}',18,true,1,?,2)",
                    userId, start.plusDays(index), USER_ZONE.getId(), 60 + index, BigDecimal.valueOf(12 + index), "{\"1\":0,\"2\":0,\"3\":1,\"4\":0,\"5\":0}");
        }

        BigDecimal first = decimal(((Map<String, Object>) fatigueService.recalibrateModel(userId)).get("capacity75"));
        BigDecimal second = decimal(((Map<String, Object>) fatigueService.recalibrateModel(userId)).get("capacity75"));

        assertThat(second).isEqualByComparingTo(first);
        assertThat(jdbc.queryForObject("select valid_survey_days from user_fatigue_profile where user_id=?", Integer.class, userId)).isEqualTo(7);
    }

    @Test
    void surveyWindowAcceptsSubmissionsUpToSeventyTwoHours() {
        long userId = register("15100001030", "Window User");
        LocalDate withinWindow = LocalDate.now(USER_ZONE).minusDays(2);
        LocalDate outsideWindow = LocalDate.now(USER_ZONE).minusDays(4);
        completedScheduleOn(userId, withinWindow, 3, 3);
        completedScheduleOn(userId, outsideWindow, 3, 3);

        fatigueService.submitSurvey(userId, Map.of("localDate", withinWindow.toString(), "score", 50,
                "externalFactorLevel", 0, "externalFactorTags", List.of()));
        fatigueService.submitSurvey(userId, Map.of("localDate", outsideWindow.toString(), "score", 50,
                "externalFactorLevel", 0, "externalFactorTags", List.of()));

        Map<String, Object> accepted = surveyOf(userId, withinWindow);
        Map<String, Object> rejected = surveyOf(userId, outsideWindow);
        assertThat(accepted).containsEntry("model_eligible", true).containsEntry("ineligible_reason", null);
        assertThat(rejected).containsEntry("model_eligible", false).containsEntry("ineligible_reason", "submitted_after_window");
    }

    @Test
    void capacityCalibrationStartsFromThirdEligibleSurvey() {
        long userId = register("15100001031", "Early Calibration User");
        LocalDate today = LocalDate.now(USER_ZONE);
        // 补填窗口以当天 21:30 为锚点 +72 小时：晚于 21:30 运行时"前天"已经越界。
        // 因此只用 submitSurvey 覆盖仍在窗口内的今天/昨天，第三条直接落库为已入模样本，
        // 让用例与运行时刻无关，验证的仍是"第 3 条有效样本开始校准"。
        for (int offset = 1; offset >= 0; offset--) {
            LocalDate date = today.minusDays(offset);
            completedScheduleOn(userId, date, 5, 8);
            fatigueService.submitSurvey(userId, Map.of("localDate", date.toString(), "score", 50,
                    "externalFactorLevel", 0, "externalFactorTags", List.of()));
        }
        LocalDate backfilled = today.minusDays(2);
        jdbc.update("insert into fatigue_survey (user_id,local_date,timezone_snapshot,score,external_factor_level,external_factor_tags,completed_load_snapshot,weights_snapshot,capacity_before,model_eligible,learning_weight,completed_level_counts,algorithm_version) values (?,?,?,?,0,'[]',?,'{}',18,true,1,?,2)",
                userId, backfilled, USER_ZONE.getId(), 50, BigDecimal.valueOf(8),
                "{\"1\":0,\"2\":0,\"3\":0,\"4\":0,\"5\":1}");

        Map<String, Object> profile = fatigueService.recalibrateModel(userId);

        assertThat(jdbc.queryForObject("select valid_survey_days from user_fatigue_profile where user_id=?", Integer.class, userId)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select model_stage from user_fatigue_profile where user_id=?", String.class, userId)).isEqualTo("calibrating");
        // 3 条样本即开始校准：容量应已偏离默认 18（前 3 次校准按 ±5% 保守步长移动）。
        assertThat(decimal(profile.get("capacity75"))).isNotEqualByComparingTo(BigDecimal.valueOf(18));
    }

    @Test
    void capacityStepsStayWithinConfiguredBoundsAcrossReplay() {
        long userId = register("15100001032", "Stability User");
        LocalDate start = LocalDate.now(USER_ZONE).minusDays(21);
        // 交替构造"极重负荷低自评"与"极轻负荷高自评"，模拟最容易让容量震荡的样本序列。
        // 直接落库构造入模样本：历史日期会被 72 小时提交窗口挡掉，回放用例只针对校准算法本身。
        for (int index = 0; index < 21; index++) {
            boolean intense = index % 2 == 0;
            jdbc.update("insert into fatigue_survey (user_id,local_date,timezone_snapshot,score,external_factor_level,external_factor_tags,completed_load_snapshot,weights_snapshot,capacity_before,model_eligible,learning_weight,completed_level_counts,algorithm_version) values (?,?,?,?,0,'[]',?,'{}',18,true,1,?,2)",
                    userId, start.plusDays(index), USER_ZONE.getId(), intense ? 90 : 15,
                    BigDecimal.valueOf(intense ? 8 : 1),
                    intense ? "{\"1\":0,\"2\":0,\"3\":0,\"4\":0,\"5\":1}" : "{\"1\":1,\"2\":0,\"3\":0,\"4\":0,\"5\":0}");
        }
        fatigueService.recalibrateModel(userId);

        List<BigDecimal> capacityPath = jdbc.queryForList(
                "select capacity_after from fatigue_survey where user_id=? and capacity_after is not null order by local_date",
                BigDecimal.class, userId);
        assertThat(capacityPath).hasSize(19);
        BigDecimal previous = BigDecimal.valueOf(18);
        for (int index = 0; index < capacityPath.size(); index++) {
            BigDecimal value = capacityPath.get(index);
            double limit = index < 3 ? .05 : .10;
            assertThat(value).isBetween(
                    previous.multiply(BigDecimal.valueOf(1 - limit - 1e-9)),
                    previous.multiply(BigDecimal.valueOf(1 + limit + 1e-9)));
            assertThat(value).isBetween(BigDecimal.valueOf(5), BigDecimal.valueOf(60));
            previous = value;
        }
    }

    @Test
    void restoringCompletedScheduleInvalidatesItsTrainingSurvey() {
        long userId = register("15100001008", "Invalidation User");
        LocalDate date = LocalDate.now(USER_ZONE);
        long scheduleId = id(scheduleService.createSchedule(userId, Map.of(
                "title", "Completed workload",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 16),
                "fatigueLevel", 4)));
        scheduleService.setScheduleStatus(scheduleId, userId, "completed");
        fatigueService.submitSurvey(userId, Map.of("localDate", date.toString(), "score", 70));

        scheduleService.setScheduleStatus(scheduleId, userId, "pending");

        Map<String, Object> survey = jdbc.queryForMap("select model_eligible,ineligible_reason,learning_weight from fatigue_survey where user_id=? and local_date=?", userId, date);
        assertThat(survey).containsEntry("model_eligible", false).containsEntry("ineligible_reason", "schedule_data_changed");
        assertThat(decimal(survey.get("learning_weight"))).isEqualByComparingTo("0");
    }

    @Test
    void disabledTrackingDoesNotPersistDailySummaries() {
        long userId = register("15100001009", "Tracking Disabled");
        LocalDate date = LocalDate.now(USER_ZONE);
        fatigueService.updatePreferences(userId, Map.of("fatigueTrackingEnabled", false));
        scheduleService.createSchedule(userId, Map.of(
                "title", "Untracked schedule",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 17),
                "fatigueLevel", 5));

        Map<String, Object> daily = fatigueService.daily(userId, date);

        assertThat(daily).containsEntry("trackingEnabled", false);
        assertThat(decimal(daily, "plannedLoad")).isEqualByComparingTo("0");
        assertThat(count("select count(*) from fatigue_daily_summary where user_id=?", userId)).isZero();
    }

    @Test
    void completionUsesCurrentPersonalizedWeightAndAlertsAreScannedLater() {
        long userId = register("15100001010", "Personalized Snapshot");
        LocalDate date = LocalDate.now(USER_ZONE);
        fatigueService.profile(userId);
        jdbc.update("update user_fatigue_profile set level_5_weight=9.5 where user_id=?", userId);
        long scheduleId = id(scheduleService.createSchedule(userId, Map.of(
                "title", "High load",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 18),
                "fatigueLevel", 5)));
        scheduleService.setScheduleStatus(scheduleId, userId, "completed");
        for (int index = 0; index < 2; index++) {
            long extraId = id(scheduleService.createSchedule(userId, Map.of(
                    "title", "High load " + index,
                    "timeType", "deadline_task",
                    "deadlineTime", at(date, 19 + index),
                    "fatigueLevel", 5)));
            scheduleService.setScheduleStatus(extraId, userId, "completed");
        }

        assertThat(decimal(jdbc.queryForObject("select completed_fatigue_weight from schedule where id=?", BigDecimal.class, scheduleId))).isEqualByComparingTo("9.5");
        assertThat(count("select count(*) from fatigue_alert_log where user_id=?", userId)).isZero();

        assertThat(fatigueService.scanFatigueAlerts()).isEqualTo(1);
        assertThat(count("select count(*) from fatigue_alert_log where user_id=?", userId)).isEqualTo(1);
        assertThat(count("select count(*) from notification where user_id=? and type='fatigue_actual_warning'", userId)).isEqualTo(1);
    }

    @Test
    void sameFatigueLevelUsesIndependentPerUserWeightsAndCapacity() {
        long userA = register("15100001019", "Isolation User A");
        long userB = register("15100001020", "Isolation User B");
        LocalDate date = LocalDate.now(USER_ZONE);
        fatigueService.profile(userA);
        fatigueService.profile(userB);
        jdbc.update("update user_fatigue_profile set level_5_weight=9.5 where user_id=?", userA);

        long scheduleA = id(scheduleService.createSchedule(userA, Map.of(
                "title", "Same level A",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 10),
                "fatigueLevel", 5)));
        long scheduleB = id(scheduleService.createSchedule(userB, Map.of(
                "title", "Same level B",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 10),
                "fatigueLevel", 5)));

        assertThat(decimal(fatigueService.daily(userA, date), "plannedLoad")).isEqualByComparingTo("9.5");
        assertThat(decimal(fatigueService.daily(userB, date), "plannedLoad")).isEqualByComparingTo("8");

        scheduleService.setScheduleStatus(scheduleA, userA, "completed");
        scheduleService.setScheduleStatus(scheduleB, userB, "completed");

        assertThat(decimal(jdbc.queryForObject("select completed_fatigue_weight from schedule where id=?", BigDecimal.class, scheduleA))).isEqualByComparingTo("9.5");
        assertThat(decimal(jdbc.queryForObject("select completed_fatigue_weight from schedule where id=?", BigDecimal.class, scheduleB))).isEqualByComparingTo("8");
        assertThat(decimal(fatigueService.daily(userA, date), "completedLoad")).isEqualByComparingTo("9.5");
        assertThat(decimal(fatigueService.daily(userB, date), "completedLoad")).isEqualByComparingTo("8");
    }

    @Test
    void surveySkipsRemainIndependentForTodayAndYesterday() {
        ZoneId zone = ZoneOffset.UTC;
        long userId = authService.register("15100001013", "Abc12345", "Two Day Skip User", zone.getId());
        LocalDate today = LocalDate.now(zone);
        LocalDate yesterday = today.minusDays(1);
        for (LocalDate date : List.of(yesterday, today)) {
            Timestamp atNoon = Timestamp.from(date.atTime(12, 0).toInstant(ZoneOffset.UTC));
            jdbc.update("insert into schedule (user_id,title,time_type,deadline_time,status,completed_at,completed_fatigue_level,completed_fatigue_weight) values (?,?,'deadline_task',?,'completed',?,3,3)",
                    userId, "Completed " + date, atNoon, atNoon);
        }
        fatigueService.recalculateDates(userId, List.of(yesterday, today));

        assertThat(fatigueService.surveyToday(userId, yesterday.toString())).containsEntry("pending", true);
        assertThat(fatigueService.surveyToday(userId, today.toString())).containsEntry("pending", true);

        fatigueService.skipSurvey(userId, Map.of("localDate", yesterday.toString()));
        fatigueService.skipSurvey(userId, Map.of("localDate", today.toString()));

        assertThat(count("select count(*) from fatigue_survey_skip where user_id=?", userId)).isEqualTo(2);
        assertThat(fatigueService.surveyToday(userId, yesterday.toString())).containsEntry("pending", false);
        assertThat(fatigueService.surveyToday(userId, today.toString())).containsEntry("pending", false);
    }

    @Test
    void concurrentSurveySubmissionsRemainIdempotent() throws Exception {
        ZoneId zone = ZoneOffset.UTC;
        long userId = authService.register("15100001014", "Abc12345", "Concurrent Survey User", zone.getId());
        LocalDate date = LocalDate.now(zone);
        long scheduleId = id(scheduleService.createSchedule(userId, Map.of(
                "title", "Concurrent survey workload",
                "timeType", "deadline_task",
                "deadlineTime", date.atTime(12, 0).toInstant(ZoneOffset.UTC).toString(),
                "fatigueLevel", 4)));
        scheduleService.setScheduleStatus(scheduleId, userId, "completed");
        Map<String, Object> payload = Map.of("localDate", date.toString(), "score", 65);

        List<Map<String, Object>> results = runConcurrently(() -> fatigueService.submitSurvey(userId, payload));

        assertThat(results).hasSize(2).allSatisfy(result -> assertThat(result.get("survey")).isNotNull());
        assertThat(count("select count(*) from fatigue_survey where user_id=? and local_date=?", userId, date)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select score from fatigue_survey where user_id=? and local_date=?", Integer.class, userId, date)).isEqualTo(65);
    }

    @Test
    void concurrentSurveyPromptScansCreateOneNotification() throws Exception {
        ZoneId zone = ZoneOffset.UTC;
        long userId = authService.register("15100001015", "Abc12345", "Concurrent Prompt User", zone.getId());
        LocalDate date = LocalDate.now(zone);
        long scheduleId = id(scheduleService.createSchedule(userId, Map.of(
                "title", "Prompt workload",
                "timeType", "deadline_task",
                "deadlineTime", date.atTime(12, 0).toInstant(ZoneOffset.UTC).toString(),
                "fatigueLevel", 3)));
        scheduleService.setScheduleStatus(scheduleId, userId, "completed");
        fatigueService.profile(userId);
        jdbc.update("update user_fatigue_profile set survey_time='00:00:00' where user_id=?", userId);

        List<Integer> created = runConcurrently(fatigueService::scanSurveyPrompts);

        assertThat(created.stream().mapToInt(Integer::intValue).sum()).isEqualTo(1);
        assertThat(count("select count(*) from fatigue_survey_prompt_log where user_id=? and local_date=?", userId, date)).isEqualTo(1);
        assertThat(count("select count(*) from notification where user_id=? and type='fatigue_survey' and local_date=?", userId, date)).isEqualTo(1);
    }

    @Test
    void timezoneChangesRecalculateAllHistoricalScheduleDates() {
        ZoneId previousZone = ZoneId.of("Pacific/Kiritimati");
        ZoneId nextZone = ZoneId.of("Pacific/Pago_Pago");
        long userId = authService.register("15100001016", "Abc12345", "Historical Timezone User", previousZone.getId());
        OffsetDateTime instant = OffsetDateTime.parse("2026-07-01T12:00:00Z");
        LocalDate previousDate = instant.atZoneSameInstant(previousZone).toLocalDate();
        LocalDate nextDate = instant.atZoneSameInstant(nextZone).toLocalDate();
        scheduleService.createSchedule(userId, Map.of(
                "title", "Historical timezone schedule",
                "timeType", "deadline_task",
                "deadlineTime", instant.toString(),
                "fatigueLevel", 4));
        long beforeRevision = fatigueService.currentDataRevision(userId);
        assertThat(decimal(fatigueService.daily(userId, previousDate), "plannedLoad")).isEqualByComparingTo("5");

        userService.updateTimezone(userId, nextZone.getId());

        Map<String, Object> previousSummary = jdbc.queryForMap("select timezone_snapshot,planned_load,data_revision from fatigue_daily_summary where user_id=? and local_date=?", userId, previousDate);
        Map<String, Object> nextSummary = jdbc.queryForMap("select timezone_snapshot,planned_load,data_revision from fatigue_daily_summary where user_id=? and local_date=?", userId, nextDate);
        assertThat(decimal(previousSummary.get("planned_load"))).isEqualByComparingTo("0");
        assertThat(decimal(nextSummary.get("planned_load"))).isEqualByComparingTo("5");
        assertThat(previousSummary).containsEntry("timezone_snapshot", nextZone.getId());
        assertThat(nextSummary).containsEntry("timezone_snapshot", nextZone.getId());
        assertThat(((Number) nextSummary.get("data_revision")).longValue()).isGreaterThan(beforeRevision);
    }

    @Test
    void recalibrationRefreshesPersistedHistoricalPredictions() {
        ZoneId zone = ZoneOffset.UTC;
        long userId = authService.register("15100001017", "Abc12345", "Historical Prediction User", zone.getId());
        LocalDate summaryDate = LocalDate.of(2026, 7, 15);
        scheduleService.createSchedule(userId, Map.of(
                "title", "Historical planned load",
                "timeType", "deadline_task",
                "deadlineTime", summaryDate.atTime(12, 0).toInstant(ZoneOffset.UTC).toString(),
                "fatigueLevel", 5));
        int beforePrediction = ((Number) fatigueService.daily(userId, summaryDate).get("predictedScore")).intValue();
        LocalDate trainingStart = LocalDate.of(2026, 7, 1);
        for (int index = 0; index < 7; index++) {
            jdbc.update("insert into fatigue_survey (user_id,local_date,timezone_snapshot,score,external_factor_level,external_factor_tags,completed_load_snapshot,weights_snapshot,capacity_before,model_eligible,learning_weight,completed_level_counts,algorithm_version) values (?,?,?,?,0,'[]',30,'{}',18,true,1,?,2)",
                    userId, trainingStart.plusDays(index), zone.getId(), 20, "{\"1\":0,\"2\":0,\"3\":0,\"4\":0,\"5\":1}");
        }

        Map<String, Object> profile = fatigueService.recalibrateModel(userId);
        int persistedPrediction = jdbc.queryForObject("select predicted_score from fatigue_daily_summary where user_id=? and local_date=?", Integer.class, userId, summaryDate);
        int currentPrediction = ((Number) fatigueService.daily(userId, summaryDate).get("predictedScore")).intValue();

        assertThat(decimal(profile.get("capacity75"))).isGreaterThan(BigDecimal.valueOf(18));
        assertThat(persistedPrediction).isLessThan(beforePrediction).isEqualTo(currentPrediction);
    }

    @Test
    void oversizedSurveyIntegersAreRejectedBeforeConversion() {
        long userId = register("15100001018", "Oversized Survey User");

        assertThatThrownBy(() -> fatigueService.submitSurvey(userId, Map.of("score", Long.MAX_VALUE)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(400);
    }

    private static <T> List<T> runConcurrently(Callable<T> operation) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = List.of(
                    executor.submit(() -> { ready.countDown(); start.await(); return operation.call(); }),
                    executor.submit(() -> { ready.countDown(); start.await(); return operation.call(); }));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            return List.of(futures.get(0).get(15, TimeUnit.SECONDS), futures.get(1).get(15, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void durationInfersLevelWhenUserLeavesItUnset() {
        long userId = register("15100001040", "Duration User");
        LocalDate date = LocalDate.now(USER_ZONE);
        // 未选等级 + 预计 90 分钟 → 按参考时长推断为 4 级（≤120 分钟）
        Map<String, Object> created = scheduleService.createSchedule(userId, Map.of(
                "title", "未选等级的日程",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 9),
                "expectedMinutes", 90));
        assertThat(created).containsEntry("fatigueLevel", 4).containsEntry("fatigueLevelSource", "duration_estimated");
        assertThat(created.get("expectedMinutes")).isEqualTo(90);

        // 都未提供时按"一般"计入并标记为 default
        Map<String, Object> fallback = scheduleService.createSchedule(userId, Map.of(
                "title", "既无等级也无时长",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 10)));
        assertThat(fallback).containsEntry("fatigueLevel", 3).containsEntry("fatigueLevelSource", "default");

        // 用户手选等级时来源为 user，且时长照常保存
        Map<String, Object> explicit = scheduleService.createSchedule(userId, Map.of(
                "title", "手选等级",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 11),
                "fatigueLevel", 2,
                "expectedMinutes", 30));
        assertThat(explicit).containsEntry("fatigueLevel", 2).containsEntry("fatigueLevelSource", "user");
    }

    @Test
    void inferredLevelsDoNotTrainTheModel() {
        long userId = register("15100001041", "Inference Training User");
        LocalDate date = LocalDate.now(USER_ZONE);
        // 推断来源：完成负荷照常计入，但不写学习计数
        long inferred = id(scheduleService.createSchedule(userId, Map.of(
                "title", "推断等级任务",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 9),
                "expectedMinutes", 200)));
        scheduleService.setScheduleStatus(inferred, userId, "completed");
        Map<String, Object> inferredDaily = fatigueService.daily(userId, date);
        assertThat(decimal(inferredDaily, "completedLoad")).isGreaterThan(BigDecimal.ZERO);
        assertThat(countsOf(inferredDaily, "5")).isZero();

        // 用户手选等级：写学习计数
        long explicit = id(scheduleService.createSchedule(userId, Map.of(
                "title", "手选等级任务",
                "timeType", "deadline_task",
                "deadlineTime", at(date, 10),
                "fatigueLevel", 4)));
        scheduleService.setScheduleStatus(explicit, userId, "completed");
        Map<String, Object> explicitDaily = fatigueService.daily(userId, date);
        assertThat(countsOf(explicitDaily, "4")).isEqualTo(1);
    }

    @SuppressWarnings("unchecked")
    private int countsOf(Map<String, Object> daily, String level) {
        Object counts = daily.get("completedLevelCounts");
        if (!(counts instanceof Map<?, ?> map)) return 0;
        Object value = map.get(level);
        return value == null ? 0 : ((Number) value).intValue();
    }

    @Test
    void initialCapacitySelfReportSeedsCapacityAndIsRecorded() {
        long userId = register("15100001042", "Cold Start User");
        Map<String, Object> profile = fatigueService.setInitialCapacity(userId, "low");
        assertThat(decimal(profile, "capacity75")).isEqualByComparingTo(BigDecimal.valueOf(12));
        assertThat(profile.get("initialCapacitySource")).isEqualTo("self_report");

        // 已经产生有效样本后不允许再改初值
        jdbc.update("update user_fatigue_profile set valid_survey_days=1 where user_id=?", userId);
        assertThatThrownBy(() -> fatigueService.setInitialCapacity(userId, "high"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void streakAlertFiresAfterFiveHighLoadDays() {
        long userId = register("15100001043", "Streak User");
        LocalDate today = LocalDate.now(USER_ZONE);
        for (int offset = 6; offset >= 0; offset--) {
            LocalDate date = today.minusDays(offset);
            int score = offset <= 1 ? 90 : 75; // 近 7 天里 5 天 ≥70
            jdbc.update("insert into fatigue_daily_summary (user_id,local_date,timezone_snapshot,planned_load,completed_load,predicted_score,pending_count,completed_count,capacity_snapshot,algorithm_version,data_revision) values (?,?,?,?,?,?,0,0,18,2,1)",
                    userId, date, USER_ZONE.getId(), BigDecimal.valueOf(18), BigDecimal.ZERO, score);
        }
        fatigueService.profile(userId); // 首次读取才会建立疲劳档案，扫描只处理已建档用户
        int created = fatigueService.scanFatigueAlerts();
        assertThat(created).isGreaterThanOrEqualTo(1);
        assertThat(count("select count(*) from fatigue_alert_log where user_id=? and threshold_band='tired_streak'", userId)).isEqualTo(1);
        assertThat(count("select count(*) from notification where user_id=? and title='连续高负荷提醒'", userId)).isEqualTo(1);
    }

    @Test
    void degradedSelfReportHalvesLearningWeight() {
        long userId = register("15100001044", "Degraded User");
        LocalDate start = LocalDate.now(USER_ZONE).minusDays(12);
        for (int index = 0; index < 11; index++) {
            LocalDate date = start.plusDays(index);
            completedScheduleOn(userId, date, 3, 3);
            jdbc.update("insert into fatigue_survey (user_id,local_date,timezone_snapshot,score,external_factor_level,external_factor_tags,completed_load_snapshot,weights_snapshot,capacity_before,model_eligible,learning_weight,completed_level_counts,algorithm_version) values (?,?,?,?,0,'[]',3,'{}',18,true,1,'{\"1\":0,\"2\":0,\"3\":1,\"4\":0,\"5\":0}',2)",
                    userId, date, USER_ZONE.getId(), 60);
        }
        // 第 12 条自评仍是同一分档 → 触发退化，学习权重减半
        LocalDate latest = LocalDate.now(USER_ZONE).minusDays(1);
        completedScheduleOn(userId, latest, 3, 3);
        fatigueService.submitSurvey(userId, Map.of("localDate", latest.toString(), "score", 62,
                "externalFactorLevel", 0, "externalFactorTags", List.of()));

        assertThat(decimal(surveyOf(userId, latest), "learning_weight")).isEqualByComparingTo("0.5");
    }

    private long register(String phone, String nickname) {
        return authService.register(phone, "Abc12345", nickname, USER_ZONE.getId());
    }

    /** 造一条"在指定日期完成"的日程：先按该日期建单，再把完成快照回写到该日期。 */
    private long completedScheduleOn(long userId, LocalDate date, int level, int weight) {
        long scheduleId = id(scheduleService.createSchedule(userId, Map.of(
                "title", "Load on " + date,
                "timeType", "deadline_task",
                "deadlineTime", at(date, 9),
                "fatigueLevel", level)));
        jdbc.update("update schedule set status='completed',completed_at=?,completed_fatigue_level=?,completed_fatigue_weight=? where id=?",
                Timestamp.from(date.atTime(12, 0).atZone(USER_ZONE).toInstant()), level, BigDecimal.valueOf(weight), scheduleId);
        return scheduleId;
    }

    private Map<String, Object> surveyOf(long userId, LocalDate date) {
        return jdbc.queryForMap("select model_eligible,ineligible_reason,learning_weight,completed_load_snapshot from fatigue_survey where user_id=? and local_date=?", userId, date);
    }

    private static String at(LocalDate date, int hour) {
        return date.atTime(hour, 0).atZone(USER_ZONE).toOffsetDateTime().toString();
    }

    private static long id(Map<String, Object> item) {
        return ((Number) item.get("id")).longValue();
    }

    private static BigDecimal decimal(Map<String, Object> item, String key) {
        return decimal(item.get(key));
    }

    private static BigDecimal decimal(Object value) {
        return value == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(value));
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
