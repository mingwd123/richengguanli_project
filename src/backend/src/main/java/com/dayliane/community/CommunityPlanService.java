package com.dayliane.community;

import com.dayliane.common.BusinessException;
import com.dayliane.community.CommunityService.Item;
import com.dayliane.fatigue.FatigueService;
import com.dayliane.schedule.ScheduleService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;

@Service
public class CommunityPlanService {
    public record Selection(Integer index, String time, int level) {}
    public record Request(LocalDate start, List<Selection> selected, String acceptedConflicts) {
        public Request(LocalDate start, List<Selection> selected) { this(start, selected, null); }
    }
    private record Prepared(List<Map<String, Object>> rows, Map<LocalDate, List<Integer>> levels, ZoneId zone) {}
    private final CommunityService community;
    private final ScheduleService schedules;
    private final FatigueService fatigue;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public CommunityPlanService(CommunityService community, ScheduleService schedules, FatigueService fatigue, JdbcTemplate jdbc, ObjectMapper json) {
        this.json = json;
        this.community = community;
        this.schedules = schedules;
        this.fatigue = fatigue;
        this.jdbc = jdbc;
    }

    private Prepared prepare(long user, long post, Request request, boolean lock) {
        List<Item> items = community.visibleItems(user, post, lock);
        if (request.start == null || request.start.getYear() < 1971 || request.start.getYear() > 9998
                || request.selected == null || request.selected.isEmpty() || request.selected.size() > items.size())
            throw new BusinessException(400, "请选择有效日期和计划条目");
        ZoneId zone = schedules.userZone(user);
        var rows = new ArrayList<Map<String, Object>>();
        var levels = new TreeMap<LocalDate, List<Integer>>();
        var seen = new HashSet<Integer>();
        for (Selection choice : request.selected) {
            if (choice == null || choice.index == null || choice.index < 0 || choice.index >= items.size() || !seen.add(choice.index))
                throw new BusinessException(400, "计划条目无效或重复");
            Item source = items.get(choice.index);
            Item item = CommunityService.check(new Item(source.title(), source.day(), choice.time, source.minutes(), choice.level));
            LocalDate day = request.start.plusDays(item.day() - 1L);
            LocalDateTime local = day.atTime(LocalTime.parse(item.time()));
            var end = local.plusMinutes(item.minutes());
            if (zone.getRules().getValidOffsets(local).size() != 1 || zone.getRules().getValidOffsets(end).size() != 1
                    || !local.atZone(zone).getOffset().equals(end.atZone(zone).getOffset()))
                throw new BusinessException(400, "该时段涉及夏令时切换，请调整时间");
            levels.computeIfAbsent(day, ignored -> new ArrayList<>()).add(item.level());
            rows.add(Map.of("title", item.title(), "timeType", "duration_task", "groupName", "社区计划",
                    "startTime", local.atZone(zone).toInstant().toString(), "endTime", end.atZone(zone).toInstant().toString(),
                    "expectedMinutes", item.minutes(), "fatigueLevel", item.level()));
        }
        return new Prepared(rows, levels, zone);
    }

    @Transactional
    public Map<String, Object> preview(long user, long post, Request request) {
        Prepared plan = prepare(user, post, request, false);
        if (jdbc.queryForObject("select count(*) from community_import where user_id=? and post_id=? and start_date=?",
                Integer.class, user, post, request.start) > 0) throw duplicate();
        var check = conflicts(user, plan);
        return Map.of("dates", plan.levels.keySet(), "timezone", plan.zone.getId(), "conflicts", check.messages,
                "conflictVersion", check.version,
                "scores", fatigue.previewAdditions(user, plan.levels));
    }

    private record Slot(String id, String title, Instant start, Instant end) {
        static Slot from(Map<String, Object> row) {
            String type = row.get("timeType").toString();
            Instant start = OffsetDateTime.parse(row.get("deadline_task".equals(type) ? "deadlineTime" : "startTime").toString()).toInstant();
            Instant end = "duration_task".equals(type) ? OffsetDateTime.parse(row.get("endTime").toString()).toInstant() : start;
            return new Slot(String.valueOf(row.getOrDefault("id", "new")), row.get("title").toString(), start, end);
        }
        boolean overlaps(Slot other) {
            return start.isBefore(other.end) && end.isAfter(other.start) || start.equals(other.start);
        }
    }

    private record ConflictCheck(List<String> messages, String version) {}

