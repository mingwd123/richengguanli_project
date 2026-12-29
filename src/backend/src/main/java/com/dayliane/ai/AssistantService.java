package com.dayliane.ai;

import com.dayliane.common.BusinessException;
import com.dayliane.fatigue.FatigueService;
import com.dayliane.schedule.ScheduleService;
import com.dayliane.team.TeamSettingService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import static com.dayliane.ai.AssistantPlanner.*;

@Service
public class AssistantService {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final AiService ai;
    private final FatigueService fatigue;
    private final ScheduleService schedules;
    private final TeamSettingService teams;

    public AssistantService(JdbcTemplate db, TransactionTemplate tx, AiService ai, FatigueService fatigue,
                            ScheduleService schedules, TeamSettingService teams) {
        this.db=db;
        this.tx=tx;
        this.ai=ai;
        this.fatigue=fatigue;
        this.schedules=schedules;
        this.teams=teams;
    }

    public record Query(String mode, String style, String text, String begin, String stop) {}
    public record Selection(String token, Set<Long> ids) {}
    private record Alarm(long id, Instant time) {}
    private record CalendarState(List<Item> items, Map<Long,List<Alarm>> alarms) {}
    private record Draft(long owner, ZoneId zone, CalendarState state, List<Move> moves, Instant expires, boolean undo) {}
    // Short-lived capability: the browser can only select ids from an exact server-side preview.
    private final Map<String,Draft> drafts = new LinkedHashMap<>();

    private synchronized String remember(Draft draft) {
        drafts.values().removeIf(d -> d.expires.isBefore(Instant.now()) ||
                (draft.undo && d.undo && draft.owner == d.owner));
        while (drafts.size() >= 256) drafts.remove(drafts.keySet().iterator().next());
        String token = UUID.randomUUID().toString();
        drafts.put(token,draft);
        return token;
    }

    public synchronized Map<String,Object> lastUndo(long uid) {
        drafts.values().removeIf(d -> d.expires.isBefore(Instant.now()));
        for (var e : drafts.entrySet()) {
            Draft d = e.getValue();
            if (d.owner == uid && d.undo)
                return Map.of("token",e.getKey(),"count",d.moves.size(),"expires",d.expires);
        }
        return Map.of();
    }

    private void checkEnabled(long uid) {
        if (!ai.aiRecordEnabled(uid)) throw new BusinessException(400,"AI 数据记录已关闭，可在「我的」中开启");
    }

    public Map<String,Object> preview(long uid, Query q) {
        return preview(uid,q,false);
    }

    public Map<String,Object> preview(long uid, Query q, boolean local) {
        checkEnabled(uid);
        if (q.mode == null || !Set.of("today","remaining","overdue","chat").contains(q.mode))
            throw new BusinessException(400,"请选择排程范围");
        LocalTime begin,stop;
        try {
            begin = LocalTime.parse(Objects.requireNonNullElse(q.begin,"08:00"));
            stop = LocalTime.parse(Objects.requireNonNullElse(q.stop,"21:00"));
            if (!stop.isAfter(begin)) throw new IllegalArgumentException();
        } catch (RuntimeException ex) { throw new BusinessException(400,"请设置同一天内的可用起止时间"); }
        ZoneId zone = ai.userZone(uid);
        LocalDate today = LocalDate.now(zone);
        Filter filter = null;
        if ("chat".equals(q.mode)) {
            if (q.text == null || q.text.isBlank() || q.text.length()>500) throw new BusinessException(400,"请输入 1 至 500 字的调整要求");
            filter = Filter.parse(ai.assistantIntent(uid,q.text.trim(),today),today);
        }
        schedules.materializeForRange(uid,today.minusDays(30),today.plusDays(13));
        var daily = fatigue.daily(uid);
        boolean tracking = Boolean.TRUE.equals(daily.get("trackingEnabled"));
        int predicted = tracking ? ((Number)daily.get("predictedScore")).intValue() : 0;
        Integer current = tracking && daily.get("dynamicScore") instanceof Number value ? value.intValue() : null;
        Integer survey = tracking ? db.query("select score from fatigue_survey where user_id=? and local_date=?",
                (rs,i)->rs.getInt(1),uid,today).stream().findFirst().orElse(null) : null;
        var state = calendar(uid,today,zone,false);
        Load load = tracking ? loadByDate(uid,today,zone) : Load.disabled();
        var out = new LinkedHashMap<String,Object>();
        var now = ZonedDateTime.now(zone);
        var scope = scope(state.items,now,q.mode,filter);
        Advice advice = Advice.empty();
        if (filter != null) out.put("source","intent");
        else if (scope.candidates().isEmpty()) out.put("source","empty");
        else if (local) out.put("source","local");
        else {
            try {
                advice = prioritize(uid,q,now,begin,stop,scope,state.items,tracking ? predicted : null,current,load,out);
            } catch (BusinessException ex) {
                out.put("source","error");
                out.put("error",AiService.failureNotice(ex));
                out.put("moves",List.of());
                out.put("kept",List.of());
                return out;
            }
        }
        var plan = build(state.items,ZonedDateTime.now(zone),q.mode,q.style,
                Math.max(predicted,current == null ? 0 : current),filter,begin,stop,load,advice);
        out.put("zone",zone.getId());
        out.put("date",today);
        out.put("score",survey);
        out.put("dynamicScore",current);
        out.put("predicted",tracking ? predicted : null);
        out.put("todayLoad",load.value(today));
        out.put("capacity",load.capacity());
        out.put("gentle",plan.gentle());
        out.put("gap",plan.gap());
        out.put("filter",filter);
        out.put("kept",plan.kept());
        out.put("moves",plan.moves().stream().map(m->Map.of("id",m.item().id(),"title",m.item().title(),
                "from",m.item().start(),"to",m.target(),"end",m.finish(),"reason",m.reason(),
                "delta",load.weight(m.item()) * ((m.target().atZone(zone).toLocalDate().equals(today)?1:0)
                        - (m.item().start().atZone(zone).toLocalDate().equals(today)?1:0)))).toList());
        if (!plan.moves().isEmpty()) out.put("token",remember(new Draft(uid,zone,state,plan.moves(),Instant.now().plusSeconds(600),false)));
        return out;
    }

