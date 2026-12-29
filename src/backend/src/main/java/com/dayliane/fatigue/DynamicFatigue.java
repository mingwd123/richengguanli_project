package com.dayliane.fatigue;

import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Derived view. Never writes to the load snapshots, survey score or capacity model. */
final class DynamicFatigue {
    private DynamicFatigue() {}

    record Event(long at, String reason, double points) {}
    record State(int score, Integer rating, int work, int relief, int dailyRelief,
                 String lastReason, int lastChange, Long lastAt, int unplaced) {}

    static State read(JdbcTemplate db, long uid, LocalDate day, ZoneId zone, double capacity,
                      Map<String,Object> survey, List<Recovery.Entry> breaks) {
        List<Event> events = new ArrayList<>();
        Timestamp from = Timestamp.from(day.atStartOfDay(zone).toInstant());
        Timestamp until = Timestamp.from(day.plusDays(1).atStartOfDay(zone).toInstant());
        // A mirrored completion transfers its weight to the personal schedule. Protect
        // against old rows retaining both weights by preferring the completed mirror.
        db.query("""
                select completed_at,completed_fatigue_weight from schedule
                where user_id=? and status='completed' and deleted_at is null and recovery_type is null
                  and progress_tracking_enabled=false and completed_fatigue_weight>0
                  and completed_at>=? and completed_at<?
                union all
                select a.completed_at,a.completed_fatigue_weight from team_task_assignee a
                where a.user_id=? and a.status='completed' and a.completed_fatigue_weight>0
                  and a.completed_at>=? and a.completed_at<?
                  and not exists (select 1 from schedule s where s.user_id=a.user_id and s.source_team_task_id=a.task_id
                    and s.status='completed' and s.deleted_at is null and s.completed_fatigue_weight>0)
                """, rs -> {
            events.add(new Event(rs.getTimestamp(1).getTime(),"完成任务",rs.getDouble(2)*75/capacity));
        },uid,from,until,uid,from,until);
        db.query("""
                select p.created_at,e.occurred_ms,e.delta,e.weight,p.completed_load
                from schedule_progress_daily p join schedule s on s.id=p.schedule_id
                left join fatigue_progress_event e on e.daily_id=p.id
                where p.user_id=? and p.progress_date=? and s.deleted_at is null and s.recovery_type is null
                """, rs -> {
            Long at = rs.getObject("occurred_ms",Long.class);
            double load = rs.getObject("delta")==null ? rs.getDouble("completed_load")
                    : rs.getDouble("delta") * rs.getDouble("weight") / 100;
            if (load>0) events.add(new Event(at==null ? rs.getTimestamp(1).getTime() : at,
                    "提交进度",load*75/capacity));
        },uid,day);
        Map<String,Double> factors = breaks.isEmpty()? Map.of() : factors(db,uid,day,zone);
        Integer rating = survey==null ? null : (Integer) survey.get("score");
        long ratedAt = survey==null ? Long.MIN_VALUE : ((Number)survey.get("ratedAtMs")).longValue();
        return calculate(events,breaks,rating,ratedAt,factors);
    }

    // Only prior days influence today's estimate. Feedback never enters capacity training.
    private static Map<String,Double> factors(JdbcTemplate db,long uid,LocalDate day,ZoneId zone) {
        Map<String,DoubleSummaryStatistics> samples=new HashMap<>();
        // Older MySQL installations use different collations for the two tables.
        org.springframework.jdbc.core.RowCallbackHandler collect = rs -> {
            double factor=switch(rs.getString(2)){
                case "better" -> 1.2;
                case "same" -> 0.8;
                case "worse" -> 0.6;
                default -> 1;
            };
            samples.computeIfAbsent(rs.getString(1),k->new DoubleSummaryStatistics()).accept(factor);
        };
        db.query("""
                select recovery_type,recovery_feedback from schedule
                where user_id=? and deleted_at is null and status='completed' and recovery_type is not null
                  and recovery_feedback is not null and completed_at>=? and completed_at<?
                """,collect,uid,Timestamp.from(day.minusDays(30).atStartOfDay(zone).toInstant()),
                Timestamp.from(day.atStartOfDay(zone).toInstant()));
        db.query("""
                select recovery_type,recovery_feedback from fatigue_recovery
                where user_id=? and deleted_at is null and recovery_feedback is not null and local_date>=? and local_date<?
                """,collect,uid,day.minusDays(30),day);
        Map<String,Double> factors=new HashMap<>();
        samples.forEach((type,stats)->{if(stats.getCount()>=3)factors.put(type,stats.getAverage());});
        return factors;
    }

    static State calculate(List<Event> work, List<Recovery.Entry> breaks, Integer rating, long ratedAt,
                           Map<String,Double> factors) {
        List<Event> timeline=new ArrayList<>(work);
        double decay=1;
        int available=25, unplaced=0;
        boolean slept=false;
        // Calculate the whole day's allowance first. Re-rating must not reset it.
        for (var row: breaks.stream().filter(e->e.occurredAt()!=null)
                .sorted(Comparator.comparing(Recovery.Entry::occurredAt)).toList()) {
            String type="nap".equals(row.type()) && row.minutes()>60 ? "sleep" : row.type();
            if ("sleep".equals(type)){
                if(slept)continue;
                slept=true;
            }
            int relief=Math.min(available,(int)Math.round(benefit(type,row.minutes())*decay*factors.getOrDefault(type,1.0)));
            available-=relief;
            decay*=0.6;
            timeline.add(new Event(row.occurredAt(),Recovery.label(type),-relief));
        }
        for (var row:breaks) if(row.occurredAt()==null)unplaced++;
        timeline.sort(Comparator.comparingLong(Event::at));
        double score=rating==null?0:rating;
        int gained=0,applied=0,last=0;
        String reason=rating==null?"":"自评";
        Long lastAt=rating==null?null:ratedAt;
        for (var event:timeline) {
            if (event.at()<=ratedAt)continue;
            int before=(int)Math.round(score);
            score=Math.max(0,Math.min(100,score+event.points()));
            last=(int)Math.round(score)-before;
            if(last>0)gained+=last;
            else applied-=last;
            reason=event.reason();
            lastAt=event.at();
        }
        return new State((int)Math.round(score),rating,gained,applied,25-available,reason,last,lastAt,unplaced);
    }

    // Provisional planning curves. Unspecified duration gets the conservative 5-minute estimate.
    private static double benefit(String type,int minutes) {
        double m=minutes<=0?5:minutes;
        return switch(type){
            case "walk_stretch" -> Math.min(10,7*Math.sqrt(m/30));
            case "nap" -> Math.min(15,12*Math.sqrt(m/30));
            case "exercise" -> Math.min(10,8*Math.sqrt(m/30));
            case "sleep" -> Math.min(18,12*Math.sqrt(m/120));
            case "social_leisure" -> Math.min(7,5*Math.sqrt(m/30));
            default -> Math.min(6,4*Math.sqrt(m/30));
        };
    }
}
