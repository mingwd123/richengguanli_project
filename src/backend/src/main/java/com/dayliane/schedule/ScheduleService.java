package com.dayliane.schedule;

import com.dayliane.common.BusinessException;
import com.dayliane.fatigue.FatigueService;
import com.dayliane.fatigue.Recovery;
import com.dayliane.team.TeamSettingService;
import com.dayliane.teamtask.TeamTaskService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class ScheduleService {
    private static final String COMPLETED_GROUP_SECTION = "__completed__";
    private static final List<String> LEVEL_SECTION_KEYS = List.of("5", "4", "3", "2", "1");
    /** 每日进度累计上限：达到即视为任务完成。 */
    private static final BigDecimal PROGRESS_COMPLETE = BigDecimal.valueOf(100);
    private static final String VISIBLE_OCCURRENCE_FILTER = " and not (status<>'completed' and series_id is not null and occurrence_date is not null"
            + " and exists (select 1 from schedule_series_exdate ex where ex.series_id=schedule.series_id and ex.excluded_date=schedule.occurrence_date))";
    private static final Logger log = LoggerFactory.getLogger(ScheduleService.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final DateTimeFormatter ICAL_UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter ICAL_LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final FatigueService fatigueService;
    private final TeamSettingService teamSettingService;
    private final ObjectProvider<TeamTaskService> teamTasks;

    public ScheduleService(JdbcTemplate jdbc, NamedParameterJdbcTemplate named, FatigueService fatigueService,
                           TeamSettingService teamSettingService, ObjectProvider<TeamTaskService> teamTasks) {
        this.jdbc = jdbc;
        this.named = named;
        this.fatigueService = fatigueService;
        this.teamSettingService = teamSettingService;
        this.teamTasks = teamTasks;
    }

    /** 疲劳等级及其来源：user（手选）/ duration_estimated（按预计时长推断）/ default（都未提供）。 */
    private record ResolvedFatigue(int level, String source) {
    }

    private ResolvedFatigue resolveFatigueLevel(Integer requestedLevel, Integer expectedMinutes) {
        if (requestedLevel != null) {
            validateScheduleLevel(requestedLevel, "fatigueLevel");
            return new ResolvedFatigue(requestedLevel, "user");
        }
        if (expectedMinutes != null) {
            return new ResolvedFatigue(fatigueService.inferLevelFromMinutes(expectedMinutes), "duration_estimated");
        }
        return new ResolvedFatigue(3, "default");
    }

    /** 预计投入时长（分钟，可选）：1–1440 之间；未提供或为 null 时返回 null。 */
    private static Integer expectedMinutesOf(Map<String, Object> req) {
        if (req == null || req.get("expectedMinutes") == null) return null;
        int minutes = intValue(req.get("expectedMinutes"), 0);
        if (minutes <= 0 || minutes > 1440) throw new BusinessException(400, "expectedMinutes must be between 1 and 1440");
        return minutes;
    }

    private static Integer requestedFatigueLevel(Map<String, Object> req) {
        return req == null || req.get("fatigueLevel") == null ? null : scheduleLevel(req, "fatigueLevel", 3);
    }

    @Transactional
    public Map<String, Object> createSchedule(long userId, Map<String, Object> req) {
        String title = text(req, "title");
        String timeType = textOr(req, "timeType", "deadline_task");
        int urgencyLevel = scheduleLevel(req, "urgencyLevel", 3);
        Integer expectedMinutes = expectedMinutesOf(req);
        ResolvedFatigue fatigue = resolveFatigueLevel(requestedFatigueLevel(req), expectedMinutes);
        int fatigueLevel = fatigue.level();
        String fatigueLevelSource = fatigue.source();
        if (title.isBlank()) throw new BusinessException(400, "title is required");
        if (!List.of("point_event", "deadline_task", "duration_task").contains(timeType)) throw new BusinessException(400, "timeType is invalid");
        Timestamp startTime = parseEditableTime(req.get("startTime"), "startTime");
        Timestamp endTime = parseEditableTime(req.get("endTime"), "endTime");
        Timestamp deadlineTime = parseEditableTime(req.get("deadlineTime"), "deadlineTime");
        if ("point_event".equals(timeType)) { endTime = null; deadlineTime = null; }
        if ("deadline_task".equals(timeType)) { startTime = null; endTime = null; }
        if ("duration_task".equals(timeType)) deadlineTime = null;
        validateScheduleTimes(timeType, startTime, endTime, deadlineTime);
        String rrule = nullableText(req.get("rrule"));
        if (rrule != null) RruleExpander.validate(rrule);
        boolean progressTrackingEnabled = booleanValue(req.get("progressTrackingEnabled"));
        Long teamTaskId = teamTaskId(req.get("teamTaskId"));
        String recovery = Recovery.type(req.get("recoveryType"));
        if (recovery != null && (rrule != null || progressTrackingEnabled || teamTaskId != null))
            throw new BusinessException(400, "恢复日程不支持重复、每日进度或团队关联");
        boolean follow = false;
        if (teamTaskId != null) {
            validateTeamMirrorFields(req, rrule, progressTrackingEnabled);
            if (req.get("fatigueLevel") == null || req.get("urgencyLevel") == null) {
                throw new BusinessException(400, "urgencyLevel and fatigueLevel are required");
            }
            teamSettingService.requireEnabled();
            Map<String, Object> source = teamTasks.getObject().lockPersonalScheduleSource(teamTaskId, userId, true);
            if (lockActiveTeamScheduleId(teamTaskId, userId) != null) throw mirrorConflict();
            Timestamp sourceDeadline = parseTime(Objects.toString(source.get("deadlineTime"), ""));
            Timestamp sourceStart = parseTime(Objects.toString(source.get("startTime"), ""));
            if (booleanValue(req.get("followTeamTime")) && (sourceDeadline != null || sourceStart != null)) {
                String sourceType = teamMirrorTimeType((String) source.get("timeType"), sourceDeadline);
                boolean matches = sourceType.equals(timeType) && switch (sourceType) {
                    case "duration_task" -> Objects.equals(sourceStart, startTime) && Objects.equals(sourceDeadline, endTime);
                    case "deadline_task" -> Objects.equals(sourceDeadline, deadlineTime);
                    default -> Objects.equals(sourceStart, startTime);
                };
                if (!matches) throw new BusinessException(409, "team task time has changed");
                follow = true;
            }
        }
        validateProgressTracking(progressTrackingEnabled, timeType, rrule);
        String seriesId = rrule == null ? null : UUID.randomUUID().toString();
        List<LocalDate> excludedDates = excludedDateList(req);
        Timestamp storedStartTime = startTime;
        Timestamp storedEndTime = endTime;
        Timestamp storedDeadlineTime = deadlineTime;
        boolean storedFollow = follow;
        Map<String, Object> group = resolvePersonalTaskGroup(userId, req);
        int sortOrder = nextScheduleSortOrder(userId, longValue(group.get("id")));
        KeyHolder keyHolder = new GeneratedKeyHolder();
        try {
            jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("insert into schedule (user_id,title,description,group_id,group_name,sort_order,time_type,start_time,end_time,deadline_time,status,urgency_level,fatigue_level,fatigue_level_source,expected_minutes,rrule,series_id,progress_tracking_enabled,source_type,source_team_task_id,follow_team_time,recovery_type) values (?,?,?,?,?,?,?,?,?,?, 'pending',?,?,?,?,?,?,?,?,?,?,?)", new String[]{"id"});
            ps.setLong(1, userId);
            ps.setString(2, title);
            ps.setString(3, text(req, "description"));
            ps.setLong(4, longValue(group.get("id")));
            ps.setString(5, String.valueOf(group.get("name")));
            ps.setInt(6, sortOrder);
            ps.setString(7, timeType);
            ps.setTimestamp(8, storedStartTime);
            ps.setTimestamp(9, storedEndTime);
            ps.setTimestamp(10, storedDeadlineTime);
            ps.setInt(11, urgencyLevel);
            ps.setInt(12, fatigueLevel);
            ps.setString(13, fatigueLevelSource);
            if (expectedMinutes == null) ps.setNull(14, java.sql.Types.INTEGER); else ps.setInt(14, expectedMinutes);
            ps.setString(15, rrule);
            ps.setString(16, seriesId);
            ps.setBoolean(17, progressTrackingEnabled);
            ps.setString(18, teamTaskId == null ? "personal" : "team_task");
            ps.setObject(19, teamTaskId, java.sql.Types.BIGINT);
            ps.setBoolean(20, storedFollow);
            ps.setString(21, recovery);
            return ps;
            }, keyHolder);
        } catch (DuplicateKeyException ex) {
            if (teamTaskId == null) throw ex;
            throw mirrorConflict();
        }
        long id = Objects.requireNonNull(keyHolder.getKey()).longValue();
        createScheduleReminders(userId, id, req);
        ZoneId zone = userZone(userId);
        Map<String, Object> created = requireSchedule(id, userId);
        if (seriesId != null) {
            LocalDate occurrenceDate = plannedDate(created, zone);
            jdbc.update("update schedule set occurrence_date=? where id=? and user_id=?", java.sql.Date.valueOf(occurrenceDate), id, userId);
            // Keep an excluded DTSTART as a hidden, cancelled series anchor. Its
            // occurrence identity remains stable so removing EXDATE can restore it.
            if (excludedDates.contains(occurrenceDate)) {
                jdbc.update("update schedule set status='cancelled' where id=? and user_id=?", id, userId);
                pausePendingReminders("schedule", id, userId);
            }
            saveExcludedDates(seriesId, excludedDates);
            LocalDate[] range = currentMonthRange(zone);
            materializeRange(userId, seriesId, range[0], range[1], zone);
        }
        created = requireSchedule(id, userId);
        recalculateScheduleDates(userId, null, created);
        return created;
    }

    private static BusinessException mirrorConflict() {
        return new BusinessException(409, "该任务已在你的日程中");
    }

    private static Long teamTaskId(Object raw) {
        if (raw == null) return null;
        try {
            long id = Long.parseLong(raw.toString());
            if (id > 0) return id;
        } catch (NumberFormatException ignored) {
            // Reject fractional and out-of-range IDs instead of coercing them.
        }
        throw new BusinessException(400, "teamTaskId is invalid");
    }

    private static void validateTeamMirrorFields(Map<String, Object> req, String rrule, boolean progress) {
        if (rrule != null || req.get("seriesId") != null || progress) {
            throw new BusinessException(400, "team task schedules do not support recurrence or daily progress");
        }
    }

    private static String teamMirrorTimeType(String type, Timestamp deadline) {
        return type != null ? type : deadline == null ? "point_event" : "deadline_task";
    }

    public Map<String, Object> teamScheduleSummary(long taskId, long userId) {
        return jdbc.query(scheduleSelect() + " from schedule where user_id=? and active_team_task_id=?",
                scheduleMapper(), userId, taskId).stream().findFirst().map(row -> Map.of(
                        "id", row.get("id"), "localDate", plannedDate(row, userZone(userId)).toString(),
                        "status", row.get("status"), "followTeamTime", row.get("followTeamTime"),
                        "fatigueLevel", row.get("fatigueLevel"), "urgencyLevel", row.get("urgencyLevel")
                )).orElse(null);
    }

    public Long lockActiveTeamScheduleId(long taskId, long userId) {
        return jdbc.query("select id from schedule where user_id=? and active_team_task_id=? for update",
                (rs, i) -> rs.getLong(1), userId, taskId).stream().findFirst().orElse(null);
    }

    private Map<String, Object> lockLinkedSchedule(long id, long userId) {
        Map<String, Object> current = requireSchedule(id, userId);
        Object taskId = current.get("sourceTeamTaskId");
        if (taskId == null) return current;
        jdbc.queryForObject("select id from team_task where id=? for update", Long.class, taskId);
        jdbc.query("select id from team_task_assignee where task_id=? and user_id=? and is_active=true for update",
                (rs, i) -> rs.getLong(1), taskId, userId);
        return jdbc.query(scheduleSelect() + " from schedule where id=? and user_id=? and deleted_at is null for update",
                scheduleMapper(), id, userId).stream().findFirst()
                .orElseThrow(() -> new BusinessException(404, "schedule not found"));
    }

    public void completeTeamMirror(long id, long userId, Timestamp completedAt, Integer level, BigDecimal weight) {
        Map<String, Object> before = lockLinkedSchedule(id, userId);
        int updated = jdbc.update("update schedule set status='completed',completed_at=?,completed_fatigue_level=?,completed_fatigue_weight=? where id=? and user_id=? and status='pending'",
                completedAt, level, weight, id, userId);
        if (updated != 1) throw new BusinessException(409, "personal schedule status has changed");
        pausePendingReminders("schedule", id, userId);
        recalculateScheduleDates(userId, before, requireSchedule(id, userId));
    }

    public void correctTeamMirrors(long taskId, Long userId, boolean keepPending, boolean includeCompleted) {
        lockMirrorAssignments(taskId);
        String sql = "select id,user_id from schedule where active_team_task_id=?"
                + (userId == null ? "" : " and user_id=?")
                + (includeCompleted ? "" : " and status='pending'") + " order by user_id,id for update";
        var rows = jdbc.queryForList(sql, userId == null ? new Object[]{taskId} : new Object[]{taskId, userId});
        for (Map<String, Object> row : rows) {
            long id = longValue(row.get("id"));
            long owner = longValue(row.get("user_id"));
            Map<String, Object> before = lockLinkedSchedule(id, owner);
            jdbc.update("update schedule set status=?,completed_at=null,completed_fatigue_level=null,completed_fatigue_weight=null where id=?",
                    keepPending ? "pending" : "cancelled", id);
            if (keepPending) resumePausedReminders("schedule", id, owner);
            else pausePendingReminders("schedule", id, owner);
            recalculateScheduleDates(owner, before, requireSchedule(id, owner));
        }
    }

    private void lockMirrorAssignments(long taskId) {
        jdbc.query("select id from team_task_assignee where task_id=? and is_active=true order by user_id,id for update",
                (rs, i) -> rs.getLong(1), taskId);
    }

    public Map<Long, Boolean> syncTeamMirrorTimes(long taskId, String type, Timestamp start, Timestamp deadline) {
        lockMirrorAssignments(taskId);
        var rows = jdbc.queryForList("select id,user_id,follow_team_time from schedule where active_team_task_id=? and status='pending' order by user_id,id for update", taskId);
        Map<Long, Boolean> results = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            long id = longValue(row.get("id"));
            long owner = longValue(row.get("user_id"));
            boolean follow = Boolean.TRUE.equals(row.get("follow_team_time"));
            boolean synced = follow && (start != null || deadline != null);
            if (synced) {
                Map<String, Object> before = lockLinkedSchedule(id, owner);
                String mirrorType = teamMirrorTimeType(type, deadline);
                jdbc.update("update schedule set time_type=?,start_time=?,end_time=?,deadline_time=? where id=?",
                        mirrorType, "deadline_task".equals(mirrorType) ? null : start,
                        "duration_task".equals(mirrorType) ? deadline : null,
                        "deadline_task".equals(mirrorType) ? deadline : null, id);
                recalculateScheduleDates(owner, before, requireSchedule(id, owner));
            } else if (follow) {
                jdbc.update("update schedule set follow_team_time=false where id=?", id);
            }
            results.put(owner, synced);
        }
        return results;
    }

    public Map<String, Object> listSchedules(long userId, int page, int size, String status, String groupName, String keyword, String dateFrom, String dateTo) {
        return listSchedules(userId, page, size, status, groupName, keyword, dateFrom, dateTo, "manual", "time", null, null);
    }

    public Map<String, Object> listSchedules(long userId, int page, int size, String status, String groupName, String keyword, String dateFrom, String dateTo, String sort) {
        return listSchedules(userId, page, size, status, groupName, keyword, dateFrom, dateTo, sort, "time", null, null);
    }

    public Map<String, Object> listSchedules(long userId, int page, int size, String status, String groupName, String keyword, String dateFrom, String dateTo, String sort, String viewMode, Integer urgencyLevel, Integer fatigueLevel) {
        return listSchedules(userId, page, size, status, groupName, keyword, dateFrom, dateTo, sort, viewMode, urgencyLevel, fatigueLevel, false);
    }

    public Map<String, Object> listSchedules(long userId, int page, int size, String status, String groupName, String keyword, String dateFrom, String dateTo, String sort, String viewMode, Integer urgencyLevel, Integer fatigueLevel, boolean quickScope) {
        StringBuilder where = new StringBuilder(" from schedule where user_id=:userId and deleted_at is null" + VISIBLE_OCCURRENCE_FILTER);
        MapSqlParameterSource p = new MapSqlParameterSource("userId", userId);
        if (!blank(groupName)) { where.append(" and group_name=:groupName"); p.addValue("groupName", groupName); }
        if (!blank(keyword)) { where.append(" and (title like :keyword or description like :keyword2)"); String kw = "%" + keyword + "%"; p.addValue("keyword", kw); p.addValue("keyword2", kw); }
        String safeViewMode = normalizeViewMode(viewMode);
        if (urgencyLevel != null) { validateScheduleLevel(urgencyLevel, "urgencyLevel"); where.append(" and recovery_type is null and urgency_level=:urgencyLevel"); p.addValue("urgencyLevel", urgencyLevel); }
        if (fatigueLevel != null) { validateScheduleLevel(fatigueLevel, "fatigueLevel"); where.append(" and recovery_type is null and fatigue_level=:fatigueLevel"); p.addValue("fatigueLevel", fatigueLevel); }
        ZoneId zone = userZone(userId);
        LocalDate fromDate = blank(dateFrom) ? null : parseFilterDate(dateFrom, "dateFrom");
        LocalDate toDate = blank(dateTo) ? null : parseFilterDate(dateTo, "dateTo");
        if (fromDate != null && toDate != null && toDate.isBefore(fromDate)) {
            throw new BusinessException(400, "dateTo must not be before dateFrom");
        }
        ensureMonthsMaterialized(userId, fromDate, toDate, zone);
        if (quickScope && (blank(status) || "pending".equals(status))) {
            Instant quickNow = Instant.now();
            Instant quickStart = LocalDate.now(zone).atStartOfDay(zone).toInstant();
            Instant quickEnd = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant();
            where.append(" and status='pending' and ((time_type='deadline_task' and (deadline_time is null or deadline_time<:quickNow or (deadline_time>=:quickStart and deadline_time<:quickEnd)))")
                    .append(" or (time_type='point_event' and (start_time is null or start_time<:quickNow or (start_time>=:quickStart and start_time<:quickEnd)))")
                    .append(" or (time_type='duration_task' and (start_time is null or start_time<:quickEnd)))");
            p.addValue("quickNow", Timestamp.from(quickNow));
            p.addValue("quickStart", Timestamp.from(quickStart));
            p.addValue("quickEnd", Timestamp.from(quickEnd));
        }
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        List<Map<String, Object>> all = named.query(scheduleSelect() + where, p, scheduleMapper());
        applyCurrentFatigueWeights(userId, all);
        if (fromDate != null || toDate != null) {
            all.removeIf(item -> !matchesDateRange(item, fromDate, toDate, zone));
        }
        if (quickScope && (blank(status) || "pending".equals(status))) {
            all.removeIf(item -> !isQuickTimelineItem(item, zone));
        }
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        for (Map<String, Object> item : all) {
            String itemStatus = String.valueOf(item.getOrDefault("status", ""));
            statusCounts.merge(itemStatus, 1L, Long::sum);
        }
        if (!blank(status)) all.removeIf(item -> !Objects.equals(status, item.get("status")));
        Map<Long, Integer> groupOrder = personalGroupOrder(userId);
        String safeSort = blank(sort) ? "manual" : sort;
        Comparator<Map<String, Object>> comparator = scheduleComparator(safeViewMode, safeSort, status, zone, groupOrder);
        if ("urgency".equals(safeViewMode) || "fatigue".equals(safeViewMode)) {
            comparator = Comparator.comparing((Map<String,Object> item) -> item.get("recoveryType") != null).thenComparing(comparator);
        }
        all.sort(comparator);
        decorateViewRows(all, safeViewMode, zone);
        // P06：进度任务的完成负荷按每日记录批量聚合，避免逐条查询；摘要与列表共用同一口径。
        applyProgressCompletedLoads(userId, all);
        List<Map<String, Object>> summaries = sectionSummaries(all, safeViewMode, zone, groupOrder);
        int total = all.size();
        int from = Math.min((safePage - 1) * safeSize, total);
        int to = Math.min(from + safeSize, total);
        List<Map<String, Object>> rows = new ArrayList<>(all.subList(from, to));
        addReminderSummaries(rows, userId);
        if (rows.stream().anyMatch(row -> row.get("sourceTeamTaskId") != null) && teamSettingService.isEnabled()) {
            rows.forEach(row -> row.put("teamScheduleBadge", row.get("sourceTeamTaskId") != null));
        }
        Map<String, Object> result = new LinkedHashMap<>(pagedResult(rows, total, safePage, safeSize));
        result.put("viewMode", safeViewMode);
        result.put("sectionSummaries", summaries);
        result.put("statusCounts", statusCounts);
        result.put("scope", quickScope ? "quick" : "all");
        long revision = fatigueService.currentDataRevision(userId);
        result.put("dataRevision", revision);
        result.put("revision", String.valueOf(revision));
        return result;
    }

    private static boolean isQuickTimelineItem(Map<String, Object> item, ZoneId zone) {
        return switch (timeSection(item, zone)) {
            case "overdue", "today", "unscheduled" -> true;
            default -> false;
        };
    }

    public List<Map<String, Object>> listSchedulesInRange(long userId, String status, Instant startInclusive, Instant endExclusive) {
        ZoneId zone = userZone(userId);
        ensureRangeMaterialized(userId, startInclusive, endExclusive, zone);
        String sql = scheduleSelect() + " from schedule where user_id=? and deleted_at is null" + VISIBLE_OCCURRENCE_FILTER
                + (status == null ? "" : " and status=?")
                + " order by coalesce(deadline_time,end_time,start_time,created_at),id";
        List<Map<String, Object>> rows = status == null
                ? jdbc.query(sql, scheduleMapper(), userId)
                : jdbc.query(sql, scheduleMapper(), userId, status);
        applyCurrentFatigueWeights(userId, rows);
        rows.removeIf(item -> !overlapsRange(item, startInclusive, endExclusive));
        addReminderSummaries(rows, userId);
        return rows;
    }

    public Map<String, Object> calendar(long userId, int year, int month) {
        YearMonth yearMonth;
        try {
            yearMonth = YearMonth.of(year, month);
        } catch (DateTimeException ex) {
            throw new BusinessException(400, "year or month is invalid");
        }
        materializeCalendarMonth(userId, year, month);
        ZoneId zone = userZone(userId);
        Instant monthStart = yearMonth.atDay(1).atStartOfDay(zone).toInstant();
        Instant nextMonthStart = yearMonth.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant();
        List<Map<String, Object>> all = listSchedulesInRange(userId, null, monthStart, nextMonthStart);
        List<Map<String, Object>> days = new ArrayList<>();
        for (int day = 1; day <= yearMonth.lengthOfMonth(); day++) {
            LocalDate date = yearMonth.atDay(day);
            List<Map<String, Object>> schedules = all.stream().filter(item -> overlapsDay(item, date, zone)).toList();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", date.toString());
            row.put("hasSchedule", !schedules.isEmpty());
            row.put("pendingCount", schedules.stream().filter(item -> "pending".equals(item.get("status"))).count());
            row.put("completedCount", schedules.stream().filter(item -> "completed".equals(item.get("status"))).count());
            row.put("schedules", schedules);
            days.add(row);
        }
        return Map.of("year", year, "month", month, "timezone", zone.getId(), "days", days);
    }

    public ZoneId userZone(long userId) {
        String timezone = jdbc.queryForObject("select timezone from `user` where id=? and deleted_at is null", String.class, userId);
        try {
            return ZoneId.of(timezone == null ? "Asia/Shanghai" : timezone);
        } catch (DateTimeException ex) {
            return ZoneId.of("Asia/Shanghai");
        }
    }

    private static boolean overlapsDay(Map<String, Object> schedule, LocalDate date, ZoneId zone) {
        Instant dayStart = date.atStartOfDay(zone).toInstant();
        Instant dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant();
        Instant start = instantValue(schedule.get("startTime"));
        Instant end = instantValue(schedule.get("endTime"));
        if ("duration_task".equals(schedule.get("timeType")) && start != null && end != null) {
            return start.isBefore(dayEnd) && end.isAfter(dayStart);
        }
        Instant point = instantValue(schedule.get("deadlineTime"));
        if (point == null) point = start;
        if (point == null) point = instantValue(schedule.get("createdAt"));
        return point != null && !point.isBefore(dayStart) && point.isBefore(dayEnd);
    }

    private static Instant instantValue(Object value) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        try {
            return OffsetDateTime.parse(String.valueOf(value)).toInstant();
        } catch (DateTimeException ex) {
            return null;
        }
    }

    private static Comparator<Map<String, Object>> scheduleComparator(String viewMode, String sort, String status, ZoneId zone, Map<Long, Integer> groupOrder) {
        if ("completed".equals(status)) {
            return completedViewComparator(viewMode);
        }
        if (!"manual".equals(sort) || "group".equals(viewMode)) {
            return switch (sort) {
                case "manual" -> manualComparator(zone, groupOrder);
                case "time_asc" -> timeViewComparator(zone);
                case "time_desc" -> Comparator.comparing(ScheduleService::legacyTime, Comparator.nullsFirst(Comparator.reverseOrder()))
                        .thenComparing(Comparator.comparingLong(ScheduleService::scheduleId).reversed());
                case "created_desc" -> Comparator.comparing(ScheduleService::createdTime, Comparator.nullsFirst(Comparator.reverseOrder()))
                        .thenComparing(Comparator.comparingLong(ScheduleService::scheduleId).reversed());
                case "title_asc" -> Comparator.comparing((Map<String, Object> item) -> String.valueOf(item.getOrDefault("title", "")), String.CASE_INSENSITIVE_ORDER)
                        .thenComparingLong(ScheduleService::scheduleId);
                case "urgency_desc" -> urgencyViewComparator(zone);
                case "fatigue_desc" -> fatigueViewComparator(zone);
                default -> throw new BusinessException(400, "sort is invalid");
            };
        }
        return switch (viewMode) {
            case "time" -> timeViewComparator(zone);
            case "group" -> groupViewComparator(zone, groupOrder);
            case "urgency" -> urgencyViewComparator(zone);
            case "fatigue" -> fatigueViewComparator(zone);
            default -> throw new BusinessException(400, "viewMode is invalid");
        };
    }

    private static Comparator<Map<String, Object>> completedViewComparator(String viewMode) {
        Comparator<Map<String, Object>> completedAt = Comparator
                .comparing(ScheduleService::completedTime, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Comparator.comparingLong(ScheduleService::scheduleId).reversed());
        return switch (viewMode) {
            case "time", "group" -> completedAt;
            case "urgency" -> Comparator
                    .comparingInt((Map<String, Object> item) -> intValue(item.get("urgencyLevel"), 3)).reversed()
                    .thenComparing(completedAt);
            case "fatigue" -> Comparator
                    .comparingInt((Map<String, Object> item) -> intValue(item.get("fatigueLevel"), 3)).reversed()
                    .thenComparing(completedAt);
            default -> throw new BusinessException(400, "viewMode is invalid");
        };
    }

    private static boolean overlapsRange(Map<String, Object> item, Instant startInclusive, Instant endExclusive) {
        Instant rangeStart = dateRangeStart(item);
        Instant rangeEnd = dateRangeEnd(item);
        if (rangeStart == null && rangeEnd == null) return false;
        if (rangeStart == null) rangeStart = rangeEnd;
        if (rangeEnd == null) rangeEnd = rangeStart;
        // A timed interval ending at midnight occupies no time on the next day.
        // A point event or deadline exactly at that midnight belongs to the new day.
        boolean interval = rangeEnd.isAfter(rangeStart);
        return (startInclusive == null || (interval ? rangeEnd.isAfter(startInclusive) : !rangeEnd.isBefore(startInclusive)))
                && (endExclusive == null || rangeStart.isBefore(endExclusive));
    }

    private static Comparator<Map<String, Object>> manualComparator(ZoneId zone, Map<Long, Integer> groupOrder) {
        return Comparator.comparingInt((Map<String, Object> item) -> groupOrderOf(item, groupOrder))
                .thenComparingInt(item -> intValue(item.get("sortOrder"), Integer.MAX_VALUE))
                .thenComparing(ScheduleService::legacyTime, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingLong(ScheduleService::scheduleId);
    }

    private static Comparator<Map<String, Object>> timeViewComparator(ZoneId zone) {
        return Comparator.comparingInt((Map<String, Object> item) -> timeSectionRank(timeSection(item, zone)))
                .thenComparing((a, b) -> Boolean.compare(isOverdueOrMissed(b), isOverdueOrMissed(a)))
                .thenComparing(ScheduleService::effectiveTime, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Comparator.comparingInt((Map<String, Object> item) -> intValue(item.get("urgencyLevel"), 3)).reversed())
                .thenComparingLong(ScheduleService::scheduleId);
    }

    private static Comparator<Map<String, Object>> groupViewComparator(ZoneId zone, Map<Long, Integer> groupOrder) {
        return Comparator.comparingInt((Map<String, Object> item) -> groupSectionRank(item, groupOrder))
                .thenComparing((a, b) -> Boolean.compare(isOverdueOrMissed(b), isOverdueOrMissed(a)))
                .thenComparingInt(item -> intValue(item.get("sortOrder"), Integer.MAX_VALUE))
                .thenComparing(ScheduleService::effectiveTime, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingLong(ScheduleService::scheduleId);
    }

    private static Comparator<Map<String, Object>> urgencyViewComparator(ZoneId zone) {
        return Comparator.comparingInt((Map<String, Object> item) -> intValue(item.get("urgencyLevel"), 3)).reversed()
                .thenComparing((a, b) -> Boolean.compare(isOverdueOrMissed(b), isOverdueOrMissed(a)))
                .thenComparing(ScheduleService::effectiveTime, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Comparator.comparingInt((Map<String, Object> item) -> intValue(item.get("fatigueLevel"), 3)).reversed())
                .thenComparingLong(ScheduleService::scheduleId);
    }

    private static Comparator<Map<String, Object>> fatigueViewComparator(ZoneId zone) {
        return Comparator.comparingInt((Map<String, Object> item) -> intValue(item.get("fatigueLevel"), 3)).reversed()
                .thenComparing(Comparator.comparingInt((Map<String, Object> item) -> intValue(item.get("urgencyLevel"), 3)).reversed())
                .thenComparing(ScheduleService::effectiveTime, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingLong(ScheduleService::scheduleId);
    }

    public Map<String, Object> requireSchedule(long id, long userId) {
        try {
            Map<String, Object> item = jdbc.queryForObject(scheduleSelect() + " from schedule where id=? and user_id=? and deleted_at is null", scheduleMapper(), id, userId);
            item.put("fatigueWeight", item.get("recoveryType") != null ? BigDecimal.ZERO : fatigueService.currentWeight(userId, intValue(item.get("fatigueLevel"), 3)));
            if (item.get("sourceTeamTaskId") != null && teamSettingService.isEnabled()) {
                jdbc.query("select t.title from team_task t join team_member m on m.team_id=t.team_id and m.user_id=? and m.status='active' "
                                + "where t.id=? and t.deleted_at is null and t.approval_status='approved'",
                        (rs, i) -> rs.getString(1), userId, item.get("sourceTeamTaskId")).stream().findFirst()
                        .ifPresent(title -> item.put("sourceTeamTaskTitle", title));
            }
            if (Boolean.TRUE.equals(item.get("progressTrackingEnabled"))) {
                // P06：详情页与列表使用同一口径的进度累计负荷。
                BigDecimal progressLoad = jdbc.queryForObject("select coalesce(sum(completed_load),0) from schedule_progress_daily where schedule_id=? and user_id=?",
                        BigDecimal.class, id, userId);
                item.put("progressCompletedLoad", progressLoad == null ? BigDecimal.ZERO : progressLoad);
            }
            int reminderCount = count("select count(*) from reminder where target_type='schedule' and target_id=? and status='pending'", id);
            item.put("hasReminder", reminderCount > 0);
            item.put("reminderCount", reminderCount);
            item.put("pendingReminders", jdbc.query("select id,remind_at remindAt,status from reminder where user_id=? and target_type='schedule' and target_id=? and status='pending' order by remind_at", (rs, i) -> Map.of(
                    "id", rs.getLong("id"), "remindAt", iso(rs.getTimestamp("remindAt")), "status", rs.getString("status")), userId, id));
            addReminderSummary(item, userId);
            Object seriesId = item.get("seriesId");
            if (seriesId != null) {
                item.put("excludedDates", excludedDatesFor(String.valueOf(seriesId)).stream().map(LocalDate::toString).toList());
            }
            return item;
        } catch (EmptyResultDataAccessException ex) {
            throw new BusinessException(404, "schedule not found");
        }
    }

    @Transactional
    public Map<String, Object> updateSchedule(long id, long userId, Map<String, Object> req) {
        Map<String, Object> current = lockLinkedSchedule(id, userId);
        String title = req.containsKey("title") ? text(req, "title").trim() : String.valueOf(current.get("title"));
        String description = req.containsKey("description") ? text(req, "description") : Objects.toString(current.get("description"), "");
        String timeType = req.containsKey("timeType") ? text(req, "timeType") : String.valueOf(current.get("timeType"));
        int urgencyLevel = req.containsKey("urgencyLevel") ? scheduleLevel(req, "urgencyLevel", 3) : intValue(current.get("urgencyLevel"), 3);
        Integer expectedMinutes = req.containsKey("expectedMinutes")
                ? expectedMinutesOf(req)
                : (current.get("expectedMinutes") == null ? null : intValue(current.get("expectedMinutes"), 0));
        // 未提交 fatigueLevel 时保持原等级与原来源；提交了才重新解析（可能由时长推断）。
        ResolvedFatigue fatigue = req.containsKey("fatigueLevel")
                ? resolveFatigueLevel(requestedFatigueLevel(req), expectedMinutes)
                : new ResolvedFatigue(intValue(current.get("fatigueLevel"), 3), String.valueOf(current.getOrDefault("fatigueLevelSource", "user")));
        int fatigueLevel = fatigue.level();
        String fatigueLevelSource = fatigue.source();
        if (title.isBlank()) throw new BusinessException(400, "title is required");
        if (!List.of("point_event", "deadline_task", "duration_task").contains(timeType)) throw new BusinessException(400, "timeType is invalid");
        Timestamp currentStartTime = parseTime(String.valueOf(current.getOrDefault("startTime", "")));
        Timestamp currentEndTime = parseTime(String.valueOf(current.getOrDefault("endTime", "")));
        Timestamp currentDeadlineTime = parseTime(String.valueOf(current.getOrDefault("deadlineTime", "")));
        Timestamp startTime = req.containsKey("startTime") ? parseEditableTime(req.get("startTime"), "startTime") : currentStartTime;
        Timestamp endTime = req.containsKey("endTime") ? parseEditableTime(req.get("endTime"), "endTime") : currentEndTime;
        Timestamp deadlineTime = req.containsKey("deadlineTime") ? parseEditableTime(req.get("deadlineTime"), "deadlineTime") : currentDeadlineTime;
        if ("point_event".equals(timeType)) { endTime = null; deadlineTime = null; }
        if ("deadline_task".equals(timeType)) { startTime = null; endTime = null; }
        if ("duration_task".equals(timeType)) deadlineTime = null;
        validateScheduleTimes(timeType, startTime, endTime, deadlineTime);
        String recovery = Recovery.type(req.getOrDefault("recoveryType", current.get("recoveryType")));
        if (!Objects.equals(recovery, current.get("recoveryType")) && !"pending".equals(current.get("status")))
            throw new BusinessException(400, "仅待办日程支持修改恢复类型");
        boolean currentProgressTracking = Boolean.TRUE.equals(current.get("progressTrackingEnabled"));
        boolean progressTrackingEnabled = req.containsKey("progressTrackingEnabled")
                ? booleanValue(req.get("progressTrackingEnabled"))
                : currentProgressTracking;
        if (recovery != null && (progressTrackingEnabled || currentProgressTracking || current.get("sourceTeamTaskId") != null
                || nullableText(current.get("seriesId")) != null || nullableText(req.get("rrule")) != null))
            throw new BusinessException(400, "恢复日程不支持重复、每日进度或团队关联");
        if (current.get("sourceTeamTaskId") != null) {
            validateTeamMirrorFields(req, nullableText(req.get("rrule")), progressTrackingEnabled);
            if (!timeType.equals(current.get("timeType")) || !Objects.equals(startTime, currentStartTime)
                    || !Objects.equals(endTime, currentEndTime) || !Objects.equals(deadlineTime, currentDeadlineTime)) {
                jdbc.update("update schedule set follow_team_time=false where id=?", id);
            }
        }
        validateProgressTracking(progressTrackingEnabled, timeType, nullableText(current.get("seriesId")));
        if (progressTrackingEnabled != currentProgressTracking) {
            if (!"pending".equals(current.get("status"))) {
                throw new BusinessException(400, "daily progress can only be changed while the schedule is pending");
            }
            if (!progressTrackingEnabled && hasProgressRecords(userId, id)) {
                throw new BusinessException(400, "remove the daily progress records before disabling daily progress");
            }
        }
        Map<String, Object> group = req.containsKey("groupId") || req.containsKey("groupName") ? resolvePersonalTaskGroup(userId, req) : null;
        Integer sortOrder = group == null ? null : nextScheduleSortOrder(userId, longValue(group.get("id")));
        jdbc.update("update schedule set title=?, description=?, group_id=coalesce(?,group_id), group_name=coalesce(?,group_name), sort_order=coalesce(?,sort_order), time_type=?, start_time=?, end_time=?, deadline_time=?, urgency_level=?, fatigue_level=?, fatigue_level_source=?, expected_minutes=?, progress_tracking_enabled=?, recovery_type=? where id=? and user_id=?",
                title, description, group == null ? null : longValue(group.get("id")), group == null ? null : String.valueOf(group.get("name")), sortOrder, timeType, startTime, endTime, deadlineTime, urgencyLevel, fatigueLevel, fatigueLevelSource, expectedMinutes, progressTrackingEnabled, recovery, id, userId);
        if (req.containsKey("remindAt") || req.containsKey("remindAts")) {
            cancelRestorableReminders("schedule", id, userId);
            createScheduleReminders(userId, id, req);
            if (!"pending".equals(current.get("status"))) pausePendingReminders("schedule", id, userId);
        }
        Map<String, Object> updated = requireSchedule(id, userId);
        recalculateScheduleDates(userId, current, updated);
        return updated;
    }

    @Transactional
    public void deleteSchedule(long id, long userId) {
        Map<String, Object> current = lockLinkedSchedule(id, userId);
        String seriesId = nullableText(current.get("seriesId"));
        LocalDate occurrenceDate = occurrenceDateOf(current);
        if (seriesId != null && occurrenceDate == null) {
            deleteSeries(userId, seriesId, Map.of());
            return;
        }
        boolean retainedSeriesAnchor = false;
        if (seriesId != null) {
            insertExcludedDate(seriesId, occurrenceDate);
            Map<String, Object> seed = seedRowOrNull(seriesId, userId);
            if (seed != null && longValue(seed.get("id")) == id) {
                // The first row also anchors DTSTART. Hide it as an excluded
                // occurrence instead of deleting the only recurrence baseline.
                jdbc.update("update schedule set status='cancelled', completed_at=null, completed_fatigue_level=null, completed_fatigue_weight=null where id=? and user_id=?",
                        id, userId);
                retainedSeriesAnchor = true;
            } else {
                detachAndRemoveOccurrence(id, userId);
            }
        } else {
            jdbc.update("update schedule set deleted_at=utc_timestamp(), deleted_by=? where id=? and user_id=?", userId, id, userId);
        }
        if (seriesId == null || retainedSeriesAnchor) removeExecution(id, userId);
        if (seriesId == null) jdbc.update("delete from schedule_attachment where user_id=? and schedule_id=?", userId, id);
        if (retainedSeriesAnchor) pausePendingReminders("schedule", id, userId);
        else cancelRestorableReminders("schedule", id, userId);
        if ("completed".equals(current.get("status"))) returnTeamMirrorLoad(current, userId);
        recalculateScheduleDates(userId, current, null);
    }

    @Transactional
    public Map<String, Object> setScheduleStatus(long id, long userId, String status) {
        Map<String, Object> schedule = lockLinkedSchedule(id, userId);
        String current = String.valueOf(schedule.get("status"));
        if (!List.of("pending", "completed", "cancelled").contains(status)) throw new BusinessException(400, "status is invalid");
        if (schedule.get("sourceTeamTaskId") != null && "completed".equals(current) && current.equals(status)) {
            return Map.of("id", id, "status", status);
        }
        if (current.equals(status)) throw new BusinessException(400, "schedule is already " + status);
        if (!"pending".equals(current) && !"pending".equals(status)) throw new BusinessException(400, "schedule must be restored before changing to " + status);
        if (schedule.get("sourceTeamTaskId") instanceof Number sourceId) {
            long taskId = sourceId.longValue();
            if ("completed".equals(status)) {
                Map<String, Object> source = teamTasks.getObject().lockPersonalScheduleSource(taskId, userId, false);
                @SuppressWarnings("unchecked")
                Map<String, Object> assignment = (Map<String, Object>) source.get("assignment");
                if ("accepted".equals(assignment.get("status"))) {
                    teamTasks.getObject().completeTeamTask(taskId, userId, Map.of("fatigueLevel", schedule.get("fatigueLevel")));
                } else if ("completed".equals(assignment.get("status"))) {
                    Map<String, Object> snapshot = jdbc.queryForMap("select completed_at,completed_fatigue_level,completed_fatigue_weight_snapshot from team_task_assignee where id=? for update", assignment.get("id"));
                    jdbc.update("update team_task_assignee set completed_fatigue_weight=null where id=?", assignment.get("id"));
                    Number level = (Number) snapshot.get("completed_fatigue_level");
                    completeTeamMirror(id, userId, (Timestamp) snapshot.get("completed_at"),
                            level == null ? null : level.intValue(), (BigDecimal) snapshot.get("completed_fatigue_weight_snapshot"));
                } else {
                    throw new BusinessException(409, "task is no longer assigned to you");
                }
                return Map.of("id", id, "status", status);
            }
            if ("cancelled".equals(current) && "pending".equals(status)) {
                teamSettingService.requireEnabled();
                teamTasks.getObject().lockPersonalScheduleSource(taskId, userId, true);
                if (lockActiveTeamScheduleId(taskId, userId) != null) throw mirrorConflict();
                jdbc.update("update schedule set follow_team_time=false where id=?", id);
            }
            if ("completed".equals(current)) returnTeamMirrorLoad(schedule, userId);
        }
        if ("completed".equals(status) && Boolean.TRUE.equals(schedule.get("progressTrackingEnabled"))) {
            throw new BusinessException(400, "schedule with daily progress must be completed by submitting progress up to 100%");
        }
        if ("completed".equals(status)) {
            Integer level = jdbc.queryForObject("select fatigue_level from schedule where id=? and user_id=?", Integer.class, id, userId);
            int completedLevel = level == null ? 3 : level;
            jdbc.update("update schedule set status=?, completed_at=?, recovery_feedback=null, completed_fatigue_level=?, completed_fatigue_weight=? where id=? and user_id=?",
                    status, new Timestamp(System.currentTimeMillis()), schedule.get("recoveryType") == null ? completedLevel : null, schedule.get("recoveryType") == null ? fatigueService.currentWeight(userId, completedLevel) : null, id, userId);
        } else if ("pending".equals(status)) {
            jdbc.update("update schedule set status=?, completed_at=null, completed_fatigue_level=null, completed_fatigue_weight=null where id=? and user_id=?", status, id, userId);
        } else {
            jdbc.update("update schedule set status=? where id=? and user_id=?", status, id, userId);
        }
        if (List.of("completed", "cancelled").contains(status)) pausePendingReminders("schedule", id, userId);
        else resumePausedReminders("schedule", id, userId);
        Map<String, Object> updated = requireSchedule(id, userId);
        recalculateScheduleDates(userId, schedule, updated);
        return Map.of("id", id, "status", status);
    }

    private void returnTeamMirrorLoad(Map<String, Object> schedule, long userId) {
        if (schedule.get("sourceTeamTaskId") != null) {
            jdbc.update("update team_task_assignee set completed_fatigue_weight=completed_fatigue_weight_snapshot where task_id=? and user_id=? and status='completed' and is_active=true",
                    schedule.get("sourceTeamTaskId"), userId);
        }
    }

    // ------------------------------------------------------------------
    // 阶段 1A：个人长期任务每日进度与疲劳
    // ------------------------------------------------------------------

    public Map<String, Object> scheduleProgress(long scheduleId, long userId) {
        Map<String, Object> schedule = requireSchedule(scheduleId, userId);
        return progressResponse(userId, schedule);
    }

    @Transactional
    public Map<String, Object> submitScheduleProgress(long scheduleId, long userId, Map<String, Object> req) {
        // P01：并发提交必须在行锁内重新读取状态与累计进度，不能用事务外的旧快照算增量。
        Map<String, Object> locked = lockProgressSchedule(scheduleId, userId);
        if (!Boolean.TRUE.equals(locked.get("progressTrackingEnabled"))) {
            throw new BusinessException(400, "schedule does not enable daily progress");
        }
        if (!"pending".equals(String.valueOf(locked.get("status")))) {
            throw new BusinessException(400, "schedule must be pending to submit daily progress");
        }
        BigDecimal cumulative = requiredDecimal(req, "cumulativeProgress");
        validateProgressPercent(cumulative, "cumulativeProgress");
        BigDecimal current = decimalValue(locked.get("progressPercent"), BigDecimal.ZERO);
        BigDecimal delta = cumulative.subtract(current);
        if (delta.signum() < 0) {
            throw new BusinessException(400, "progress cannot decrease; use the history correction endpoint");
        }
        ZoneId zone = userZone(userId);
        LocalDate progressDate = LocalDate.now(zone);
        if (delta.signum() == 0) {
            // 当日没有新增进度：不重复累计负荷；若累计进度已到 100%（例如任务被重新打开后再完成）则补记完成。
            LocalDate completedOn = cumulative.compareTo(PROGRESS_COMPLETE) == 0
                    ? syncProgressCompletion(userId, scheduleId, "pending")
                    : null;
            LinkedHashSet<LocalDate> dates = new LinkedHashSet<>();
            dates.add(progressDate);
            if (completedOn != null) dates.add(completedOn);
            assertProgressConsistency(userId, scheduleId);
            fatigueService.recalculateDates(userId, List.copyOf(dates), false);
            return scheduleProgress(scheduleId, userId);
        }
        boolean trackingOn = fatigueService.trackingEnabledFor(userId);
        Integer level = null;
        BigDecimal weight = null;
        if (trackingOn) {
            level = requiredScheduleLevel(req, "fatigueLevel");
            weight = fatigueService.currentWeight(userId, level);
        } else if (req != null && req.get("fatigueLevel") != null) {
            throw new BusinessException(400, "fatigueLevel is not allowed when fatigue tracking is disabled");
        }
        BigDecimal dayDelta = existingProgressDeltaForUpdate(userId, scheduleId, progressDate).add(delta);
        if (dayDelta.compareTo(PROGRESS_COMPLETE) > 0) throw new BusinessException(400, "daily progress cannot exceed 100");
        BigDecimal load = trackingOn ? progressLoad(dayDelta, weight) : BigDecimal.ZERO;
        saveProgressDaily(userId, scheduleId, progressDate, dayDelta, cumulative, level, weight, load);
        jdbc.update("insert into fatigue_progress_event(daily_id,occurred_ms,delta,weight) select id,?,?,? from schedule_progress_daily where schedule_id=? and user_id=? and progress_date=?",
                fatigueService.progressEventTime(userId, progressDate), delta, weight == null ? BigDecimal.ZERO : weight, scheduleId, userId, progressDate);
        jdbc.update("update schedule set progress_percent=? where id=? and user_id=? and deleted_at is null", cumulative, scheduleId, userId);
        LinkedHashSet<LocalDate> touched = new LinkedHashSet<>();
        touched.add(progressDate);
        LocalDate completedOn = cumulative.compareTo(PROGRESS_COMPLETE) == 0
                ? syncProgressCompletion(userId, scheduleId, "pending")
                : null;
        if (completedOn != null) touched.add(completedOn);
        assertProgressConsistency(userId, scheduleId);
        fatigueService.recalculateDates(userId, List.copyOf(touched), trackingOn);
        return scheduleProgress(scheduleId, userId);
    }

    /** 锁内读取进度任务的关键字段：并发下必须以此为准，不能复用事务外快照。 */
    private Map<String, Object> lockProgressSchedule(long scheduleId, long userId) {
        List<Map<String, Object>> rows = jdbc.query(
                "select id,status,progress_percent progressPercent,progress_tracking_enabled progressTrackingEnabled," +
                        "progress_completed_date progressCompletedDate,completed_at completedAt,start_time startTime,created_at createdAt " +
                        "from schedule where id=? and user_id=? and deleted_at is null for update",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("status", rs.getString("status"));
                    row.put("progressPercent", rs.getBigDecimal("progressPercent"));
                    row.put("progressTrackingEnabled", rs.getBoolean("progressTrackingEnabled"));
                    java.sql.Date progressCompleted = rs.getDate("progressCompletedDate");
                    row.put("progressCompletedDate", progressCompleted == null ? null : progressCompleted.toLocalDate());
                    row.put("completedAt", rs.getTimestamp("completedAt"));
                    row.put("startTime", rs.getTimestamp("startTime"));
                    row.put("createdAt", rs.getTimestamp("createdAt"));
                    return row;
                }, scheduleId, userId);
        if (rows.isEmpty()) throw new BusinessException(404, "schedule not found");
        return rows.get(0);
    }

    /**
     * 按每日记录同步进度任务的完成状态与完成日期（P02）。
     * 返回本次「待处理 -> 完成」使用的进度日期；状态未发生完成转换时返回 null。
     * 取消状态不会被自动改成完成，必须先恢复为待处理；累计不足 100% 时重新打开任务并保留每日历史。
     */
    private LocalDate syncProgressCompletion(long userId, long scheduleId, String status) {
        LocalDate firstComplete = firstCompleteProgressDate(userId, scheduleId);
        if (firstComplete == null) {
            if ("completed".equals(status)) {
                jdbc.update("update schedule set status='pending', completed_at=null, progress_completed_date=null, completed_fatigue_level=null, completed_fatigue_weight=null where id=? and user_id=?",
                        scheduleId, userId);
                resumePausedReminders("schedule", scheduleId, userId);
            }
            return null;
        }
        if ("pending".equals(status)) {
            // 只有锁内确认累计进度达到 100% 才允许写入完成状态；只写完成日期，不写整项完成负荷快照。
            int updated = jdbc.update("update schedule set status='completed', completed_at=utc_timestamp(), progress_completed_date=?, completed_fatigue_level=null, completed_fatigue_weight=null where id=? and user_id=? and status='pending' and progress_percent>=?",
                    java.sql.Date.valueOf(firstComplete), scheduleId, userId, PROGRESS_COMPLETE);
            if (updated == 0) return null;
            pausePendingReminders("schedule", scheduleId, userId);
            return firstComplete;
        }
        if ("completed".equals(status)) {
            // 历史修正可能改变首次达到 100% 的日期：同步日期但不改变状态。
            jdbc.update("update schedule set progress_completed_date=? where id=? and user_id=?",
                    java.sql.Date.valueOf(firstComplete), scheduleId, userId);
        }
        return null;
    }

    /** 首次达到 100% 的进度日期：每日记录中累计首次 >= 100% 的那一天。 */
    private LocalDate firstCompleteProgressDate(long userId, long scheduleId) {
        List<LocalDate> rows = jdbc.query("select progress_date from schedule_progress_daily where schedule_id=? and user_id=? and cumulative_progress>=? order by progress_date",
                (rs, i) -> rs.getDate(1).toLocalDate(), scheduleId, userId, PROGRESS_COMPLETE);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 提交前校验：进度与每日增量一致、完成状态必须为 100%、进度任务不得带整项完成快照。 */
    private void assertProgressConsistency(long userId, long scheduleId) {
        Map<String, Object> row = requireSchedule(scheduleId, userId);
        if (!Boolean.TRUE.equals(row.get("progressTrackingEnabled"))) return;
        BigDecimal percent = decimalValue(row.get("progressPercent"), BigDecimal.ZERO);
        BigDecimal sum = jdbc.queryForObject("select coalesce(sum(progress_delta),0) from schedule_progress_daily where schedule_id=? and user_id=?",
                BigDecimal.class, scheduleId, userId);
        if (sum == null) sum = BigDecimal.ZERO;
        if (sum.compareTo(percent) != 0) {
            log.error("daily progress inconsistent: schedule={} user={} percent={} sum={}", scheduleId, userId, percent, sum);
            throw new IllegalStateException("daily progress is inconsistent with its daily records");
        }
        if ("completed".equals(String.valueOf(row.get("status"))) && percent.compareTo(PROGRESS_COMPLETE) != 0) {
            log.error("daily progress completed below 100%: schedule={} user={} percent={}", scheduleId, userId, percent);
            throw new IllegalStateException("completed daily progress schedule must be at 100%");
        }
        if (row.get("completedFatigueLevel") != null || row.get("completedFatigueWeight") != null) {
            log.error("daily progress schedule carries a full-task snapshot: schedule={} user={}", scheduleId, userId);
            throw new IllegalStateException("daily progress schedule must not store a full-task completion snapshot");
        }
    }

    @Transactional
    public Map<String, Object> correctScheduleProgress(long scheduleId, long userId, String dateText, Map<String, Object> req) {
        Map<String, Object> locked = lockProgressSchedule(scheduleId, userId);
        requireProgressTracking(locked);
        String status = String.valueOf(locked.get("status"));
        LocalDate target = parseFilterDate(dateText, "progressDate");
        ZoneId zone = userZone(userId);
        LocalDate today = LocalDate.now(zone);
        if (target.isAfter(today)) throw new BusinessException(400, "progressDate cannot be in the future");
        // P08：补录日期不得早于任务有效起始日期，并受现有疲劳保留期限制。
        LocalDate minDate = progressBackfillMinDate(locked, zone, today);
        if (target.isBefore(minDate)) {
            throw new BusinessException(400, "progressDate is earlier than the schedule start date or the retention window");
        }
        BigDecimal delta = requiredDecimal(req, "progressDelta");
        if (delta.signum() < 0) throw new BusinessException(400, "progressDelta cannot be negative");
        validateProgressPercent(delta, "progressDelta");
        boolean trackingOn = fatigueService.trackingEnabledFor(userId);
        Integer level = null;
        BigDecimal weight = null;
        // 追踪关闭时只保存进度，不写疲劳等级、权重快照与负荷。
        if (delta.signum() > 0 && trackingOn) {
            level = requiredScheduleLevel(req, "fatigueLevel");
            weight = fatigueService.currentWeight(userId, level);
        } else if (delta.signum() > 0 && req != null && req.get("fatigueLevel") != null) {
            throw new BusinessException(400, "fatigueLevel is not allowed when fatigue tracking is disabled");
        }

        List<Map<String, Object>> rows = progressRows(userId, scheduleId);
        boolean exists = rows.stream().anyMatch(row -> target.equals(row.get("progressDate")));
        if (!exists && delta.signum() == 0) throw new BusinessException(400, "no daily progress record for that date");
        List<Map<String, Object>> kept = new ArrayList<>();
        for (Map<String, Object> row : rows) if (!target.equals(row.get("progressDate"))) kept.add(row);
        BigDecimal targetLoad = BigDecimal.ZERO;
        if (delta.signum() > 0) {
            targetLoad = trackingOn ? progressLoad(delta, weight) : BigDecimal.ZERO;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("progressDate", target);
            row.put("progressDelta", delta);
            row.put("cumulativeProgress", target);
            row.put("fatigueLevel", level);
            row.put("fatigueWeightSnapshot", weight);
            row.put("completedLoad", targetLoad);
            kept.add(row);
            kept.sort(Comparator.comparing((Map<String, Object> entry) -> (LocalDate) entry.get("progressDate")));
        }
        BigDecimal running = BigDecimal.ZERO;
        for (Map<String, Object> row : kept) {
            running = running.add(decimalValue(row.get("progressDelta"), BigDecimal.ZERO));
            if (running.compareTo(PROGRESS_COMPLETE) > 0) {
                throw new BusinessException(400, "cumulative daily progress cannot exceed 100");
            }
            row.put("cumulativeProgress", running);
        }
        BigDecimal total = running;

        LocalDate previousCompletedOn = locked.get("progressCompletedDate") instanceof LocalDate stored
                ? stored
                : localDateOf(locked.get("completedAt"), zone);
        if (delta.signum() == 0) {
            jdbc.update("delete from schedule_progress_daily where schedule_id=? and user_id=? and progress_date=?",
                    scheduleId, userId, java.sql.Date.valueOf(target));
        } else {
            saveProgressDaily(userId, scheduleId, target, delta, runningFor(kept, target),
                    level, weight, targetLoad);
            // Keep the original order for retained progress, trim the newest slices first.
            correctProgressEvents(userId, scheduleId, target, delta, weight);
        }
        updateProgressCumulative(userId, scheduleId, kept);
        jdbc.update("update schedule set progress_percent=? where id=? and user_id=? and deleted_at is null", total, scheduleId, userId);
        LocalDate newCompletedOn = syncProgressCompletion(userId, scheduleId, status);
        assertProgressConsistency(userId, scheduleId);

        LinkedHashSet<LocalDate> touched = new LinkedHashSet<>();
        for (Map<String, Object> row : kept) touched.add((LocalDate) row.get("progressDate"));
        touched.add(target);
        if (previousCompletedOn != null) touched.add(previousCompletedOn);
        if (newCompletedOn != null) touched.add(newCompletedOn);
        fatigueService.recalculateDates(userId, List.copyOf(touched), true);
        return scheduleProgress(scheduleId, userId);
    }

    /** 补录下限：任务有效起始日期（无开始日期时取创建日期）与疲劳保留期取较晚者。 */
    private LocalDate progressBackfillMinDate(Map<String, Object> schedule, ZoneId zone, LocalDate today) {
        LocalDate start = localDateOf(schedule.get("startTime"), zone);
        if (start == null) start = localDateOf(schedule.get("createdAt"), zone);
        if (start == null) start = today;
        LocalDate retention = today.minusDays(Math.max(30, fatigueService.retentionDays()));
        return start.isAfter(retention) ? start : retention;
    }

    /** 兼容两种来源：锁定查询返回 Timestamp，展示查询返回 ISO 字符串。 */
    private static LocalDate localDateOf(Object value, ZoneId zone) {
        if (value instanceof Timestamp timestamp) return timestamp.toInstant().atZone(zone).toLocalDate();
        if (value instanceof java.sql.Date date) return date.toLocalDate();
        Instant instant = instantValue(value);
        return instant == null ? null : instant.atZone(zone).toLocalDate();
    }

    private BigDecimal runningFor(List<Map<String, Object>> rows, LocalDate date) {
        for (Map<String, Object> row : rows) {
            if (date.equals(row.get("progressDate"))) return decimalValue(row.get("cumulativeProgress"), BigDecimal.ZERO);
        }
        return BigDecimal.ZERO;
    }

    private void correctProgressEvents(long userId, long scheduleId, LocalDate day, BigDecimal delta, BigDecimal weight) {
        var daily = jdbc.queryForMap("select id from schedule_progress_daily where schedule_id=? and user_id=? and progress_date=?",
                scheduleId, userId, day);
        Object id = daily.get("id");
        BigDecimal remaining = delta;
        BigDecimal value = weight == null ? BigDecimal.ZERO : weight;
        for (var row : jdbc.queryForList("select id,delta from fatigue_progress_event where daily_id=? order by occurred_ms,id", id)) {
            BigDecimal keep = remaining.min((BigDecimal) row.get("delta"));
            if (keep.signum() == 0) jdbc.update("delete from fatigue_progress_event where id=?", row.get("id"));
            else jdbc.update("update fatigue_progress_event set delta=?,weight=? where id=?", keep, value, row.get("id"));
            remaining = remaining.subtract(keep);
        }
        if (remaining.signum() > 0) {
            jdbc.update("insert into fatigue_progress_event(daily_id,occurred_ms,delta,weight) values(?,?,?,?)",
                    id, fatigueService.progressEventTime(userId, day), remaining, value);
        }
    }

    private void updateProgressCumulative(long userId, long scheduleId, List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            jdbc.update("update schedule_progress_daily set cumulative_progress=?, updated_at=utc_timestamp() where schedule_id=? and user_id=? and progress_date=?",
                    decimalValue(row.get("cumulativeProgress"), BigDecimal.ZERO), scheduleId, userId,
                    java.sql.Date.valueOf((LocalDate) row.get("progressDate")));
        }
    }

    private static BigDecimal progressLoad(BigDecimal delta, BigDecimal weight) {
        if (delta == null || weight == null || delta.signum() <= 0) return BigDecimal.ZERO;
        return delta.divide(PROGRESS_COMPLETE, 6, RoundingMode.HALF_UP).multiply(weight).setScale(3, RoundingMode.HALF_UP);
    }

    private void saveProgressDaily(long userId, long scheduleId, LocalDate date, BigDecimal dayDelta,
                                   BigDecimal cumulative, Integer level, BigDecimal weight, BigDecimal load) {
        if (updateProgressDaily(userId, scheduleId, date, dayDelta, cumulative, level, weight, load) > 0) return;
        try {
            insertProgressDaily(userId, scheduleId, date, dayDelta, cumulative, level, weight, load);
        } catch (DataIntegrityViolationException concurrentInsert) {
            updateProgressDaily(userId, scheduleId, date, dayDelta, cumulative, level, weight, load);
        }
    }

    private int updateProgressDaily(long userId, long scheduleId, LocalDate date, BigDecimal dayDelta,
                                    BigDecimal cumulative, Integer level, BigDecimal weight, BigDecimal load) {
        java.sql.Date sqlDate = java.sql.Date.valueOf(date);
        if (level == null) {
            return jdbc.update("update schedule_progress_daily set progress_delta=?, cumulative_progress=?, fatigue_level=null, fatigue_weight_snapshot=null, completed_load=?, updated_at=utc_timestamp() where schedule_id=? and user_id=? and progress_date=?",
                    dayDelta, cumulative, load, scheduleId, userId, sqlDate);
        }
        return jdbc.update("update schedule_progress_daily set progress_delta=?, cumulative_progress=?, fatigue_level=?, fatigue_weight_snapshot=?, completed_load=?, updated_at=utc_timestamp() where schedule_id=? and user_id=? and progress_date=?",
                dayDelta, cumulative, level, weight, load, scheduleId, userId, sqlDate);
    }

    private void insertProgressDaily(long userId, long scheduleId, LocalDate date, BigDecimal dayDelta,
                                     BigDecimal cumulative, Integer level, BigDecimal weight, BigDecimal load) {
        java.sql.Date sqlDate = java.sql.Date.valueOf(date);
        if (level == null) {
            jdbc.update("insert into schedule_progress_daily (schedule_id,user_id,progress_date,progress_delta,cumulative_progress,fatigue_level,fatigue_weight_snapshot,completed_load) values (?,?,?,?,?,null,null,?)",
                    scheduleId, userId, sqlDate, dayDelta, cumulative, load);
            return;
        }
        jdbc.update("insert into schedule_progress_daily (schedule_id,user_id,progress_date,progress_delta,cumulative_progress,fatigue_level,fatigue_weight_snapshot,completed_load) values (?,?,?,?,?,?,?,?)",
                scheduleId, userId, sqlDate, dayDelta, cumulative, level, weight, load);
    }

    private BigDecimal existingProgressDeltaForUpdate(long userId, long scheduleId, LocalDate date) {
        List<BigDecimal> rows = jdbc.query("select progress_delta from schedule_progress_daily where schedule_id=? and user_id=? and progress_date=? for update",
                (rs, i) -> rs.getBigDecimal(1), scheduleId, userId, java.sql.Date.valueOf(date));
        return rows.isEmpty() || rows.get(0) == null ? BigDecimal.ZERO : rows.get(0);
    }

    private List<Map<String, Object>> progressRows(long userId, long scheduleId) {
        return jdbc.query("select id, progress_date progressDate, progress_delta progressDelta, cumulative_progress cumulativeProgress, fatigue_level fatigueLevel, fatigue_weight_snapshot fatigueWeightSnapshot, completed_load completedLoad from schedule_progress_daily where schedule_id=? and user_id=? order by progress_date",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("progressDate", rs.getDate("progressDate").toLocalDate());
                    row.put("progressDelta", rs.getBigDecimal("progressDelta"));
                    row.put("cumulativeProgress", rs.getBigDecimal("cumulativeProgress"));
                    row.put("fatigueLevel", rs.getObject("fatigueLevel"));
                    row.put("fatigueWeightSnapshot", rs.getBigDecimal("fatigueWeightSnapshot"));
                    row.put("completedLoad", rs.getBigDecimal("completedLoad"));
                    return row;
                }, scheduleId, userId);
    }

    private Map<String, Object> progressResponse(long userId, Map<String, Object> schedule) {
        long scheduleId = longValue(schedule.get("id"));
        List<Map<String, Object>> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> row : progressRows(userId, scheduleId)) {
            BigDecimal load = decimalValue(row.get("completedLoad"), BigDecimal.ZERO);
            total = total.add(load);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("progressDate", String.valueOf(row.get("progressDate")));
            item.put("progressDelta", progressScale(row.get("progressDelta")));
            item.put("cumulativeProgress", progressScale(row.get("cumulativeProgress")));
            item.put("fatigueLevel", row.get("fatigueLevel"));
            item.put("fatigueWeightSnapshot", row.get("fatigueWeightSnapshot"));
            item.put("completedLoad", progressScale(load));
            items.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scheduleId", scheduleId);
        result.put("progressTrackingEnabled", Boolean.TRUE.equals(schedule.get("progressTrackingEnabled")));
        result.put("progressPercent", progressScale(decimalValue(schedule.get("progressPercent"), BigDecimal.ZERO)));
        result.put("status", schedule.get("status"));
        result.put("completedAt", schedule.get("completedAt"));
        result.put("fatigueTrackingEnabled", fatigueService.trackingEnabledFor(userId));
        result.put("totalCompletedLoad", progressScale(total));
        result.put("items", items);
        // §6.1：补录与提交的前端契约。完成日期优先使用进度完成日期，避免把修正操作时间当成完成日。
        String status = String.valueOf(schedule.get("status"));
        ZoneId zone = userZone(userId);
        LocalDate today = LocalDate.now(zone);
        Object progressCompleted = schedule.get("progressCompletedDate");
        LocalDate resolvedCompleted = progressCompleted != null
                ? LocalDate.parse(String.valueOf(progressCompleted))
                : completedDate(schedule, zone);
        result.put("completedDate", resolvedCompleted == null ? null : resolvedCompleted.toString());
        result.put("canSubmitProgress", Boolean.TRUE.equals(schedule.get("progressTrackingEnabled")) && "pending".equals(status));
        result.put("canBackfill", Boolean.TRUE.equals(schedule.get("progressTrackingEnabled")));
        result.put("backfillMinDate", progressBackfillMinDate(schedule, zone, today).toString());
        result.put("backfillMaxDate", today.toString());
        result.put("retentionDays", Math.max(30, fatigueService.retentionDays()));
        return result;
    }

    private static BigDecimal progressScale(Object value) {
        return decimalValue(value, BigDecimal.ZERO).setScale(3, RoundingMode.HALF_UP);
    }

    private boolean hasProgressRecords(long userId, long scheduleId) {
        return count("select count(*) from schedule_progress_daily where schedule_id=? and user_id=?", scheduleId, userId) > 0;
    }

    private static void requireProgressTracking(Map<String, Object> schedule) {
        if (!Boolean.TRUE.equals(schedule.get("progressTrackingEnabled"))) {
            throw new BusinessException(400, "schedule does not enable daily progress");
        }
    }

    private static void validateProgressTracking(boolean enabled, String timeType, String seriesMarker) {
        if (!enabled) return;
        if (!List.of("deadline_task", "duration_task").contains(timeType)) {
            throw new BusinessException(400, "daily progress is only available for tasks");
        }
        if (seriesMarker != null) throw new BusinessException(400, "daily progress is not available for repeating schedules");
    }

    private static void validateProgressPercent(BigDecimal value, String field) {
        if (value == null || value.signum() < 0 || value.compareTo(PROGRESS_COMPLETE) > 0) {
            throw new BusinessException(400, field + " must be between 0 and 100");
        }
    }

    private static BigDecimal requiredDecimal(Map<String, Object> req, String field) {
        Object raw = req == null ? null : req.get(field);
        if (raw == null || String.valueOf(raw).isBlank()) throw new BusinessException(400, field + " is required");
        try {
            return new BigDecimal(String.valueOf(raw).trim());
        } catch (NumberFormatException ex) {
            throw new BusinessException(400, field + " must be a number");
        }
    }

    private static int requiredScheduleLevel(Map<String, Object> req, String field) {
        if (req == null || !req.containsKey(field) || req.get(field) == null) {
            throw new BusinessException(400, field + " is required when fatigue tracking is enabled");
        }
        return scheduleLevel(req, field, 3);
    }

    private static boolean booleanValue(Object raw) {
        if (raw == null) return false;
        if (raw instanceof Boolean value) return value;
        return Boolean.parseBoolean(String.valueOf(raw).trim());
    }

    @Transactional
    public Map<String, Object> sortTaskGroups(long userId, Map<String, Object> req) {
        createDefaultTaskGroups(userId);
        List<Long> ids = idList(req, "groupIds");
        validateCompleteIds(ids, jdbc.queryForList("select id from task_group where user_id=? and scope='personal' and deleted_at is null order by sort_order,id", Long.class, userId), "groupIds");
        for (int i = 0; i < ids.size(); i++) jdbc.update("update task_group set sort_order=? where id=? and user_id=? and scope='personal' and deleted_at is null", (i + 1) * 10, ids.get(i), userId);
        fatigueService.touchDataRevision(userId);
        return listTaskGroups(userId, "personal");
    }

    @Transactional
    public Map<String, Object> sortSchedules(long userId, Map<String, Object> req) {
        long groupId = requiredId(req, "groupId");
        requirePersonalTaskGroup(groupId, userId);
        List<Long> ids = idList(req, "scheduleIds");
        List<Long> all = jdbc.queryForList("select id from schedule where user_id=? and group_id=? and deleted_at is null order by sort_order,id", Long.class, userId, groupId);
        reorderSubset(all, ids, "scheduleIds");
        for (int i = 0; i < all.size(); i++) jdbc.update("update schedule set sort_order=? where id=? and user_id=? and group_id=? and deleted_at is null", (i + 1) * 10, all.get(i), userId, groupId);
        fatigueService.touchDataRevision(userId);
        return Map.of("groupId", groupId, "scheduleIds", all);
    }

    @Transactional
    public Map<String, Object> sortCompletedSchedules(long userId, Map<String, Object> req) {
        List<Long> ids = idList(req, "scheduleIds");
        List<Long> all = jdbc.queryForList("select id from schedule where user_id=? and status='completed' and deleted_at is null order by sort_order,id", Long.class, userId);
        reorderSubset(all, ids, "scheduleIds");
        for (int i = 0; i < all.size(); i++) {
            jdbc.update("update schedule set sort_order=? where id=? and user_id=? and status='completed' and deleted_at is null",
                    (i + 1) * 10, all.get(i), userId);
        }
        fatigueService.touchDataRevision(userId);
        return Map.of("scheduleIds", all);
    }

    @Transactional
    public Map<String, Object> moveScheduleGroup(long id, long userId, Map<String, Object> req) {
        requireSchedule(id, userId);
        long groupId = requiredId(req, "groupId");
        Map<String, Object> group = requirePersonalTaskGroup(groupId, userId);
        jdbc.update("update schedule set group_id=?, group_name=?, sort_order=? where id=? and user_id=? and deleted_at is null", groupId, group.get("name"), nextScheduleSortOrder(userId, groupId), id, userId);
        fatigueService.touchDataRevision(userId);
        return requireSchedule(id, userId);
    }

    // Recurring schedule methods

    @Transactional
    public Map<String, Object> editOccurrence(long id, long userId, Map<String, Object> req) {
        if (req != null && (req.containsKey("rrule") || req.containsKey("seriesId") || req.containsKey("excludedDates"))) {
            throw new BusinessException(400, "series fields cannot be changed on a single occurrence");
        }
        requireSchedule(id, userId);
        Map<String, Object> updated = updateSchedule(id, userId, req);
        // occurrence_date is the recurrence identity, not the current displayed
        // date. Keeping it stable allows two instances to be moved onto one day
        // and lets iCal emit a precise exception for this occurrence.
        return updated;
    }

    @Transactional
    public Map<String, Object> updateSeries(long userId, String seriesId, Map<String, Object> req) {
        Map<String, Object> seed = seedRow(seriesId, userId);
        ZoneId zone = userZone(userId);
        String title = req.containsKey("title") ? text(req, "title").trim() : String.valueOf(seed.get("title"));
        String description = req.containsKey("description") ? text(req, "description") : Objects.toString(seed.get("description"), "");
        String timeType = req.containsKey("timeType") ? text(req, "timeType") : String.valueOf(seed.get("timeType"));
        int urgencyLevel = req.containsKey("urgencyLevel") ? scheduleLevel(req, "urgencyLevel", 3) : intValue(seed.get("urgencyLevel"), 3);
        int fatigueLevel = req.containsKey("fatigueLevel") ? scheduleLevel(req, "fatigueLevel", 3) : intValue(seed.get("fatigueLevel"), 3);
        String rrule = req.containsKey("rrule") ? nullableText(req.get("rrule")) : nullableText(seed.get("rrule"));
        if (title.isBlank()) throw new BusinessException(400, "title is required");
        if (!List.of("point_event", "deadline_task", "duration_task").contains(timeType)) throw new BusinessException(400, "timeType is invalid");
        if (rrule != null) RruleExpander.validate(rrule);

        Timestamp startTime = req.containsKey("startTime") ? parseEditableTime(req.get("startTime"), "startTime") : (Timestamp) seed.get("startTime");
        Timestamp endTime = req.containsKey("endTime") ? parseEditableTime(req.get("endTime"), "endTime") : (Timestamp) seed.get("endTime");
        Timestamp deadlineTime = req.containsKey("deadlineTime") ? parseEditableTime(req.get("deadlineTime"), "deadlineTime") : (Timestamp) seed.get("deadlineTime");
        if ("point_event".equals(timeType)) { endTime = null; deadlineTime = null; }
        if ("deadline_task".equals(timeType)) { startTime = null; endTime = null; }
        if ("duration_task".equals(timeType)) deadlineTime = null;
        validateScheduleTimes(timeType, startTime, endTime, deadlineTime);

        Map<String, Object> group = req.containsKey("groupId") || req.containsKey("groupName") ? resolvePersonalTaskGroup(userId, req) : null;
        Object seedGroupId = seed.get("groupId");
        Long finalGroupId = group == null ? (seedGroupId instanceof Number n ? n.longValue() : null) : longValue(group.get("id"));
        String finalGroupName = group == null ? (String) seed.get("groupName") : String.valueOf(group.get("name"));
        int finalSortOrder = group == null ? intValue(seed.get("sortOrder"), 10) : nextScheduleSortOrder(userId, finalGroupId);

        Map<String, Object> template = new LinkedHashMap<>();
        template.put("title", title); template.put("description", description); template.put("groupId", finalGroupId);
        template.put("groupName", finalGroupName); template.put("timeType", timeType);
        template.put("startTime", startTime); template.put("endTime", endTime); template.put("deadlineTime", deadlineTime);
        template.put("urgencyLevel", urgencyLevel); template.put("fatigueLevel", fatigueLevel); template.put("rrule", rrule);

        List<LocalDate> previousExcludedDates = excludedDatesFor(seriesId);
        List<LocalDate> excludedDates = req.containsKey("excludedDates") ? excludedDateList(req) : previousExcludedDates;
        saveExcludedDates(seriesId, excludedDates);
        Set<LocalDate> excluded = new HashSet<>(excludedDates);

        LocalDate today = LocalDate.now(zone);
        long seedId = longValue(seed.get("id"));
        LocalDate seedDate = recurrenceSeedDate(seed, zone);

        // Turning a series into a normal schedule keeps retained history but removes
        // all series metadata and stale EXDATE rows. Pending future occurrences are
        // deleted; the anchor/finished rows remain as standalone schedules.
        if (rrule == null) {
            if (!"completed".equals(seed.get("status"))) {
                jdbc.update("update schedule set title=?, description=?, group_id=?, group_name=?, sort_order=?, time_type=?, start_time=?, end_time=?, deadline_time=?, urgency_level=?, fatigue_level=?, rrule=null where id=? and user_id=?",
                        title, description, finalGroupId, finalGroupName, finalSortOrder, timeType, startTime, endTime, deadlineTime,
                        urgencyLevel, fatigueLevel, seedId, userId);
            }
            if (req.containsKey("remindAt") || req.containsKey("remindAts")) {
                cancelRestorableReminders("schedule", seedId, userId);
                createScheduleReminders(userId, seedId, req);
                if (!"pending".equals(seed.get("status"))) pausePendingReminders("schedule", seedId, userId);
            }
            Set<LocalDate> affected = new LinkedHashSet<>();
            List<Map<String, Object>> rows = jdbc.query(
                    "select id,status,start_time startTime,end_time endTime,deadline_time deadlineTime,completed_at completedAt from schedule where series_id=? and user_id=? and deleted_at is null",
                    (rs, i) -> {
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("id", rs.getLong("id"));
                        row.put("status", rs.getString("status"));
                        row.put("startTime", rs.getTimestamp("startTime"));
                        row.put("endTime", rs.getTimestamp("endTime"));
                        row.put("deadlineTime", rs.getTimestamp("deadlineTime"));
                        row.put("completedAt", rs.getTimestamp("completedAt"));
                        return row;
                    }, seriesId, userId);
            for (Map<String, Object> row : rows) {
                long id = longValue(row.get("id"));
                LocalDate planned = plannedDateRaw(row, zone);
                if (planned != null) affected.add(planned);
                Timestamp completedAt = (Timestamp) row.get("completedAt");
                if (completedAt != null) affected.add(completedAt.toInstant().atZone(zone).toLocalDate());
                if (id != seedId && "pending".equals(row.get("status"))) {
                    detachAndRemoveOccurrence(id, userId);
                    cancelRestorableReminders("schedule", id, userId);
                } else {
                    jdbc.update("update schedule set series_id=null, rrule=null, occurrence_date=null where id=? and user_id=? and deleted_at is null", id, userId);
                }
            }
            jdbc.update("delete from schedule_series_exdate where series_id=?", seriesId);
            if (!affected.isEmpty()) fatigueService.recalculateDates(userId, List.copyOf(affected));
            else fatigueService.touchDataRevision(userId);
            return Map.of("seriesId", seriesId, "seedId", seedId, "recreated", 0);
        }

        if ("completed".equals(seed.get("status"))) {
            jdbc.update("update schedule set rrule=? where id=? and user_id=?", rrule, seedId, userId);
        } else {
            jdbc.update("update schedule set title=?, description=?, group_id=?, group_name=?, sort_order=?, time_type=?, start_time=?, end_time=?, deadline_time=?, urgency_level=?, fatigue_level=?, rrule=? where id=? and user_id=?",
                    title, description, finalGroupId, finalGroupName, finalSortOrder, timeType, startTime, endTime, deadlineTime, urgencyLevel, fatigueLevel, rrule, seedId, userId);
        }
        boolean reminderChanged = req.containsKey("remindAt") || req.containsKey("remindAts");
        if (reminderChanged) {
            // Keep the anchor's reminder pattern as the source for later months,
            // even when the anchor itself is already completed/cancelled.
            cancelRestorableReminders("schedule", seedId, userId);
            createScheduleReminders(userId, seedId, req);
            if (!"pending".equals(seed.get("status"))) pausePendingReminders("schedule", seedId, userId);
        }
        if (seedDate != null && !seedDate.isBefore(today) && !"completed".equals(seed.get("status"))) {
            if (excluded.contains(seedDate) && "pending".equals(seed.get("status"))) {
                jdbc.update("update schedule set status='cancelled' where id=? and user_id=?", seedId, userId);
                pausePendingReminders("schedule", seedId, userId);
            } else if (!excluded.contains(seedDate)
                    && previousExcludedDates.contains(seedDate)
                    && "cancelled".equals(seed.get("status"))) {
                jdbc.update("update schedule set status='pending' where id=? and user_id=?", seedId, userId);
                resumePausedReminders("schedule", seedId, userId);
            }
        }

        LocalDate targetEnd = YearMonth.now(zone).atEndOfMonth();
        java.sql.Date maxMaterializedDate = jdbc.queryForObject(
                "select max(occurrence_date) from schedule where series_id=? and user_id=? and deleted_at is null and occurrence_date>=?",
                java.sql.Date.class, seriesId, userId, java.sql.Date.valueOf(today));
        if (maxMaterializedDate != null && maxMaterializedDate.toLocalDate().isAfter(targetEnd)) {
            targetEnd = maxMaterializedDate.toLocalDate();
        }
        Set<LocalDate> target = new LinkedHashSet<>();
        if (rrule != null && seedDate != null) {
            for (LocalDate date : RruleExpander.expand(rrule, seedDate, today, targetEnd)) {
                if (!excluded.contains(date)) target.add(date);
            }
        }

        List<Map<String, Object>> futureRows = jdbc.query(
                "select id,occurrence_date occurrenceDate from schedule where series_id=? and user_id=? and deleted_at is null and status='pending' and occurrence_date>=? and occurrence_date<=? and id<>? order by occurrence_date,id",
                (rs, i) -> Map.of("id", rs.getLong("id"), "occurrenceDate", rs.getDate("occurrenceDate").toLocalDate()),
                seriesId, userId, java.sql.Date.valueOf(today), java.sql.Date.valueOf(targetEnd), seedId);

        Set<LocalDate> existing = new HashSet<>();
        Set<LocalDate> affected = new LinkedHashSet<>();
        for (Map<String, Object> row : futureRows) {
            long id = longValue(row.get("id"));
            LocalDate date = (LocalDate) row.get("occurrenceDate");
            existing.add(date);
            affected.add(date);
            if (target.contains(date)) {
                writeOccurrenceFields(id, userId, template, seedDate, date, zone);
                if (reminderChanged) refreshSeriesOccurrenceReminders(userId, seriesId, id, date, zone);
            } else {
                detachAndRemoveOccurrence(id, userId);
                cancelRestorableReminders("schedule", id, userId);
            }
        }
        for (LocalDate date : target) {
            if (existing.contains(date) || date.equals(seedDate)) continue;
            insertOccurrence(userId, template, seedDate, seriesId, date, zone);
            affected.add(date);
        }
        // The anchor can be completed or older than today, but changing a series
        // still changes its own planned-day summary. Include both old and new days.
        LocalDate seedBeforeDate = plannedDateRaw(seed, zone);
        if (seedBeforeDate != null) affected.add(seedBeforeDate);
        Map<String, Object> refreshedSeed = seedRowOrNull(seriesId, userId);
        LocalDate seedAfterDate = refreshedSeed == null ? null : plannedDateRaw(refreshedSeed, zone);
        if (seedAfterDate != null) affected.add(seedAfterDate);
        if (!affected.isEmpty()) fatigueService.recalculateDates(userId, List.copyOf(affected));
        return Map.of("seriesId", seriesId, "seedId", seedId, "recreated", target.size());
    }

    @Transactional
    public Map<String, Object> deleteSeries(long userId, String seriesId, Map<String, Object> req) {
        seedRow(seriesId, userId);
        ZoneId zone = userZone(userId);
        List<Long> pendingIds = jdbc.queryForList("select id from schedule where series_id=? and user_id=? and deleted_at is null and status='pending'", Long.class, seriesId, userId);
        Set<LocalDate> affected = new HashSet<>();
        for (long id : pendingIds) {
            LocalDate planned = plannedDate(requireSchedule(id, userId), zone);
            if (planned != null) affected.add(planned);
            detachAndRemoveOccurrence(id, userId);
            cancelRestorableReminders("schedule", id, userId);
        }
        jdbc.update("delete from schedule_attachment where user_id=? and series_id=?", userId, seriesId);
        // Detach kept (completed / cancelled) instances so the series no longer re-materializes.
        jdbc.update("update schedule set series_id=null, rrule=null, occurrence_date=null where series_id=? and user_id=? and deleted_at is null", seriesId, userId);
        jdbc.update("delete from schedule_series_exdate where series_id=?", seriesId);
        fatigueService.recalculateDates(userId, List.copyOf(affected));
        return Map.of("seriesId", seriesId, "deleted", pendingIds.size());
    }

    @Transactional
    public Map<String, Object> materializeRepeat(long userId, Map<String, Object> req) {
        ZoneId zone = userZone(userId);
        LocalDate from = YearMonth.now(zone).atDay(1);
        LocalDate to = YearMonth.now(zone).atEndOfMonth();
        Object raw = req == null ? null : req.get("seriesId");
        if (raw != null && !String.valueOf(raw).isBlank()) {
            String seriesId = String.valueOf(raw);
            int created = materializeRange(userId, seriesId, from, to, zone);
            return Map.of("seriesId", seriesId, "created", created);
        }
        int total = 0;
        List<String> seriesIds = jdbc.queryForList("select distinct series_id from schedule where user_id=? and series_id is not null and rrule is not null and deleted_at is null", String.class, userId);
        for (String seriesId : seriesIds) total += materializeRange(userId, seriesId, from, to, zone);
        return Map.of("created", total);
    }

    private void ensureCurrentMonthMaterialized(long userId) {
        ZoneId zone = userZone(userId);
        materializeAllSeries(userId, YearMonth.now(zone).atDay(1), YearMonth.now(zone).atEndOfMonth(), zone);
    }

    public void materializeForRange(long userId, LocalDate from, LocalDate to) {
        ZoneId zone = userZone(userId);
        ensureMonthsMaterialized(userId, from, to, zone);
    }

    private void ensureMonthsMaterialized(long userId, LocalDate from, LocalDate to, ZoneId zone) {
        YearMonth current = YearMonth.now(zone);
        YearMonth guardMin = current.minusMonths(12);
        YearMonth guardMax = current.plusMonths(24);
        Set<YearMonth> months = new TreeSet<>();
        months.add(current);
        if (from != null || to != null) {
            YearMonth start = from != null ? YearMonth.from(from) : current;
            YearMonth end = to != null ? YearMonth.from(to) : current;
            if (start.isAfter(end)) { YearMonth tmp = start; start = end; end = tmp; }
            for (YearMonth m = start; !m.isAfter(end); m = m.plusMonths(1)) {
                if (!m.isBefore(guardMin) && !m.isAfter(guardMax)) months.add(m);
            }
        }
        for (YearMonth m : months) materializeAllSeries(userId, m.atDay(1), m.atEndOfMonth(), zone);
    }

    private void ensureRangeMaterialized(long userId, Instant startInclusive, Instant endExclusive, ZoneId zone) {
        if (startInclusive == null || endExclusive == null) {
            ensureCurrentMonthMaterialized(userId);
            return;
        }
        LocalDate start = startInclusive.atZone(zone).toLocalDate();
        LocalDate end = endExclusive.minusNanos(1).atZone(zone).toLocalDate();
        ensureMonthsMaterialized(userId, start, end, zone);
    }

    private void materializeCalendarMonth(long userId, int year, int month) {
        ZoneId zone = userZone(userId);
        YearMonth yearMonth = YearMonth.of(year, month);
        materializeAllSeries(userId, yearMonth.atDay(1), yearMonth.atEndOfMonth(), zone);
    }

    private void materializeAllSeries(long userId, LocalDate from, LocalDate to, ZoneId zone) {
        List<String> seriesIds = jdbc.queryForList("select distinct series_id from schedule where user_id=? and series_id is not null and rrule is not null and deleted_at is null", String.class, userId);
        for (String seriesId : seriesIds) materializeRange(userId, seriesId, from, to, zone);
    }

    private int materializeRange(long userId, String seriesId, LocalDate from, LocalDate toInclusive, ZoneId zone) {
        Map<String, Object> seed = seedRowOrNull(seriesId, userId);
        if (seed == null || blank(nullableText(seed.get("rrule")))) return 0;
        String rrule = (String) seed.get("rrule");
        LocalDate seedDate = recurrenceSeedDate(seed, zone);
        if (seedDate == null) return 0;
        long seedId = longValue(seed.get("id"));
        // Never use the anchor row as the pending template when another occurrence
        // exists. A one-off edit to the earliest occurrence must not rewrite all
        // future instances on the next monthly materialization.
        Map<String, Object> template = pendingTemplateOrNull(seriesId, userId, seedId);
        if (template == null) template = seed;
        LocalDate templateDate = recurrenceSeedDate(template, zone);
        if (templateDate == null) return 0;
        Set<LocalDate> excluded = new HashSet<>(excludedDatesFor(seriesId));
        Set<LocalDate> existing = existingOccurrenceDates(seriesId, userId);
        List<LocalDate> candidates = RruleExpander.expand(rrule, seedDate, from, toInclusive);
        List<LocalDate> newDates = new ArrayList<>();
        for (LocalDate date : candidates) {
            if (excluded.contains(date) || existing.contains(date)) continue;
            newDates.add(date);
        }
        for (LocalDate date : newDates) insertOccurrence(userId, template, templateDate, seriesId, date, zone);
        if (!newDates.isEmpty()) fatigueService.recalculateDates(userId, newDates);
        return newDates.size();
    }

    private long insertOccurrence(long userId, Map<String, Object> seed, LocalDate date, ZoneId zone) {
        LocalDate templateDate = recurrenceSeedDate(seed, zone);
        return insertOccurrence(userId, seed, templateDate, (String) seed.get("seriesId"), date, zone);
    }

    private long insertOccurrence(long userId, Map<String, Object> seed, LocalDate templateDate, String seriesId, LocalDate date, ZoneId zone) {
        if (templateDate == null || date == null || seriesId == null) return 0L;
        long dayDelta = ChronoUnit.DAYS.between(templateDate, date);
        Timestamp start = shiftDays((Timestamp) seed.get("startTime"), dayDelta, zone);
        Timestamp end = shiftDays((Timestamp) seed.get("endTime"), dayDelta, zone);
        Timestamp deadline = shiftDays((Timestamp) seed.get("deadlineTime"), dayDelta, zone);
        long occurrenceId;
        try {
            jdbc.update("insert into schedule (user_id,title,description,group_id,group_name,sort_order,time_type,start_time,end_time,deadline_time,status,urgency_level,fatigue_level,rrule,series_id,occurrence_date) values (?,?,?,?,?,?,?,?,?,?, 'pending',?,?,?,?,?)",
                    userId, seed.get("title"), seed.get("description"), seed.get("groupId"), seed.get("groupName"),
                    intValue(seed.get("sortOrder"), 10), seed.get("timeType"), start, end, deadline,
                    intValue(seed.get("urgencyLevel"), 3), intValue(seed.get("fatigueLevel"), 3), seed.get("rrule"),
                    seriesId, java.sql.Date.valueOf(date));
            occurrenceId = jdbc.queryForObject("select id from schedule where user_id=? and series_id=? and occurrence_date=? and deleted_at is null",
                    Long.class, userId, seriesId, java.sql.Date.valueOf(date));
        } catch (DataIntegrityViolationException ignored) {
            // Idempotent monthly injection: duplicate (series_id, occurrence_date)
            // returns the existing row so reminder propagation can still be repaired.
            List<Long> ids = jdbc.queryForList("select id from schedule where user_id=? and series_id=? and occurrence_date=? and deleted_at is null",
                    Long.class, userId, seriesId, java.sql.Date.valueOf(date));
            occurrenceId = ids.isEmpty() ? 0L : ids.get(0);
        }
        if (occurrenceId > 0L) copySeriesReminders(userId, seriesId, seed, templateDate, occurrenceId, date, zone);
        return occurrenceId;
    }

    private void writeOccurrenceFields(long id, long userId, Map<String, Object> template, LocalDate seedDate, LocalDate date, ZoneId zone) {
        long dayDelta = ChronoUnit.DAYS.between(seedDate, date);
        Timestamp start = shiftDays((Timestamp) template.get("startTime"), dayDelta, zone);
        Timestamp end = shiftDays((Timestamp) template.get("endTime"), dayDelta, zone);
        Timestamp deadline = shiftDays((Timestamp) template.get("deadlineTime"), dayDelta, zone);
        jdbc.update("update schedule set title=?, description=?, group_id=?, group_name=?, time_type=?, start_time=?, end_time=?, deadline_time=?, urgency_level=?, fatigue_level=?, rrule=?, occurrence_date=? where id=? and user_id=?",
                template.get("title"), template.get("description"), template.get("groupId"), template.get("groupName"),
                template.get("timeType"), start, end, deadline,
                intValue(template.get("urgencyLevel"), 3), intValue(template.get("fatigueLevel"), 3), template.get("rrule"),
                java.sql.Date.valueOf(date), id, userId);
    }

    private void removeExecution(long id, long userId) {
        jdbc.update("delete from execution_sheet where target_kind='schedule' and target_id=? and user_id=?", id, userId);
        jdbc.update("delete from execution_round where target_kind='schedule' and target_id=? and user_id=?", id, userId);
    }

    private void detachAndRemoveOccurrence(long id, long userId) {
        // Clear the recurrence identity together with the tombstone. This releases
        // the unique (series_id, occurrence_date) slot so an EXDATE reversal can
        // materialize the occurrence again.
        removeExecution(id, userId);
        jdbc.update("update schedule set deleted_at=utc_timestamp(), deleted_by=?, series_id=null, rrule=null, occurrence_date=null where id=? and user_id=?", userId, id, userId);
    }

    private static LocalDate[] currentMonthRange(ZoneId zone) {
        YearMonth yearMonth = YearMonth.now(zone);
        return new LocalDate[]{yearMonth.atDay(1), yearMonth.atEndOfMonth()};
    }

    private static Timestamp shiftDays(Timestamp timestamp, long dayDelta, ZoneId zone) {
        if (timestamp == null) return null;
        return Timestamp.from(timestamp.toInstant().atZone(zone).toLocalDateTime().plusDays(dayDelta).atZone(zone).toInstant());
    }

    /**
     * Resolve the recurrence baseline without introducing a second series table.
     * A moved anchor keeps its original slot in EXDATE, while an excluded DTSTART
     * has a null occurrence_date and can be recovered from its wall-clock time.
     */
    private LocalDate recurrenceSeedDate(Map<String, Object> seed, ZoneId zone) {
        LocalDate occurrence = occurrenceDateOf(seed);
        LocalDate planned = plannedDateRaw(seed, zone);
        String seriesId = nullableText(seed.get("seriesId"));
        if (seriesId == null) return occurrence != null ? occurrence : planned;
        return occurrence == null ? planned : occurrence;
    }

    private static LocalDate plannedDateRaw(Map<String, Object> item, ZoneId zone) {
        if (item == null) return null;
        String timeType = String.valueOf(item.getOrDefault("timeType", ""));
        Timestamp timestamp = switch (timeType) {
            case "deadline_task" -> (Timestamp) item.get("deadlineTime");
            case "duration_task", "point_event" -> (Timestamp) item.get("startTime");
            default -> null;
        };
        if (timestamp == null) timestamp = (Timestamp) item.get("deadlineTime");
        if (timestamp == null) timestamp = (Timestamp) item.get("endTime");
        if (timestamp == null) timestamp = (Timestamp) item.get("startTime");
        return timestamp == null ? null : timestamp.toInstant().atZone(zone).toLocalDate();
    }

    /** Copy the series-level reminder pattern to a newly materialized occurrence. */
    private void copySeriesReminders(long userId, String seriesId, Map<String, Object> template,
                                     LocalDate templateDate, long occurrenceId,
                                     LocalDate occurrenceDate, ZoneId zone) {
        if (occurrenceId <= 0L || occurrenceDate == null) return;
        Map<String, Object> source = template;
        Object sourceIdValue = source == null ? null : source.get("id");
        if (!(sourceIdValue instanceof Number)) {
            source = seedRowOrNull(seriesId, userId);
            templateDate = source == null ? null : recurrenceSeedDate(source, zone);
        }
        if (source == null || templateDate == null) return;
        long sourceId = longValue(source.get("id"));
        if (sourceId == occurrenceId) return;
        long dayDelta = ChronoUnit.DAYS.between(templateDate, occurrenceDate);
        List<Map<String, Object>> reminders = jdbc.query(
                "select remind_at remindAt,status from reminder where user_id=? and target_type='schedule' and target_id=? and status in ('pending','paused') order by remind_at,id",
                (rs, i) -> Map.of("remindAt", rs.getTimestamp("remindAt"), "status", rs.getString("status")),
                userId, sourceId);
        for (Map<String, Object> reminder : reminders) {
            Timestamp sourceTime = (Timestamp) reminder.get("remindAt");
            if (sourceTime == null) continue;
            Timestamp shifted = shiftDays(sourceTime, dayDelta, zone);
            Integer duplicate = jdbc.queryForObject(
                    "select count(*) from reminder where user_id=? and target_type='schedule' and target_id=? and remind_at=? and status in ('pending','paused')",
                    Integer.class, userId, occurrenceId, shifted);
            if (duplicate != null && duplicate > 0) continue;
            jdbc.update("insert into reminder (user_id,target_type,target_id,remind_at,status) values (?,?,?,?,?)",
                    userId, "schedule", occurrenceId, shifted, "pending");
        }
    }

    private void refreshSeriesOccurrenceReminders(long userId, String seriesId, long occurrenceId,
                                                  LocalDate occurrenceDate, ZoneId zone) {
        cancelRestorableReminders("schedule", occurrenceId, userId);
        copySeriesReminders(userId, seriesId, null, null, occurrenceId, occurrenceDate, zone);
    }

    private Map<String, Object> seedRow(String seriesId, long userId) {
        Map<String, Object> seed = seedRowOrNull(seriesId, userId);
        if (seed == null) throw new BusinessException(404, "series not found");
        return seed;
    }

    private Map<String, Object> seedRowOrNull(String seriesId, long userId) {
        return scheduleTemplateRow(seriesId, userId, null);
    }

    private Map<String, Object> pendingTemplateOrNull(String seriesId, long userId, long seedId) {
        return scheduleTemplateRow(seriesId, userId, "pending", seedId);
    }

    private Map<String, Object> scheduleTemplateRow(String seriesId, long userId, String status) {
        return scheduleTemplateRow(seriesId, userId, status, null);
    }

    private Map<String, Object> scheduleTemplateRow(String seriesId, long userId, String status, Long excludeId) {
        StringBuilder sql = new StringBuilder(
                "select id,user_id userId,title,description,group_id groupId,group_name groupName,sort_order sortOrder,time_type timeType,start_time startTime,end_time endTime,deadline_time deadlineTime,status,urgency_level urgencyLevel,fatigue_level fatigueLevel,rrule,series_id seriesId,occurrence_date occurrenceDate from schedule where series_id=? and user_id=? and deleted_at is null");
        List<Object> args = new ArrayList<>(List.of(seriesId, userId));
        if (status != null) {
            sql.append(" and status=?");
            args.add(status);
        }
        if (excludeId != null) {
            sql.append(" and id<>?");
            args.add(excludeId);
        }
        // The first inserted row is the stable series anchor. Ordering the anchor
        // by occurrence_date would let a moved earliest instance silently change
        // the recurrence baseline. Pending template lookup explicitly excludes
        // this row and uses occurrence order below.
        if (excludeId == null && status == null) sql.append(" order by id asc limit 1");
        else sql.append(" order by case when occurrence_date is null then 0 else 1 end, occurrence_date asc, id asc limit 1");
        List<Map<String, Object>> rows = jdbc.query(sql.toString(),
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id")); m.put("userId", rs.getLong("userId"));
                    m.put("title", rs.getString("title")); m.put("description", rs.getString("description"));
                    m.put("groupId", rs.getObject("groupId")); m.put("groupName", rs.getString("groupName"));
                    m.put("sortOrder", rs.getInt("sortOrder")); m.put("timeType", rs.getString("timeType"));
                    m.put("startTime", rs.getTimestamp("startTime")); m.put("endTime", rs.getTimestamp("endTime"));
                    m.put("deadlineTime", rs.getTimestamp("deadlineTime")); m.put("status", rs.getString("status"));
                    m.put("urgencyLevel", rs.getInt("urgencyLevel")); m.put("fatigueLevel", rs.getInt("fatigueLevel"));
                    m.put("rrule", rs.getString("rrule")); m.put("seriesId", rs.getString("seriesId"));
                    java.sql.Date occurrence = rs.getDate("occurrenceDate");
                    m.put("occurrenceDate", occurrence == null ? null : occurrence.toLocalDate());
                    return m;
                }, args.toArray());
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Set<LocalDate> existingOccurrenceDates(String seriesId, long userId) {
        Set<LocalDate> dates = new HashSet<>();
        jdbc.query("select occurrence_date from schedule where series_id=? and user_id=? and deleted_at is null and occurrence_date is not null",
                rs -> { dates.add(rs.getDate(1).toLocalDate()); }, seriesId, userId);
        return dates;
    }

    private List<LocalDate> excludedDatesFor(String seriesId) {
        List<LocalDate> dates = new ArrayList<>();
        jdbc.query("select excluded_date from schedule_series_exdate where series_id=?", rs -> { dates.add(rs.getDate(1).toLocalDate()); }, seriesId);
        return dates;
    }

    private void saveExcludedDates(String seriesId, List<LocalDate> dates) {
        jdbc.update("delete from schedule_series_exdate where series_id=?", seriesId);
        for (LocalDate date : dates) {
            try {
                jdbc.update("insert into schedule_series_exdate (series_id, excluded_date) values (?,?)", seriesId, java.sql.Date.valueOf(date));
            } catch (DataIntegrityViolationException ignored) {
                // already excluded
            }
        }
    }

    private void insertExcludedDate(String seriesId, LocalDate date) {
        if (seriesId == null || date == null) return;
        try {
            jdbc.update("insert into schedule_series_exdate (series_id, excluded_date) values (?,?)",
                    seriesId, java.sql.Date.valueOf(date));
        } catch (DataIntegrityViolationException ignored) {
            // already excluded
        }
    }

    private List<LocalDate> excludedDateList(Map<String, Object> req) {
        Object raw = req == null ? null : req.get("excludedDates");
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list)) throw new BusinessException(400, "excludedDates is invalid");
        List<LocalDate> result = new ArrayList<>();
        for (Object value : list) {
            try {
                result.add(LocalDate.parse(String.valueOf(value)));
            } catch (DateTimeException ex) {
                throw new BusinessException(400, "excludedDates is invalid");
            }
        }
        return result;
    }

    // Task group methods

    public Map<String, Object> listTaskGroups(long userId, String scope) {
        if (!"personal".equals(scope)) throw new BusinessException(400, "scope is invalid");
        createDefaultTaskGroups(userId);
        List<Map<String, Object>> rows = jdbc.query("select id,user_id userId,team_id teamId,scope,name,sort_order sortOrder,is_default isDefault,created_at createdAt from task_group where user_id=? and scope='personal' and deleted_at is null order by sort_order asc, id asc", taskGroupMapper(), userId);
        return Map.of("list", rows, "total", rows.size());
    }

    @Transactional
    public Map<String, Object> createTaskGroup(long userId, Map<String, Object> req) {
        String scope = textOr(req, "scope", "personal");
        String name = text(req, "name").trim();
        if (!"personal".equals(scope)) throw new BusinessException(400, "scope is invalid");
        validateTaskGroupName(name);
        if (count("select count(*) from task_group where user_id=? and scope='personal' and name=? and deleted_at is null", userId, name) > 0) throw new BusinessException(409, "task group already exists");
        Integer nextSort = jdbc.queryForObject("select coalesce(max(sort_order),0) + 10 from task_group where user_id=? and scope='personal' and deleted_at is null", Integer.class, userId);
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("insert into task_group (user_id,scope,name,sort_order,is_default) values (?,'personal',?,?,false)", new String[]{"id"});
            ps.setLong(1, userId); ps.setString(2, name); ps.setInt(3, nextSort == null ? 10 : nextSort); return ps;
        }, keyHolder);
        fatigueService.touchDataRevision(userId);
        return requirePersonalTaskGroup(Objects.requireNonNull(keyHolder.getKey()).longValue(), userId);
    }

    @Transactional
    public Map<String, Object> updateTaskGroup(long id, long userId, Map<String, Object> req) {
        requirePersonalTaskGroup(id, userId);
        String name = text(req, "name").trim();
        validateTaskGroupName(name);
        if (count("select count(*) from task_group where user_id=? and scope='personal' and name=? and id<>? and deleted_at is null", userId, name, id) > 0) throw new BusinessException(409, "task group already exists");
        jdbc.update("update task_group set name=? where id=? and user_id=? and scope='personal' and deleted_at is null", name, id, userId);
        jdbc.update("update schedule set group_name=? where user_id=? and group_id=? and deleted_at is null", name, userId, id);
        fatigueService.touchDataRevision(userId);
        return requirePersonalTaskGroup(id, userId);
    }

    @Transactional
    public void deleteTaskGroup(long id, long userId, Map<String, Object> req) {
        requirePersonalTaskGroup(id, userId);
        List<Map<String, Object>> candidates = jdbc.query("select id,user_id userId,team_id teamId,scope,name,sort_order sortOrder,is_default isDefault,created_at createdAt from task_group where user_id=? and scope='personal' and id<>? and deleted_at is null order by sort_order,id", taskGroupMapper(), userId, id);
        if (candidates.isEmpty()) throw new BusinessException(400, "at least one task group is required");
        Map<String, Object> target;
        if (req != null && req.get("targetGroupId") != null && !String.valueOf(req.get("targetGroupId")).isBlank()) {
            target = requirePersonalTaskGroup(number(req.get("targetGroupId")), userId);
            if (longValue(target.get("id")) == id) throw new BusinessException(400, "targetGroupId must be another task group");
        } else target = candidates.get(0);
        List<Long> scheduleIds = jdbc.queryForList("select id from schedule where user_id=? and group_id=? and deleted_at is null order by sort_order,id", Long.class, userId, id);
        int sortOrder = nextScheduleSortOrder(userId, longValue(target.get("id")));
        for (Long scheduleId : scheduleIds) {
            jdbc.update("update schedule set group_id=?, group_name=?, sort_order=? where id=? and user_id=?", target.get("id"), target.get("name"), sortOrder, scheduleId, userId);
            sortOrder += 10;
        }
        jdbc.update("update task_group set deleted_at=utc_timestamp() where id=? and user_id=? and scope='personal' and deleted_at is null", id, userId);
        fatigueService.touchDataRevision(userId);
    }

    private RowMapper<Map<String, Object>> scheduleMapper() {
        return (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong("id")); m.put("userId", rs.getLong("userId")); m.put("title", rs.getString("title")); m.put("description", rs.getString("description"));
            m.put("groupId", rs.getObject("groupId")); m.put("groupName", rs.getString("groupName")); m.put("sortOrder", rs.getInt("sortOrder")); m.put("timeType", rs.getString("timeType"));
            m.put("startTime", iso(rs.getTimestamp("startTime"))); m.put("endTime", iso(rs.getTimestamp("endTime"))); m.put("deadlineTime", iso(rs.getTimestamp("deadlineTime")));
            int urgency = rs.getInt("urgencyLevel");
            int fatigue = rs.getInt("fatigueLevel");
            m.put("urgencyLevel", urgency); m.put("urgencyLabel", urgencyLabel(urgency));
            String recovery = rs.getString("recoveryType");
            m.put("recoveryType", recovery);
            m.put("fatigueLevel", fatigue); m.put("fatigueLabel", recovery == null ? fatigueLabel(fatigue) : Recovery.label(recovery)); m.put("fatigueWeight", recovery == null ? fatigueWeight(fatigue) : 0);
            m.put("completedAt", iso(rs.getTimestamp("completedAt"))); m.put("completedFatigueLevel", rs.getObject("completedFatigueLevel"));
            m.put("completedFatigueWeight", rs.getObject("completedFatigueWeight"));
            m.put("rrule", rs.getString("rrule")); m.put("seriesId", rs.getString("seriesId"));
            java.sql.Date occurrence = rs.getDate("occurrenceDate"); m.put("occurrenceDate", occurrence == null ? null : occurrence.toLocalDate().toString());
            m.put("progressTrackingEnabled", rs.getBoolean("progressTrackingEnabled")); m.put("progressPercent", rs.getBigDecimal("progressPercent"));
            java.sql.Date progressCompleted = rs.getDate("progressCompletedDate");
            m.put("progressCompletedDate", progressCompleted == null ? null : progressCompleted.toLocalDate().toString());
            // 阶段 3：预计投入时长与疲劳等级来源（user / duration_estimated / default）
            m.put("expectedMinutes", rs.getObject("expectedMinutes") == null ? null : rs.getInt("expectedMinutes"));
            m.put("fatigueLevelSource", rs.getString("fatigueLevelSource"));
            m.put("sourceType", rs.getString("sourceType"));
            m.put("sourceTeamTaskId", rs.getObject("sourceTeamTaskId"));
            m.put("followTeamTime", rs.getBoolean("followTeamTime"));
            m.put("status", rs.getString("status")); m.put("createdAt", iso(rs.getTimestamp("createdAt"))); return m;
        };
    }

    private static String scheduleSelect() {
        return "select id,recovery_type recoveryType,user_id userId,title,description,group_id groupId,group_name groupName,sort_order sortOrder,time_type timeType,start_time startTime,end_time endTime,deadline_time deadlineTime,status,urgency_level urgencyLevel,fatigue_level fatigueLevel,completed_at completedAt,completed_fatigue_level completedFatigueLevel,completed_fatigue_weight completedFatigueWeight,rrule,series_id seriesId,occurrence_date occurrenceDate,progress_tracking_enabled progressTrackingEnabled,progress_percent progressPercent,progress_completed_date progressCompletedDate,expected_minutes expectedMinutes,fatigue_level_source fatigueLevelSource,source_type sourceType,source_team_task_id sourceTeamTaskId,follow_team_time followTeamTime,created_at createdAt";
    }

    private Map<Long, Integer> personalGroupOrder(long userId) {
        Map<Long, Integer> order = new HashMap<>();
        jdbc.query("select id,sort_order from task_group where user_id=? and scope='personal' and deleted_at is null order by sort_order,id",
                (rs, i) -> {
                    order.put(rs.getLong("id"), rs.getInt("sort_order"));
                    return null;
                }, userId);
        return order;
    }

    private static boolean matchesDateRange(Map<String, Object> item, LocalDate from, LocalDate to, ZoneId zone) {
        Instant fromInstant = from == null ? null : from.atStartOfDay(zone).toInstant();
        Instant toExclusive = to == null ? null : to.plusDays(1).atStartOfDay(zone).toInstant();
        return overlapsRange(item, fromInstant, toExclusive);
    }

    private static Instant dateRangeStart(Map<String, Object> item) {
        return switch (String.valueOf(item.getOrDefault("timeType", ""))) {
            case "duration_task", "point_event" -> instantValue(item.get("startTime"));
            case "deadline_task" -> instantValue(item.get("deadlineTime"));
            default -> instantValue(item.get("createdAt"));
        };
    }

    private static Instant dateRangeEnd(Map<String, Object> item) {
        return switch (String.valueOf(item.getOrDefault("timeType", ""))) {
            case "duration_task" -> instantValue(item.get("endTime"));
            case "point_event" -> instantValue(item.get("startTime"));
            case "deadline_task" -> instantValue(item.get("deadlineTime"));
            default -> instantValue(item.get("createdAt"));
        };
    }

    private static void decorateViewRows(List<Map<String, Object>> rows, String viewMode, ZoneId zone) {
        for (Map<String, Object> item : rows) {
            String raw = sectionRaw(item, viewMode, zone);
            boolean overdue = isOverdueOrMissed(item);
            item.put("sectionKey", sectionKey(viewMode, raw));
            item.put("sectionLabel", sectionLabel(viewMode, raw));
            item.put("isOverdue", overdue);
            item.put("timeStatus", overdue ? ("point_event".equals(item.get("timeType")) ? "missed" : "overdue") : "");
            item.put("effectiveTime", iso(effectiveTime(item)));
        }
    }

    private static List<Map<String, Object>> sectionSummaries(List<Map<String, Object>> items, String viewMode, ZoneId zone, Map<Long, Integer> groupOrder) {
        Map<String, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        Map<String, Integer> ranks = new HashMap<>();
        for (Map<String, Object> item : items) {
            String raw = sectionRaw(item, viewMode, zone);
            grouped.computeIfAbsent(raw, ignored -> new ArrayList<>()).add(item);
            ranks.merge(raw, sectionRank(item, viewMode, zone, groupOrder), Math::min);
        }
        List<String> keys;
        if ("urgency".equals(viewMode) || "fatigue".equals(viewMode)) {
            keys = new ArrayList<>(LEVEL_SECTION_KEYS);
            if (grouped.containsKey("recovery")) keys.add("recovery");
        } else {
            keys = new ArrayList<>(grouped.keySet());
            keys.sort(Comparator.comparingInt((String key) -> ranks.getOrDefault(key, Integer.MAX_VALUE)).thenComparing(key -> key));
        }
        List<Map<String, Object>> summaries = new ArrayList<>();
        for (String raw : keys) {
            List<Map<String, Object>> section = grouped.getOrDefault(raw, List.of());
            BigDecimal plannedLoad = section.stream()
                    .filter(item -> "pending".equals(item.get("status")))
                    .map(item -> loadDecimal(item.get("fatigueWeight"), BigDecimal.valueOf(fatigueWeight(intValue(item.get("fatigueLevel"), 3)))))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal completedLoad = section.stream()
                    .filter(item -> "completed".equals(item.get("status")))
                    .map(ScheduleService::completedLoad)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            long pendingCount = section.stream().filter(item -> "pending".equals(item.get("status"))).count();
            long completedCount = section.stream().filter(item -> "completed".equals(item.get("status"))).count();
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("key", sectionKey(viewMode, raw));
            summary.put("label", sectionLabel(viewMode, raw));
            summary.put("total", section.size());
            summary.put("pendingCount", pendingCount);
            summary.put("completedCount", completedCount);
            summary.put("plannedLoad", plannedLoad);
            summary.put("completedLoad", completedLoad);
            summaries.add(summary);
        }
        return summaries;
    }

    /** P06：批量填充进度任务的每日负荷累计值，一次查询覆盖整个列表页。 */
    private void applyProgressCompletedLoads(long userId, List<Map<String, Object>> items) {
        List<Long> progressIds = new ArrayList<>();
        for (Map<String, Object> item : items) {
            if (!Boolean.TRUE.equals(item.get("progressTrackingEnabled"))) continue;
            item.put("progressCompletedLoad", BigDecimal.ZERO);
            progressIds.add(longValue(item.get("id")));
        }
        if (progressIds.isEmpty()) return;
        Map<String, Object> params = new HashMap<>();
        params.put("userId", userId);
        params.put("ids", progressIds);
        Map<Long, BigDecimal> loads = new HashMap<>();
        named.query("select schedule_id scheduleId, coalesce(sum(completed_load),0) completedLoad from schedule_progress_daily " +
                        "where user_id=:userId and schedule_id in (:ids) group by schedule_id",
                params,
                rs -> { loads.put(rs.getLong("scheduleId"), rs.getBigDecimal("completedLoad")); });
        for (Map<String, Object> item : items) {
            if (!Boolean.TRUE.equals(item.get("progressTrackingEnabled"))) continue;
            BigDecimal load = loads.get(longValue(item.get("id")));
            item.put("progressCompletedLoad", load == null ? BigDecimal.ZERO : load);
        }
    }

    private static BigDecimal completedLoad(Map<String, Object> item) {
        if (item.get("recoveryType") != null) return BigDecimal.ZERO;
        // P06：进度任务的完成负荷只取每日记录的累计值，不回退到计划疲劳权重。
        if (Boolean.TRUE.equals(item.get("progressTrackingEnabled"))) {
            return loadDecimal(item.get("progressCompletedLoad"), BigDecimal.ZERO);
        }
        Object snapshot = item.get("completedFatigueWeight");
        if (snapshot != null) return loadDecimal(snapshot, BigDecimal.ZERO);
        return loadDecimal(item.get("fatigueWeight"),
                BigDecimal.valueOf(fatigueWeight(intValue(item.get("completedFatigueLevel"), intValue(item.get("fatigueLevel"), 3)))));
    }

    private static BigDecimal loadDecimal(Object value, BigDecimal fallback) {
        return decimalValue(value, fallback).setScale(3, RoundingMode.HALF_UP);
    }

    private static String sectionKey(String viewMode, String raw) {
        return switch (viewMode) {
            case "urgency" -> "urgency:" + raw;
            case "fatigue" -> "fatigue:" + raw;
            case "group" -> COMPLETED_GROUP_SECTION.equals(raw) ? "group:completed" : "group:" + raw;
            default -> "time:" + raw;
        };
    }

    private static String sectionLabel(String viewMode, String raw) {
        if ("recovery".equals(raw) && ("urgency".equals(viewMode) || "fatigue".equals(viewMode))) return "恢复精力";
        if ("urgency".equals(viewMode)) return urgencyLabel(Integer.parseInt(raw));
        if ("fatigue".equals(viewMode)) return fatigueLabel(Integer.parseInt(raw));
        if ("group".equals(viewMode)) return COMPLETED_GROUP_SECTION.equals(raw) ? "已完成" : raw;
        return switch (raw) {
            case "overdue" -> "已逾期或已错过";
            case "today" -> "今天";
            case "tomorrow" -> "明天";
            case "this_week" -> "本周";
            case "future" -> "以后";
            case "unscheduled" -> "未安排时间";
            case "completed_today" -> "今天完成";
            case "completed_yesterday" -> "昨天完成";
            case "completed_recent" -> "最近 7 天完成";
            case "completed_earlier" -> "更早完成";
            default -> raw;
        };
    }

    private static String sectionRaw(Map<String, Object> item, String viewMode, ZoneId zone) {
        if (item.get("recoveryType") != null && ("urgency".equals(viewMode) || "fatigue".equals(viewMode))) return "recovery";
        return switch (viewMode) {
            case "urgency" -> String.valueOf(intValue(item.get("urgencyLevel"), 3));
            case "fatigue" -> String.valueOf(intValue(item.get("fatigueLevel"), 3));
            case "group" -> "completed".equals(item.get("status")) ? COMPLETED_GROUP_SECTION : groupName(item);
            default -> timeSection(item, zone);
        };
    }

    private static int sectionRank(Map<String, Object> item, String viewMode, ZoneId zone, Map<Long, Integer> groupOrder) {
        return switch (viewMode) {
            case "urgency" -> 6 - intValue(item.get("urgencyLevel"), 3);
            case "fatigue" -> 6 - intValue(item.get("fatigueLevel"), 3);
            case "group" -> groupSectionRank(item, groupOrder);
            default -> timeSectionRank(timeSection(item, zone));
        };
    }

    private static int groupOrderOf(Map<String, Object> item, Map<Long, Integer> groupOrder) {
        if ("completed".equals(item.get("status"))) return Integer.MAX_VALUE;
        Object rawId = item.get("groupId");
        if (rawId instanceof Number number && groupOrder.containsKey(number.longValue())) return groupOrder.get(number.longValue());
        return Integer.MAX_VALUE - 1;
    }

    private static int groupSectionRank(Map<String, Object> item, Map<Long, Integer> groupOrder) {
        return groupOrderOf(item, groupOrder);
    }

    private static int timeSectionRank(String section) {
        return switch (section) {
            case "overdue" -> 0;
            case "today" -> 1;
            case "tomorrow" -> 2;
            case "this_week" -> 3;
            case "future" -> 4;
            case "unscheduled" -> 5;
            case "completed_today" -> 6;
            case "completed_yesterday" -> 7;
            case "completed_recent" -> 8;
            case "completed_earlier" -> 9;
            default -> 10;
        };
    }

    private static String timeSection(Map<String, Object> item, ZoneId zone) {
        if ("completed".equals(item.get("status"))) return completedTimeSection(item, zone);
        Instant effective = effectiveTime(item);
        if (effective == null) return "unscheduled";
        if (isOverdueOrMissed(item)) return "overdue";
        LocalDate date = effective.atZone(zone).toLocalDate();
        LocalDate today = LocalDate.now(zone);
        if (date.equals(today) || ("pending".equals(item.get("status")) && "duration_task".equals(item.get("timeType"))
                && date.isBefore(today) && overlapsDay(item, today, zone))) return "today";
        if (date.equals(today.plusDays(1))) return "tomorrow";
        LocalDate weekEnd = today.plusDays(7L - today.getDayOfWeek().getValue());
        return !date.isAfter(weekEnd) ? "this_week" : "future";
    }

    private static String completedTimeSection(Map<String, Object> item, ZoneId zone) {
        LocalDate completedDate = completedDate(item, zone);
        if (completedDate == null) return "completed_earlier";
        long daysAgo = java.time.temporal.ChronoUnit.DAYS.between(completedDate, LocalDate.now(zone));
        if (daysAgo <= 0) return "completed_today";
        if (daysAgo == 1) return "completed_yesterday";
        if (daysAgo <= 7) return "completed_recent";
        return "completed_earlier";
    }

    private static boolean isOverdueOrMissed(Map<String, Object> item) {
        if (!"pending".equals(item.get("status"))) return false;
        Instant deadline = overdueTime(item);
        return deadline != null && deadline.isBefore(Instant.now());
    }

    private static Instant overdueTime(Map<String, Object> item) {
        return switch (String.valueOf(item.getOrDefault("timeType", ""))) {
            case "deadline_task" -> instantValue(item.get("deadlineTime"));
            case "duration_task" -> instantValue(item.get("endTime"));
            case "point_event" -> instantValue(item.get("startTime"));
            default -> effectiveTime(item);
        };
    }

    private static String groupName(Map<String, Object> item) {
        String name = String.valueOf(item.getOrDefault("groupName", "")).trim();
        return name.isBlank() ? "未分组" : name;
    }

    private static Instant effectiveTime(Map<String, Object> item) {
        String timeType = String.valueOf(item.getOrDefault("timeType", ""));
        return switch (timeType) {
            case "deadline_task" -> instantValue(item.get("deadlineTime"));
            case "duration_task", "point_event" -> instantValue(item.get("startTime"));
            default -> legacyTime(item);
        };
    }

    private static Instant legacyTime(Map<String, Object> item) {
        Instant deadline = instantValue(item.get("deadlineTime"));
        if (deadline != null) return deadline;
        Instant end = instantValue(item.get("endTime"));
        if (end != null) return end;
        Instant start = instantValue(item.get("startTime"));
        if (start != null) return start;
        return instantValue(item.get("createdAt"));
    }

    private static Instant createdTime(Map<String, Object> item) {
        return instantValue(item.get("createdAt"));
    }

    private static Instant completedTime(Map<String, Object> item) {
        return instantValue(item.get("completedAt"));
    }

    private static long scheduleId(Map<String, Object> item) {
        Object value = item.get("id");
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }

    private static String normalizeViewMode(String value) {
        String mode = blank(value) ? "time" : value;
        if (!List.of("time", "group", "urgency", "fatigue").contains(mode)) throw new BusinessException(400, "viewMode is invalid");
        return mode;
    }

    private static int scheduleLevel(Map<String, Object> req, String field, int fallback) {
        if (!req.containsKey(field)) return fallback;
        Object value = req.get(field);
        if (value == null) throw new BusinessException(400, field + " is invalid");
        if (!(value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)) throw new BusinessException(400, field + " is invalid");
        long parsed = ((Number) value).longValue();
        if (parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) throw new BusinessException(400, field + " is invalid");
        int level = (int) parsed;
        validateScheduleLevel(level, field);
        return level;
    }

    private static void validateScheduleLevel(Integer value, String field) {
        if (value == null || value < 1 || value > 5) throw new BusinessException(400, field + " is invalid");
    }

    private static int intValue(Object value, int fallback) { return value instanceof Number n ? n.intValue() : fallback; }

    private static int fatigueWeight(int level) {
        return switch (level) { case 1 -> 1; case 2 -> 2; case 3 -> 3; case 4 -> 5; case 5 -> 8; default -> 3; };
    }

    private static String urgencyLabel(int level) {
        return switch (level) { case 1 -> "不紧急"; case 2 -> "较低"; case 3 -> "普通"; case 4 -> "紧急"; case 5 -> "非常紧急"; default -> "普通"; };
    }

    private static String fatigueLabel(int level) {
        return switch (level) { case 1 -> "几乎不累"; case 2 -> "轻微消耗"; case 3 -> "一般"; case 4 -> "比较劳累"; case 5 -> "非常劳累"; default -> "一般"; };
    }

    private void recalculateScheduleDates(long userId, Map<String, Object> before, Map<String, Object> after) {
        ZoneId zone = userZone(userId);
        List<LocalDate> dates = new ArrayList<>();
        boolean progressLoadRemoved = false;
        if (before != null) {
            LocalDate planned = plannedDate(before, zone);
            if (planned != null) dates.add(planned);
            LocalDate completed = completedDate(before, zone);
            if (completed != null) dates.add(completed);
            List<LocalDate> progressDates = progressDates(userId, before);
            dates.addAll(progressDates);
            // 任务被删除时每日进度负荷随之退出汇总，需要重算并让相关日终调查样本失效。
            progressLoadRemoved = after == null && !progressDates.isEmpty();
        }
        if (after != null) {
            LocalDate planned = plannedDate(after, zone);
            if (planned != null) dates.add(planned);
            LocalDate completed = completedDate(after, zone);
            if (completed != null) dates.add(completed);
            dates.addAll(progressDates(userId, after));
        }
        if (dates.isEmpty()) fatigueService.touchDataRevision(userId);
        else fatigueService.recalculateDates(userId, dates, actualLoadChanged(before, after) || progressLoadRemoved);
    }

    private List<LocalDate> progressDates(long userId, Map<String, Object> item) {
        if (item == null || !Boolean.TRUE.equals(item.get("progressTrackingEnabled"))) return List.of();
        Object id = item.get("id");
        if (id == null) return List.of();
        return jdbc.query("select progress_date from schedule_progress_daily where schedule_id=? and user_id=?",
                (rs, i) -> rs.getDate(1).toLocalDate(), longValue(id), userId);
    }

    private void applyCurrentFatigueWeights(long userId, List<Map<String, Object>> rows) {
        Map<Integer, BigDecimal> cache = new HashMap<>();
        for (Map<String, Object> row : rows) {
            int level = intValue(row.get("fatigueLevel"), 3);
            row.put("fatigueWeight", row.get("recoveryType") != null ? BigDecimal.ZERO : cache.computeIfAbsent(level, value -> fatigueService.currentWeight(userId, value)));
        }
    }

    private static boolean actualLoadChanged(Map<String, Object> before, Map<String, Object> after) {
        boolean beforeCompleted = before != null && "completed".equals(before.get("status"));
        boolean afterCompleted = after != null && "completed".equals(after.get("status"));
        if ((before == null || before.get("recoveryType") != null) && (after == null || after.get("recoveryType") != null)) return false;
        if (beforeCompleted != afterCompleted) return true;
        if (!beforeCompleted) return false;
        return !Objects.equals(before.get("completedAt"), after.get("completedAt"))
                || !Objects.equals(before.get("completedFatigueLevel"), after.get("completedFatigueLevel"))
                || decimalValue(before.get("completedFatigueWeight"), BigDecimal.ZERO)
                .compareTo(decimalValue(after.get("completedFatigueWeight"), BigDecimal.ZERO)) != 0;
    }

    private static BigDecimal decimalValue(Object value, BigDecimal fallback) {
        if (value instanceof BigDecimal decimal) return decimal;
        if (value == null) return fallback;
        try { return new BigDecimal(String.valueOf(value)); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    private static LocalDate plannedDate(Map<String, Object> item, ZoneId zone) {
        Instant instant = effectiveTime(item);
        return instant == null ? null : instant.atZone(zone).toLocalDate();
    }

    private static LocalDate occurrenceDateOf(Map<String, Object> item) {
        Object raw = item == null ? null : item.get("occurrenceDate");
        if (raw == null) return null;
        String text = String.valueOf(raw).trim();
        if (text.isEmpty()) return null;
        return LocalDate.parse(text);
    }

    private static LocalDate completedDate(Map<String, Object> item, ZoneId zone) {
        Instant instant = instantValue(item.get("completedAt"));
        return instant == null ? null : instant.atZone(zone).toLocalDate();
    }

    private RowMapper<Map<String, Object>> taskGroupMapper() {
        return (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong("id")); m.put("userId", rs.getObject("userId")); m.put("teamId", rs.getObject("teamId")); m.put("scope", rs.getString("scope"));
            m.put("name", rs.getString("name")); m.put("sortOrder", rs.getInt("sortOrder")); m.put("isDefault", rs.getBoolean("isDefault")); m.put("createdAt", iso(rs.getTimestamp("createdAt"))); return m;
        };
    }

    private void createDefaultTaskGroups(long userId) {
        String[] names = {"工作", "生活", "团队"};
        for (int i = 0; i < names.length; i++) if (count("select count(*) from task_group where user_id=? and scope='personal' and name=? and deleted_at is null", userId, names[i]) == 0)
            jdbc.update("insert into task_group (user_id,scope,name,sort_order,is_default) values (?,'personal',?,?,?)", userId, names[i], (i + 1) * 10, i == 0);
    }

    private Map<String, Object> resolvePersonalTaskGroup(long userId, Map<String, Object> req) {
        Object rawGroupId = req.get("groupId");
        if (rawGroupId != null && !String.valueOf(rawGroupId).isBlank()) return requirePersonalTaskGroup(number(rawGroupId), userId);
        String groupName = text(req, "groupName").trim();
        if (!groupName.isBlank()) {
            try { return jdbc.queryForObject("select id,user_id userId,team_id teamId,scope,name,sort_order sortOrder,is_default isDefault,created_at createdAt from task_group where user_id=? and scope='personal' and name=? and deleted_at is null", taskGroupMapper(), userId, groupName); }
            catch (EmptyResultDataAccessException ex) { return createTaskGroup(userId, Map.of("scope", "personal", "name", groupName)); }
        }
        createDefaultTaskGroups(userId);
        return jdbc.queryForObject("select id,user_id userId,team_id teamId,scope,name,sort_order sortOrder,is_default isDefault,created_at createdAt from task_group where user_id=? and scope='personal' and deleted_at is null order by sort_order asc, id asc limit 1", taskGroupMapper(), userId);
    }

    private Map<String, Object> requirePersonalTaskGroup(long id, long userId) {
        try { return jdbc.queryForObject("select id,user_id userId,team_id teamId,scope,name,sort_order sortOrder,is_default isDefault,created_at createdAt from task_group where id=? and user_id=? and scope='personal' and deleted_at is null", taskGroupMapper(), id, userId); }
        catch (EmptyResultDataAccessException ex) { throw new BusinessException(404, "task group not found"); }
    }

    private int nextScheduleSortOrder(long userId, long groupId) {
        Integer value = jdbc.queryForObject("select coalesce(max(sort_order),0)+10 from schedule where user_id=? and group_id=? and deleted_at is null", Integer.class, userId, groupId);
        return value == null ? 10 : value;
    }

    private List<Long> idList(Map<String, Object> req, String key) {
        Object raw = req.get(key);
        if (!(raw instanceof List<?> values)) raw = req.get("ids");
        if (!(raw instanceof List<?> values)) throw new BusinessException(400, key + " is required");
        List<Long> ids = new ArrayList<>();
        for (Object value : values) ids.add(number(value));
        return ids;
    }

    private void validateCompleteIds(List<Long> ids, List<Long> expected, String field) {
        if (ids.size() != expected.size() || new HashSet<>(ids).size() != ids.size() || !new HashSet<>(ids).equals(new HashSet<>(expected))) throw new BusinessException(400, field + " must contain the complete set of valid ids");
    }

    private static void reorderSubset(List<Long> all, List<Long> requested, String field) {
        if (requested.isEmpty() || new HashSet<>(requested).size() != requested.size() || !new HashSet<>(all).containsAll(requested)) {
            throw new BusinessException(400, field + " contains invalid ids");
        }
        Set<Long> selected = new HashSet<>(requested);
        List<Integer> positions = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) if (selected.contains(all.get(i))) positions.add(i);
        for (int i = 0; i < positions.size(); i++) all.set(positions.get(i), requested.get(i));
    }

    private void addReminderSummary(Map<String, Object> item, long userId) {
        List<Timestamp> rows = jdbc.query("select min(remind_at) remindAt from reminder where user_id=? and target_type='schedule' and target_id=? and status='pending'", (rs, i) -> rs.getTimestamp("remindAt"), userId, item.get("id"));
        item.put("remindAt", rows.isEmpty() ? "" : iso(rows.get(0)));
    }

    private void addReminderSummaries(List<Map<String, Object>> items, long userId) {
        if (items.isEmpty()) return;
        List<Long> ids = items.stream().map(item -> longValue(item.get("id"))).toList();
        MapSqlParameterSource params = new MapSqlParameterSource("userId", userId).addValue("ids", ids);
        Map<Long, Timestamp> reminders = new HashMap<>();
        List<Map.Entry<Long, Timestamp>> reminderRows = named.query(
                "select target_id targetId,min(remind_at) remindAt from reminder where user_id=:userId and target_type='schedule' and target_id in (:ids) and status='pending' group by target_id",
                params, (rs, i) -> Map.entry(rs.getLong("targetId"), rs.getTimestamp("remindAt")));
        reminderRows.forEach(row -> reminders.put(row.getKey(), row.getValue()));
        items.forEach(item -> item.put("remindAt", iso(reminders.get(longValue(item.get("id"))))));
    }

    private long requiredId(Map<String, Object> req, String key) {
        Object value = req.get(key);
        if (value == null || String.valueOf(value).isBlank()) throw new BusinessException(400, key + " is required");
        return number(value);
    }

    private void validateTaskGroupName(String name) { if (name == null || name.isBlank()) throw new BusinessException(400, "task group name is required"); if (name.length() > 50) throw new BusinessException(400, "task group name is too long"); }
    private void createScheduleReminders(long userId, long scheduleId, Map<String, Object> req) { Object arr = req.get("remindAts"); if (arr instanceof List<?> list) for (Object v : list) insertReminder(userId, "schedule", scheduleId, parseRequiredTime(v, "remindAt")); else if (req.get("remindAt") != null && !String.valueOf(req.get("remindAt")).isBlank()) insertReminder(userId, "schedule", scheduleId, parseRequiredTime(req.get("remindAt"), "remindAt")); }
    private void insertReminder(long userId, String type, long id, Timestamp remindAt) { if (remindAt != null) jdbc.update("insert into reminder (user_id,target_type,target_id,remind_at,status) values (?,?,?,?, 'pending')", userId, type, id, remindAt); }
    private void pausePendingReminders(String type, long id, long userId) { jdbc.update("update reminder set status='paused' where target_type=? and target_id=? and user_id=? and status='pending'", type, id, userId); }
    private void resumePausedReminders(String type, long id, long userId) {
        jdbc.update("update reminder set status='pending' where target_type=? and target_id=? and user_id=? and status='paused' and remind_at>utc_timestamp()", type, id, userId);
        jdbc.update("update reminder set status='cancelled' where target_type=? and target_id=? and user_id=? and status='paused' and remind_at<=utc_timestamp()", type, id, userId);
    }
    private void cancelRestorableReminders(String type, long id, long userId) { jdbc.update("update reminder set status='cancelled' where target_type=? and target_id=? and user_id=? and status in ('pending','paused')", type, id, userId); }
    private static Map<String, Object> pagedResult(List<Map<String, Object>> rows, int total, int page, int size) { return Map.of("list", rows, "total", total, "page", page, "size", size); }
    private Integer count(String sql, Object... args) { Integer n = jdbc.queryForObject(sql, Integer.class, args); return n == null ? 0 : n; }
    private static String iso(Timestamp ts) { return ts == null ? "" : OffsetDateTime.ofInstant(ts.toInstant(), ZoneOffset.UTC).toString(); }
    private static String iso(Instant instant) { return instant == null ? "" : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC).toString(); }
    private static boolean blank(String s) { return s == null || s.isBlank(); }
    private static LocalDate parseFilterDate(String value, String field) { try { return LocalDate.parse(value); } catch (DateTimeException ex) { throw new BusinessException(400, field + " is invalid"); } }
    private static String text(Map<String, Object> m, String k) { return String.valueOf(m.getOrDefault(k, "")); }
    private static String textOr(Map<String, Object> m, String k, String f) { String v = text(m, k); return blank(v) ? f : v; }
    private static String nullableText(Object v) { if (v == null) return null; String s = String.valueOf(v); return s.isBlank() ? null : s; }
    private static long longValue(Object v) { return ((Number) v).longValue(); }
    private static long number(Object v) { return v instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(v)); }
    private static Timestamp parseEditableTime(Object value, String field) { if (value == null || String.valueOf(value).isBlank()) return null; return parseRequiredTime(value, field); }
    private static Timestamp parseRequiredTime(Object value, String field) { Timestamp parsed = parseTime(String.valueOf(value)); if (parsed == null) throw new BusinessException(400, field + " is invalid"); return parsed; }
    private static void validateScheduleTimes(String timeType, Timestamp startTime, Timestamp endTime, Timestamp deadlineTime) { if ("point_event".equals(timeType) && startTime == null) throw new BusinessException(400, "startTime is required"); if ("deadline_task".equals(timeType) && deadlineTime == null) throw new BusinessException(400, "deadlineTime is required"); if ("duration_task".equals(timeType) && (startTime == null || endTime == null)) throw new BusinessException(400, "startTime and endTime are required"); if (startTime != null && endTime != null && endTime.before(startTime)) throw new BusinessException(400, "endTime must not be before startTime"); }
    private static Timestamp parseTime(String value) { if (value == null || value.isBlank()) return null; try { return Timestamp.from(OffsetDateTime.parse(value).toInstant()); } catch (Exception ignored) {} try { return Timestamp.valueOf(LocalDateTime.parse(value)); } catch (Exception ignored) {} return null; }

    public Map<String, Object> subscribeToken(long userId) {
        String token = currentSubscribeToken(userId);
        if (token == null) {
            token = generateSubscribeToken();
            jdbc.update("update `user` set subscribe_token=? where id=?", token, userId);
        }
        return Map.of("token", token, "path", "/api/v1/schedules/ical?token=" + token);
    }

    public Map<String, Object> resetSubscribeToken(long userId) {
        String token = generateSubscribeToken();
        jdbc.update("update `user` set subscribe_token=? where id=?", token, userId);
        return Map.of("token", token, "path", "/api/v1/schedules/ical?token=" + token);
    }

    public String calendarIcs(String token) {
        Long userId = userIdBySubscribeToken(token);
        if (userId == null) throw new BusinessException(404, "subscription token is invalid");
        log.info("iCal subscription served for user {} (token {})", userId, maskToken(token));
        ZoneId zone = userZone(userId);
        StringBuilder ics = new StringBuilder(2048);
        ics.append("BEGIN:VCALENDAR\r\n")
                .append("VERSION:2.0\r\n")
                .append("PRODID:-//Dayliane//Schedule//CN\r\n")
                .append("CALSCALE:GREGORIAN\r\n")
                .append("METHOD:PUBLISH\r\n")
                .append("X-WR-CALNAME:Dayliane\r\n")
                .append("X-WR-TIMEZONE:").append(zone.getId()).append("\r\n");

        String scheduleSql = "select id,title,description,time_type,start_time,end_time,deadline_time,rrule,series_id,occurrence_date,source_team_task_id from schedule where user_id=? and deleted_at is null and status='pending'";
        Map<String, List<Map<String, Object>>> seriesGroups = new LinkedHashMap<>();
        Map<Long, LocalDate> mirrorDates = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(scheduleSql, userId)) {
            if (blank(nullableText(row.get("series_id"))) || blank(nullableText(row.get("rrule")))) {
                Timestamp start = ts(row.get("start_time"));
                Timestamp end = ts(row.get("end_time"));
                Timestamp deadline = ts(row.get("deadline_time"));
                String timeType = String.valueOf(row.get("time_type"));
                Timestamp dtstart = "deadline_task".equals(timeType) ? deadline : start;
                Timestamp dtend = "duration_task".equals(timeType) ? end : null;
                if (dtstart == null) continue;
                if (row.get("source_team_task_id") instanceof Number source) {
                    mirrorDates.put(source.longValue(), dtstart.toInstant().atZone(zone).toLocalDate());
                }
                appendVevent(ics, "schedule-" + row.get("id") + "@dayliane", String.valueOf(row.get("title")),
                        nullableStr(row.get("description")), dtstart, dtend, zone);
                continue;
            }
            seriesGroups.computeIfAbsent(String.valueOf(row.get("series_id")), k -> new ArrayList<>()).add(row);
        }
        for (Map.Entry<String, List<Map<String, Object>>> entry : seriesGroups.entrySet()) {
            appendRecurringSeries(ics, userId, entry.getKey(), entry.getValue(), zone);
        }

        // 团队模块关闭时不再把团队任务写进日历订阅，避免订阅端仍看到已停用的模块内容。
        if (teamSettingService.isEnabled()) {
            String teamTaskSql = "select tt.id,tt.title,tt.description,tt.start_time,tt.deadline_time from team_task tt "
                    + "join team_task_assignee a on a.task_id=tt.id and a.user_id=? and a.is_active=true "
                    + "where tt.deleted_at is null and tt.approval_status='approved' and tt.status not in ('completed','cancelled') and a.status in ('pending','accepted')";
            for (Map<String, Object> row : jdbc.queryForList(teamTaskSql, userId)) {
                Timestamp start = ts(row.get("start_time"));
                Timestamp deadline = ts(row.get("deadline_time"));
                Timestamp dtstart = start != null ? start : deadline;
                if (dtstart == null) continue;
                if (dtstart.toInstant().atZone(zone).toLocalDate().equals(mirrorDates.get(longValue(row.get("id"))))) continue;
                Timestamp dtend = (start != null && deadline != null && !deadline.equals(start)) ? deadline : null;
                appendVevent(ics, "team-task-" + row.get("id") + "@dayliane", String.valueOf(row.get("title")),
                        nullableStr(row.get("description")), dtstart, dtend, zone);
            }
        }

        ics.append("END:VCALENDAR\r\n");
        return ics.toString();
    }

    private String currentSubscribeToken(long userId) {
        List<String> tokens = jdbc.queryForList("select subscribe_token from `user` where id=?", String.class, userId);
        return tokens.isEmpty() ? null : tokens.get(0);
    }

    private Long userIdBySubscribeToken(String token) {
        if (blank(token)) return null;
        List<Long> ids = jdbc.queryForList("select id from `user` where subscribe_token=? and deleted_at is null", Long.class, token);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private static String generateSubscribeToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(64);
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    private static String maskToken(String token) {
        if (token == null || token.length() < 8) return "****";
        return token.substring(0, 4) + "..." + token.substring(token.length() - 4);
    }

    private void appendRecurringSeries(StringBuilder ics, long userId, String seriesId,
                                       List<Map<String, Object>> occurrences, ZoneId zone) {
        Map<String, Object> seed = seedRowOrNull(seriesId, userId);
        if (seed == null || blank(nullableText(seed.get("rrule")))) {
            for (Map<String, Object> row : occurrences) {
                appendPendingSeriesOccurrence(ics, row, zone);
            }
            return;
        }
        String rrule = (String) seed.get("rrule");
        LocalDate seedDate = recurrenceSeedDate(seed, zone);
        long seedId = longValue(seed.get("id"));
        Map<String, Object> template = pendingTemplateOrNull(seriesId, userId, seedId);
        if (template == null && "pending".equals(seed.get("status"))) template = seed;
        LocalDate templateDate = template == null ? null : recurrenceSeedDate(template, zone);
        if (seedDate == null || templateDate == null) {
            for (Map<String, Object> row : occurrences) appendPendingSeriesOccurrence(ics, row, zone);
            return;
        }
        try {
            RruleExpander.validate(rrule);
        } catch (BusinessException invalidStoredRule) {
            for (Map<String, Object> row : occurrences) appendPendingSeriesOccurrence(ics, row, zone);
            return;
        }

        long templateShift = ChronoUnit.DAYS.between(templateDate, seedDate);
        Timestamp masterStart = shiftDays((Timestamp) template.get("startTime"), templateShift, zone);
        Timestamp masterEnd = shiftDays((Timestamp) template.get("endTime"), templateShift, zone);
        Timestamp masterDeadline = shiftDays((Timestamp) template.get("deadlineTime"), templateShift, zone);
        String masterTimeType = String.valueOf(template.get("timeType"));
        Timestamp dtstart = "deadline_task".equals(masterTimeType) ? masterDeadline : masterStart;
        Timestamp dtend = "duration_task".equals(masterTimeType) ? masterEnd : null;
        if (dtstart == null) return;

        List<Map<String, Object>> allRows = jdbc.queryForList(
                "select id,title,description,time_type,start_time,end_time,deadline_time,status,occurrence_date"
                        + " from schedule where user_id=? and series_id=? and deleted_at is null order by occurrence_date,id",
                userId, seriesId);
        Set<LocalDate> manualExdates = new HashSet<>(excludedDatesFor(seriesId));
        Set<LocalDate> exportedExdates = new TreeSet<>(manualExdates);
        List<Map<String, Object>> pendingExceptions = new ArrayList<>();
        for (Map<String, Object> row : allRows) {
            LocalDate identityDate = toLocalDate(row.get("occurrence_date"));
            if (identityDate == null) continue;
            String status = String.valueOf(row.get("status"));
            if (!"pending".equals(status)) {
                exportedExdates.add(identityDate);
                continue;
            }
            if (manualExdates.contains(identityDate)) continue;
            boolean generatedByRule = identityDate.equals(seedDate)
                    || !RruleExpander.expand(rrule, seedDate, identityDate, identityDate).isEmpty();
            boolean matchesTemplate = icalOccurrenceMatchesTemplate(row, template, templateDate, identityDate, zone);
            if (!generatedByRule || !matchesTemplate) {
                if (generatedByRule) exportedExdates.add(identityDate);
                pendingExceptions.add(row);
            }
        }

        appendRecurringVevent(ics, "series-" + seriesId + "@dayliane", String.valueOf(template.get("title")),
                nullableStr(template.get("description")), dtstart, dtend, rrule, exportedExdates, zone);
        for (Map<String, Object> row : pendingExceptions) appendPendingSeriesOccurrence(ics, row, zone);
    }

    private static boolean icalOccurrenceMatchesTemplate(Map<String, Object> row, Map<String, Object> template,
                                                         LocalDate templateDate, LocalDate identityDate, ZoneId zone) {
        if (!Objects.equals(String.valueOf(row.get("title")), String.valueOf(template.get("title")))) return false;
        if (!Objects.equals(nullableStr(row.get("description")), nullableStr(template.get("description")))) return false;
        String rowTimeType = String.valueOf(row.get("time_type"));
        String templateTimeType = String.valueOf(template.get("timeType"));
        if (!Objects.equals(rowTimeType, templateTimeType)) return false;
        long dayDelta = ChronoUnit.DAYS.between(templateDate, identityDate);
        Timestamp expectedStart = shiftDays((Timestamp) template.get("startTime"), dayDelta, zone);
        Timestamp expectedEnd = shiftDays((Timestamp) template.get("endTime"), dayDelta, zone);
        Timestamp expectedDeadline = shiftDays((Timestamp) template.get("deadlineTime"), dayDelta, zone);
        return sameInstant(ts(row.get("start_time")), expectedStart)
                && sameInstant(ts(row.get("end_time")), expectedEnd)
                && sameInstant(ts(row.get("deadline_time")), expectedDeadline);
    }

    private static boolean sameInstant(Timestamp left, Timestamp right) {
        if (left == null || right == null) return left == right;
        return left.toInstant().equals(right.toInstant());
    }

    private static void appendPendingSeriesOccurrence(StringBuilder ics, Map<String, Object> row, ZoneId zone) {
        Timestamp start = ts(row.get("start_time"));
        Timestamp end = ts(row.get("end_time"));
        Timestamp deadline = ts(row.get("deadline_time"));
        String timeType = String.valueOf(row.get("time_type"));
        Timestamp dtstart = "deadline_task".equals(timeType) ? deadline : start;
        Timestamp dtend = "duration_task".equals(timeType) ? end : null;
        if (dtstart != null) appendVevent(ics, "schedule-" + row.get("id") + "@dayliane",
                String.valueOf(row.get("title")), nullableStr(row.get("description")), dtstart, dtend, zone);
    }

    private static void appendRecurringVevent(StringBuilder ics, String uid, String summary, String description,
                                              Timestamp dtstart, Timestamp dtend, String rrule,
                                              Collection<LocalDate> exdates, ZoneId zone) {
        ics.append("BEGIN:VEVENT\r\n")
                .append("UID:").append(icalText(uid)).append("\r\n")
                .append("DTSTAMP:").append(ICAL_UTC.format(Instant.now())).append("\r\n");
        appendDateTimeProperty(ics, "DTSTART", dtstart, zone);
        if (dtend != null) appendDateTimeProperty(ics, "DTEND", dtend, zone);
        ics.append("RRULE:").append(rrule).append("\r\n");
        if (exdates != null && !exdates.isEmpty()) {
            LocalTime localStartTime = dtstart.toInstant().atZone(zone).toLocalTime();
            ics.append("EXDATE;TZID=").append(zone.getId()).append(':');
            int index = 0;
            for (LocalDate date : exdates) {
                if (index++ > 0) ics.append(',');
                ics.append(ICAL_LOCAL.format(LocalDateTime.of(date, localStartTime)));
            }
            ics.append("\r\n");
        }
        ics.append("SUMMARY:").append(icalText(summary)).append("\r\n");
        if (description != null && !description.isBlank()) ics.append("DESCRIPTION:").append(icalText(description)).append("\r\n");
        ics.append("END:VEVENT\r\n");
    }

    private static LocalDate toLocalDate(Object value) {
        if (value instanceof java.sql.Date d) return d.toLocalDate();
        if (value instanceof LocalDate d) return d;
        if (value instanceof Timestamp t) return t.toLocalDateTime().toLocalDate();
        return null;
    }

    private static void appendVevent(StringBuilder ics, String uid, String summary, String description,
                                     Timestamp dtstart, Timestamp dtend, ZoneId zone) {
        ics.append("BEGIN:VEVENT\r\n")
                .append("UID:").append(icalText(uid)).append("\r\n")
                .append("DTSTAMP:").append(ICAL_UTC.format(Instant.now())).append("\r\n");
        appendDateTimeProperty(ics, "DTSTART", dtstart, zone);
        if (dtend != null) appendDateTimeProperty(ics, "DTEND", dtend, zone);
        ics.append("SUMMARY:").append(icalText(summary)).append("\r\n");
        if (!description.isBlank()) ics.append("DESCRIPTION:").append(icalText(description)).append("\r\n");
        ics.append("END:VEVENT\r\n");
    }

    private static void appendDateTimeProperty(StringBuilder ics, String name, Timestamp value, ZoneId zone) {
        LocalDateTime local = value.toInstant().atZone(zone).toLocalDateTime();
        ics.append(name).append(";TZID=").append(zone.getId()).append(':')
                .append(ICAL_LOCAL.format(local)).append("\r\n");
    }

    private static String icalText(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
                .replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\\n");
    }

    private static Timestamp ts(Object value) { return value instanceof Timestamp t ? t : null; }

    private static String nullableStr(Object value) { return value == null ? "" : String.valueOf(value); }
}