    private Advice prioritize(long uid,Query q,ZonedDateTime now,LocalTime begin,LocalTime stop,Scope scope,
                              List<Item> calendar,Integer predicted,Integer currentScore,Load load,Map<String,Object> out) {
        // Only per-request ordinals and scheduling attributes leave this process.
        var zone = now.getZone();
        var tasks = scope.candidates().stream()
                .sorted(Comparator.comparingInt(Item::urgency).reversed().thenComparing(Item::start))
                .limit(40).toList();
        var rows = new ArrayList<Object>();
        for (Item task : tasks) {
            rows.add(List.of(rows.size()+1,task.start().atZone(zone).toLocalDateTime().withNano(0).toString(),
                    task.length().toMinutes(),task.urgency(),task.level()));
        }
        var days = new ArrayList<Object>();
        for (int i=0;i<7;i++) {
            LocalDate date = now.toLocalDate().plusDays(i);
            long fixed = calendar.stream().filter(t -> !t.lock().isEmpty() && t.start().atZone(zone).toLocalDate().equals(date))
                    .mapToLong(t->t.length().toMinutes()).sum();
            days.add(List.of(date.toString(),fixed,load.capacity()>0 ? Math.round(load.value(date)*75/load.capacity()) : -1));
        }
        var facts = new LinkedHashMap<String,Object>();
        facts.put("mode",q.mode);
        facts.put("style",q.style);
        facts.put("now",now.toLocalDateTime().withNano(0).toString());
        facts.put("window",List.of(begin.toString(),stop.toString()));
        facts.put("days[date,fixedMinutes,loadScoreOrMinusOne]",days);
        facts.put("todayPredicted",predicted);
        facts.put("fatigueBand",currentScore==null ? "unknown" : currentScore>=70 ? "high" : currentScore>=50 ? "moderate" : "low");
        facts.put("count",rows.size());
        facts.put("tasks[id,original,minutes,urgency,fatigue]",rows);
        var result = ai.prioritize(uid,q.mode,facts);
        var ranks = new HashMap<Long,Integer>();
        var deferred = new HashSet<Long>();
        for (Object ref : (List<?>)result.get("order")) ranks.put(tasks.get((int)ref-1).id(),ranks.size());
        for (Object ref : (List<?>)result.get("defer")) deferred.add(tasks.get((int)ref-1).id());
        out.put("source","ai");
        out.put("summary",result.get("suggestion"));
        out.put("model",result.get("model"));
        out.put("analyzed",rows.size());
        return new Advice(ranks,deferred);
    }

    private Load loadByDate(long uid, LocalDate today, ZoneId zone) {
        var profile = fatigue.profile(uid);
        Map<Integer,Double> weights = new HashMap<>();
        for (int i=1; i<=5; i++) weights.put(i,((Number)profile.get("level"+i+"Weight")).doubleValue());
        Map<LocalDate,Double> days = new HashMap<>();
        db.query("""
                select coalesce(start_time,deadline_time),fatigue_level from schedule
                where user_id=? and deleted_at is null and status<>'cancelled' and recovery_type is null
                and coalesce(start_time,deadline_time)>=? and coalesce(start_time,deadline_time)<?
                """,rs -> {
            LocalDate date = rs.getTimestamp(1).toInstant().atZone(zone).toLocalDate();
            days.merge(date,weights.getOrDefault(rs.getInt(2),weights.get(3)),Double::sum);
        }, uid,Timestamp.from(today.atStartOfDay(zone).toInstant()),Timestamp.from(today.plusDays(14).atStartOfDay(zone).toInstant()));
        return new Load(((Number)profile.get("capacity75")).doubleValue(),weights,days);
    }

