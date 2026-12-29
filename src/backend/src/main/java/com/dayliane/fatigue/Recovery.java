package com.dayliane.fatigue;

import com.dayliane.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Recovery is an independent estimate. It never modifies training or load snapshots. */
public final class Recovery {
    private Recovery() {}
    public record Activity(String code, String label, double points) {}
    private static final List<Activity> TYPES = List.of(
        new Activity("walk_stretch", "散步拉伸", .3), new Activity("nap", "小睡", .3),
        new Activity("exercise", "适度运动", .6), new Activity("sleep", "睡眠", .5),
        new Activity("social_leisure", "社交娱乐", .2), new Activity("other", "其他放松", .1));
    private static final double DECAY = .6, LIMIT = 1.5;

    public static String type(Object raw) {
        if (raw == null || "".equals(raw)) return null;
        return TYPES.stream().filter(a -> a.code().equals(raw)).findFirst()
                .orElseThrow(() -> new BusinessException(400, "未知恢复类型")).code();
    }
    public static String label(String code) {
        return TYPES.stream().filter(a -> a.code().equals(code)).findFirst().orElseThrow().label();
    }
    static Map<String,Object> dictionary() {
        return Map.of("types", TYPES, "decay", DECAY, "limit", LIMIT);
    }

    public record Entry(long id, String source, LocalDate localDate, String type, int minutes, long recordedAt, Long occurredAt, String feedback) {}
    static List<Entry> entries(JdbcTemplate db, long user, ZoneId zone, LocalDate from, LocalDate to) {
        List<Entry> rows = db.query("""
            select id,recovery_type,expected_minutes,completed_at,recovery_feedback from schedule
            where user_id=? and recovery_type is not null and deleted_at is null and status='completed'
            and completed_at>=? and completed_at<?
            """, (rs,i) -> {
                var instant = rs.getTimestamp("completed_at").toInstant();
                return new Entry(rs.getLong("id"),"schedule",instant.atZone(zone).toLocalDate(),
                    rs.getString("recovery_type"),rs.getInt("expected_minutes"),instant.toEpochMilli(),instant.toEpochMilli(),rs.getString("recovery_feedback"));
            },user,Timestamp.from(from.atStartOfDay(zone).toInstant()),Timestamp.from(to.plusDays(1).atStartOfDay(zone).toInstant()));
        rows.addAll(db.query("""
            select * from fatigue_recovery where user_id=? and deleted_at is null and local_date between ? and ?
            """,(rs,i) -> new Entry(rs.getLong("id"),"manual",rs.getDate("local_date").toLocalDate(),
                rs.getString("recovery_type"),rs.getInt("minutes"),rs.getTimestamp("created_at").getTime(),rs.getObject("occurred_ms",Long.class),rs.getString("recovery_feedback")), user,from,to));
        rows.sort(Comparator.comparingLong(Entry::recordedAt).thenComparing(Entry::source).thenComparingLong(Entry::id));
        return rows;
    }

    static BigDecimal load(List<Entry> rows) {
        boolean slept = false;
        double points = 0, multiplier = 1;
        for (Entry row : rows) {
            String code = row.type().equals("nap") && row.minutes()>60 ? "sleep" : row.type();
            if (code.equals("sleep")) {
                if (slept) continue;
                slept = true;
            }
            Activity activity = TYPES.stream().filter(a -> a.code().equals(code)).findFirst().orElseThrow();
            points += multiplier * activity.points();
            multiplier *= DECAY;
        }
        return BigDecimal.valueOf(Math.min(points,LIMIT)).setScale(2,RoundingMode.HALF_UP);
    }
}