    private ConflictCheck conflicts(long user, Prepared plan) {
        Instant from = Collections.min(plan.levels.keySet()).atStartOfDay(plan.zone).toInstant();
        Instant to = Collections.max(plan.levels.keySet()).plusDays(1).atStartOfDay(plan.zone).toInstant();
        List<Slot> occupied = new ArrayList<>();
        schedules.listSchedulesInRange(user, "pending", from, to).stream().map(Slot::from).forEach(occupied::add);
        List<String> warnings = new ArrayList<>();
        var pairs = new ArrayList<String>();
        for (var row : plan.rows) {
            Slot slot = Slot.from(row);
            var collisions = occupied.stream().filter(slot::overlaps)
                    .sorted(Comparator.comparing(Slot::start).thenComparing(Slot::id)).toList();
            if (!collisions.isEmpty()) {
                for (var other : collisions) pairs.add(community.encode(List.of(slot, other)));
                String detail = collisions.size() == 1 ? "" : "等 " + collisions.size() + " 项";
                warnings.add(slot.start.atZone(plan.zone).toLocalDate() + " 「" + slot.title + "」与「"
                        + collisions.get(0).title + "」" + detail + "时间重叠");
            }
            occupied.add(slot);
        }
        if (pairs.isEmpty()) return new ConflictCheck(warnings, "");
        // Compare all overlaps, including those summarized by a single warning.
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            var version = community.encode(List.of(user, plan.zone.getId(), pairs));
            return new ConflictCheck(warnings, HexFormat.of().formatHex(digest.digest(
                    version.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    @Transactional
    public List<Long> apply(long user, long post, Request request) {
        Prepared plan = prepare(user, post, request, true);
        if (!conflicts(user, plan).version.equals(Objects.toString(request.acceptedConflicts, "")))
            throw new BusinessException(409, "时间冲突未确认或已变化，请重新预览后再导入");
        try {
            jdbc.update("insert into community_import(user_id,post_id,start_date,schedule_ids) values(?,?,?,?)",
                    user, post, request.start, "[]");
        } catch (DuplicateKeyException e) {
            throw duplicate();
        }
        var ids = new ArrayList<Long>();
        for (var row : plan.rows) {
            ids.add(((Number) schedules.createSchedule(user, row).get("id")).longValue());
        }
        jdbc.update("update community_import set schedule_ids=?, originals=? where user_id=? and post_id=? and start_date=?",
                community.encode(ids), snapshot(user, ids), user, post, request.start);
        return ids;
    }

    // Compare the saved rows while locked. Never accept schedule IDs from a client.
    private String snapshot(long user, List<Long> ids) {
        var rows = new ArrayList<List<String>>();
        for (long id : ids) {
            var row = jdbc.query("""
                    select id,title,description,group_id,group_name,sort_order,time_type,start_time,end_time,deadline_time,
                           status,urgency_level,fatigue_level,expected_minutes,source_type,source_team_task_id,series_id,
                           progress_tracking_enabled,completed_at,updated_at,deleted_at
                    from schedule where id=? and user_id=? for update
                    """, (rs, i) -> {
                var fields = new ArrayList<String>();
                for (int n = 1; n <= rs.getMetaData().getColumnCount(); n++) fields.add(rs.getString(n));
                return fields;
            }, id, user);
            if (row.isEmpty() || jdbc.queryForObject("""
                    select count(*) from reminder where user_id=? and target_type='schedule' and target_id=?
                    """, Integer.class, user, id) > 0) throw changed();
            rows.add(row.get(0));
        }
        return community.encode(rows);
    }

    public record Batch(long post, String date, int count, boolean canUndo) {}

    public List<Batch> history(long user) {
        community.requireEnabled();
        return jdbc.query("""
                select post_id,start_date,schedule_ids,originals is not null reversible from community_import
                where user_id=? order by created_at desc, post_id desc, start_date desc limit 30
                """, (rs, i) -> new Batch(rs.getLong(1), rs.getDate(2).toString(), ids(rs.getString(3)).size(), rs.getBoolean(4)), user);
    }

    private List<Long> ids(String value) {
        try { return List.of(json.readValue(value, Long[].class)); }
        catch (JsonProcessingException ex) { throw changed(); }
    }

    @Transactional
    public int undo(long user, long post, LocalDate start) {
        community.requireEnabled();
        var rows = jdbc.queryForList("""
                select schedule_ids,originals from community_import where user_id=? and post_id=? and start_date=? for update
                """, user, post, start);
        if (rows.isEmpty()) throw new BusinessException(404, "未找到导入记录");
        var row = rows.get(0);
        var ids = ids((String) row.get("schedule_ids"));
        if (row.get("originals") == null || !snapshot(user, ids).equals(row.get("originals"))) throw changed();
        for (long id : ids) schedules.deleteSchedule(id, user);
        jdbc.update("delete from community_import where user_id=? and post_id=? and start_date=?", user, post, start);
        return ids.size();
    }

    private static BusinessException changed() {
        return new BusinessException(409, "缺少原始记录或日程已有变化，未撤销任何事项。请在个人日程中逐项确认。");
    }

    private static BusinessException duplicate() {
        return new BusinessException(409, "该计划在此开始日期已导入，请查看个人日程或更换日期");
    }
}