    public Map<String,Object> commit(long uid, Selection selection, boolean undo) {
        if (!undo) checkEnabled(uid);
        Draft draft;
        synchronized(this) { draft = drafts.get(selection.token); }
        if (draft == null || draft.owner != uid || draft.undo != undo || !draft.expires.isAfter(Instant.now())
                || !ai.userZone(uid).equals(draft.zone)) throw stale();
        var chosen = draft.moves.stream().filter(m -> undo || selection.ids != null && selection.ids.contains(m.item().id())).toList();
        if (chosen.isEmpty() || !undo && selection.ids.size()!=chosen.size()) throw new BusinessException(400,"请选择预览中的日程");
        CalendarState result = tx.execute(status -> {
            LocalDate today = LocalDate.now(draft.zone);
            var current = calendar(uid,today,draft.zone,true);
            if (!draft.state.equals(current)) throw stale();
            for (Move m : chosen) {
                Item item = m.item();
                Instant target = undo ? item.start() : m.target();
                if (!undo && !target.isAfter(Instant.now())) throw stale();
                Duration delta = Duration.between(undo ? m.target() : item.start(),target);
                for (Alarm alarm : current.alarms.getOrDefault(item.id(),List.of())) {
                    Instant shifted = alarm.time.plus(delta);
                    if (!shifted.isAfter(Instant.now()) || !alarm.time.isAfter(Instant.now())) throw stale();
                    if (db.update("update reminder set remind_at=? where user_id=? and id=? and status='pending'",
                            Timestamp.from(shifted),uid,alarm.id)!=1) throw stale();
                }
                schedules.updateSchedule(item.id(),uid,Map.of("startTime",target.toString(),"endTime",target.plus(item.length()).toString()));
            }
            return calendar(uid,today,draft.zone,true);
        });
        synchronized(this) {
            drafts.remove(selection.token);
            if (!undo) remember(new Draft(uid,draft.zone,result,chosen,Instant.now().plusSeconds(1800),true));
        }
        return Map.of("count",chosen.size(),"undo",lastUndo(uid));
    }

    private static BusinessException stale() {
        return new BusinessException(409,"日程、提醒或可用时间已变化，或操作已过期。本次未修改，请重新规划");
    }

    private CalendarState calendar(long uid, LocalDate today, ZoneId zone, boolean lock) {
        String suffix = lock ? " for update" : "";
        Timestamp min = Timestamp.from(today.minusDays(30).atStartOfDay(zone).toInstant());
        Timestamp max = Timestamp.from(today.plusDays(14).atStartOfDay(zone).toInstant());
        String sql = """
                select id,title,group_name,time_type,start_time,end_time,deadline_time,expected_minutes,urgency_level,
                       fatigue_level,recovery_type,series_id,rrule,progress_tracking_enabled,source_team_task_id
                from schedule where user_id=? and status='pending' and deleted_at is null
                and coalesce(end_time,start_time,deadline_time)>=? and coalesce(start_time,deadline_time)<? order by id
                """;
        Map<Long,List<Alarm>> alarms = new HashMap<>();
        db.query("select id,target_id,remind_at from reminder where user_id=? and target_type='schedule' and status='pending' order by id"+suffix,
                rs -> { alarms.computeIfAbsent(rs.getLong(2),k->new ArrayList<>()).add(new Alarm(rs.getLong(1),rs.getTimestamp(3).toInstant())); },uid);
        List<Item> items = new ArrayList<>(db.query(sql+suffix,(rs,i)->{
            long id = rs.getLong("id");
            String title = rs.getString("title");
            Instant start = Objects.requireNonNullElse(rs.getTimestamp("start_time"),rs.getTimestamp("deadline_time")).toInstant();
            int minutes = rs.getInt("expected_minutes");
            Instant end = rs.getTimestamp("end_time")==null ? start.plusSeconds(60L * (minutes>0 ? minutes : 30)) : rs.getTimestamp("end_time").toInstant();
            Long team = rs.getObject("source_team_task_id") instanceof Number n ? n.longValue() : null;
            String why = team != null ? "团队关联" : rs.getString("recovery_type")!=null ? "恢复时间"
                    : rs.getString("series_id")!=null || rs.getString("rrule")!=null ? "重复日程"
                    : rs.getBoolean("progress_tracking_enabled") ? "进度任务"
                    : rs.getTimestamp("deadline_time") != null ? "截止时间固定，请手动确认进度"
                    : !end.isAfter(start) || title.matches(".*(会议|开会|例会|预约|面试|航班|车次|就诊|固定|(?i:meeting)).*") ? "固定安排" : "";
            Instant reminder = alarms.getOrDefault(id,List.of()).stream().map(Alarm::time).min(Comparator.naturalOrder()).orElse(null);
            return new Item(id,title,Objects.toString(rs.getString("group_name"),""),start,end,
                    rs.getInt("urgency_level"),rs.getInt("fatigue_level"),why,team,reminder);
        },uid,min,max));
        if (teams.isEnabled()) {
            String teamSql = """
                    select t.id,t.title,t.start_time,t.deadline_time from team_task t
                    join team_task_assignee a on a.task_id=t.id and a.is_active=true
                    join team_member m on m.team_id=t.team_id and m.user_id=a.user_id and m.status='active'
                    where a.user_id=? and a.status in ('pending','accepted') and t.approval_status='approved'
                    and t.deleted_at is null and t.status in ('active','unassigned')
                    and coalesce(t.deadline_time,t.start_time)>=? and coalesce(t.start_time,t.deadline_time)<? order by t.id
                    """;
            items.addAll(db.query(teamSql+suffix,(rs,i)->{
                Instant start = Objects.requireNonNullElse(rs.getTimestamp(3),rs.getTimestamp(4)).toInstant();
                Instant end = rs.getTimestamp(4)==null ? start : rs.getTimestamp(4).toInstant();
                return new Item(-rs.getLong(1),rs.getString(2),"",start,end.isAfter(start) ? end : start.plusSeconds(1800),
                        3,3,"团队时间",rs.getLong(1),null);
            },uid,min,max));
        }
        return new CalendarState(items,alarms);
    }

