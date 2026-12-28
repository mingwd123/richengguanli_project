package com.dayliane.home;

import com.dayliane.notification.NotificationService;
import com.dayliane.fatigue.FatigueService;
import com.dayliane.schedule.ScheduleService;
import com.dayliane.teamtask.TeamTaskService;
import com.dayliane.team.TeamSettingService;
import com.dayliane.user.UserService;
import org.springframework.stereotype.Service;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class HomeService {
    private final ScheduleService scheduleService;
    private final TeamTaskService teamTaskService;
    private final TeamSettingService teamSettingService;
    private final NotificationService notificationService;
    private final UserService userService;
    private final FatigueService fatigueService;

    public HomeService(ScheduleService scheduleService, TeamTaskService teamTaskService,
                       TeamSettingService teamSettingService, NotificationService notificationService,
                       UserService userService, FatigueService fatigueService) {
        this.scheduleService = scheduleService;
        this.teamTaskService = teamTaskService;
        this.teamSettingService = teamSettingService;
        this.notificationService = notificationService;
        this.userService = userService;
        this.fatigueService = fatigueService;
    }

    /** 团队任务聚合：模块关闭时不返回任务，避免首页/日历出现点进去即 503 的条目。 */
    private List<Map<String, Object>> teamTasksInRange(long userId, Instant startInclusive, Instant endInclusive) {
        if (!teamSettingService.isEnabled()) return List.of();
        return teamTaskService.listMyTeamTasksInRange(userId, startInclusive, endInclusive);
    }

    public Map<String, Object> today(long userId) {
        return today(userId, Instant.now());
    }

    public Map<String, Object> today(long userId, Instant now) {
        ZoneId zone = userZone(userId);
        LocalDate localToday = now.atZone(zone).toLocalDate();
        Instant startInclusive = localToday.atStartOfDay(zone).toInstant();
        Instant endExclusive = localToday.plusDays(1).atStartOfDay(zone).toInstant();
        List<Map<String, Object>> todaySchedules = scheduleService.listSchedulesInRange(userId, "pending", startInclusive, endExclusive);
        List<Map<String, Object>> todayTasks = withoutSameDayMirrors(teamTasksInRange(userId, startInclusive, endExclusive), todaySchedules, zone);
        return Map.of(
                "date", localToday.toString(),
                "timezone", zone.getId(),
                "personalSchedules", todaySchedules,
                "teamTasks", todayTasks,
                "unreadNotificationCount", notificationService.unreadCount(userId),
                "groups", buildGroups(todaySchedules, todayTasks),
                "fatigue", fatigueService.daily(userId, localToday)
        );
    }

    public Map<String, Object> upcoming(long userId) {
        return upcoming(userId, Instant.now());
    }

    public Map<String, Object> upcoming(long userId, Instant now) {
        ZoneId zone = userZone(userId);
        LocalDate tomorrow = now.atZone(zone).toLocalDate().plusDays(1);
        LocalDate endExclusive = tomorrow.plusDays(7);
        Instant startInclusive = tomorrow.atStartOfDay(zone).toInstant();
        Instant endInstant = endExclusive.atStartOfDay(zone).toInstant();
        List<Map<String, Object>> schedules = scheduleService.listSchedulesInRange(userId, "pending", startInclusive, endInstant);
        List<Map<String, Object>> tasks = withoutSameDayMirrors(teamTasksInRange(userId, startInclusive, endInstant), schedules, zone);
        List<Map<String, Object>> combined = new ArrayList<>();
        schedules.forEach(item -> combined.add(withSource(item, "schedule")));
        tasks.forEach(item -> combined.add(withSource(item, "team_task")));
        combined.sort(Comparator.comparing(item -> primaryTime(item)));
        return Map.of(
                "timezone", zone.getId(),
                "dateFrom", tomorrow.toString(),
                "dateTo", endExclusive.minusDays(1).toString(),
                "personalSchedules", schedules,
                "teamTasks", tasks,
                "list", combined
        );
    }

    private static List<Map<String, Object>> withoutSameDayMirrors(List<Map<String, Object>> tasks,
                                                                  List<Map<String, Object>> schedules, ZoneId zone) {
        Map<Long, LocalDate> linkedDates = new LinkedHashMap<>();
        for (Map<String, Object> schedule : schedules) {
            if (schedule.get("sourceTeamTaskId") instanceof Number id) {
                linkedDates.put(id.longValue(), localDay(primaryTime(schedule), zone));
            }
        }
        return tasks.stream().filter(task -> {
            LocalDate linked = linkedDates.get(((Number) task.get("id")).longValue());
            return linked == null || !linked.equals(localDay(primaryTime(task), zone));
        }).toList();
    }

    private static LocalDate localDay(String time, ZoneId zone) {
        return time.isBlank() ? null : OffsetDateTime.parse(time).atZoneSameInstant(zone).toLocalDate();
    }

    private ZoneId userZone(long userId) {
        String timezone = String.valueOf(userService.userView(userId).getOrDefault("timezone", "Asia/Shanghai"));
        try {
            return ZoneId.of(timezone);
        } catch (DateTimeException ignored) {
            return ZoneId.of("Asia/Shanghai");
        }
    }

    private static Map<String, Object> withSource(Map<String, Object> item, String sourceType) {
        Map<String, Object> copy = new LinkedHashMap<>(item);
        copy.put("sourceType", sourceType);
        return copy;
    }

    private static String primaryTime(Map<String, Object> item) {
        String deadline = String.valueOf(item.getOrDefault("deadlineTime", ""));
        if (!deadline.isBlank()) return deadline;
        String end = String.valueOf(item.getOrDefault("endTime", ""));
        return end.isBlank() ? String.valueOf(item.getOrDefault("startTime", "")) : end;
    }

    private static List<Map<String, Object>> buildGroups(List<Map<String, Object>> schedules, List<Map<String, Object>> tasks) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        schedules.forEach(item -> counts.merge(String.valueOf(item.getOrDefault("groupName", "未分组")), 1, Integer::sum));
        tasks.forEach(item -> counts.merge("团队任务", 1, Integer::sum));
        return counts.entrySet().stream().map(entry -> Map.<String, Object>of("name", entry.getKey(), "items", entry.getValue())).toList();
    }
}