    public Map<String,Object> status(long uid) {
        if (!ai.aiRecordEnabled(uid)) return Map.of("undo",lastUndo(uid),"overdue",0);
        ZoneId zone = ai.userZone(uid);
        Timestamp from = Timestamp.from(LocalDate.now(zone).minusDays(30).atStartOfDay(zone).toInstant());
        return Map.of("undo",lastUndo(uid),"overdue",overdueCount(uid,from));
    }

    private int overdueCount(long uid, Timestamp from) {
        return db.queryForObject("""
            select count(*) from schedule where user_id=? and deleted_at is null and status='pending'
            and recovery_type is null and coalesce(end_time,deadline_time,start_time)>=?
            and coalesce(end_time,deadline_time,start_time)<?
            """,Integer.class,uid,from,Timestamp.from(Instant.now()));
    }

    public Map<String,Object> review(long uid, String period, boolean generate) {
        checkEnabled(uid);
        ZoneId zone = ai.userZone(uid);
        LocalDate today = LocalDate.now(zone);
        LocalDate first = "week".equals(period) ? today.minusDays(today.getDayOfWeek().getValue()-1) : today;
        Timestamp from = Timestamp.from(first.atStartOfDay(zone).toInstant());
        Timestamp until = Timestamp.from(today.plusDays(1).atStartOfDay(zone).toInstant());
        var facts = new LinkedHashMap<String,Object>();
        facts.put("开始日期",first);
        facts.put("截至",today);
        facts.put("完成事项",db.queryForObject("select count(*) from schedule where user_id=? and deleted_at is null and status='completed' and recovery_type is null and completed_at>=? and completed_at<?",Integer.class,uid,from,until));
        facts.put("已过期未完成",overdueCount(uid,from));
        if (fatigue.trackingEnabledFor(uid)) {
            var summaries = db.query("select score from fatigue_survey where user_id=? and local_date between ? and ?",(rs,i)->rs.getInt(1),uid,first,today);
            if (!summaries.isEmpty()) facts.put("平均自评",Math.round(summaries.stream().mapToInt(Integer::intValue).average().orElseThrow()));
            facts.put("恢复次数",fatigue.recoveries(uid,first.toString(),today.toString()).size());
            facts.put("今日预计负荷",fatigue.daily(uid).get("predictedScore"));
        }
        var result = new LinkedHashMap<String,Object>();
        result.put("facts",facts);
        result.put("source","统计摘要");
        if (generate) {
            boolean empty = List.of("完成事项","已过期未完成","恢复次数","今日预计负荷","平均自评")
                    .stream().allMatch(k->((Number)facts.getOrDefault(k,0)).doubleValue()==0) && !facts.containsKey("平均自评");
            if (empty) {
                result.put("source","本期暂无可复盘的记录，未调用 AI");
                return result;
            }
            try {
                var answer = ai.assistantReview(uid,facts);
                result.put("summary",answer.get("suggestion"));
                result.put("source","AI 复盘 · "+answer.get("model"));
            } catch (BusinessException ex) {
                result.put("error",AiService.failureNotice(ex));
            }
        }
        return result;
    }
}
