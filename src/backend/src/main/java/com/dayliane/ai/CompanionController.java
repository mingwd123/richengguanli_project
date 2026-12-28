package com.dayliane.ai;

import com.dayliane.auth.AuthService;
import com.dayliane.common.ApiResponse;
import com.dayliane.common.BusinessException;
import com.dayliane.fatigue.FatigueService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/companion")
public class CompanionController {
    private final AuthService auth;
    private final AiService ai;
    private final FatigueService fatigue;
    private final JdbcTemplate db;

    public CompanionController(AuthService auth, AiService ai, FatigueService fatigue, JdbcTemplate db) {
        this.auth = auth;
        this.ai = ai;
        this.fatigue = fatigue;
        this.db = db;
    }

    public record Look(String name,String coat,String accessory,String personality,String room) {
        public Look(String name,String coat,String accessory) { this(name,coat,accessory,null,null); }
    }
    public record Cat(String name,String coat,String accessory,int days,LocalDate lastVisit,String personality,String room,int xp) {}

    private Cat read(long uid) {
        int bonus = db.queryForObject("""
                select (select count(*) from schedule where user_id=? and status='completed' and deleted_at is null and recovery_type is null)
                + (select count(*) from fatigue_recovery where user_id=? and deleted_at is null)
                + (select count(*) from cat_activity where user_id=? and kind in ('focus','rest'))
                """,Integer.class,uid,uid,uid);
        return db.query("select nickname,coat,accessory,visits,last_visit,personality,room from cat_companion where user_id=?",
                (rs,i)->new Cat(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(4),
                        rs.getObject(5,LocalDate.class),rs.getString(6),rs.getString(7),rs.getInt(4)*5+bonus),uid).stream().findFirst().orElse(new Cat("黛黛","ginger","scarf",0,null,"gentle","classic",bonus));
    }

    @GetMapping
    public ApiResponse<Cat> get(@RequestHeader("Authorization") String token) {
        return ApiResponse.success(read(auth.requireUser(token)));
    }

    @PutMapping
    public ApiResponse<Cat> update(@RequestHeader("Authorization") String token,@RequestBody Look look) {
        long uid = auth.requireUser(token);
        String name = Objects.toString(look.name,"").strip();
        if (name.isBlank() || name.codePointCount(0,name.length())>12 || name.codePoints().anyMatch(Character::isISOControl))
            throw new BusinessException(400,"猫猫名字需要 1 至 12 个字");
        if (look.coat==null || !Set.of("ginger","mist","cocoa","snow").contains(look.coat)
                || look.accessory==null || !Set.of("scarf","bow","flower","crown","none","medal","halo").contains(look.accessory))
            throw new BusinessException(400,"请选择有效的毛色和配饰");
        Cat current = read(uid);
        int days = current.days;
        String personality = Objects.requireNonNullElse(look.personality,current.personality);
        String room = Objects.requireNonNullElse(look.room,current.room);
        if (!Set.of("gentle","lively","aloof","sleepy","disciplined").contains(personality)
                || !Set.of("classic","forest").contains(room)) throw new BusinessException(400,"请选择有效的性格与房间");
        if ("forest".equals(room) && days<30) throw new BusinessException(400,"尚未解锁森林小屋");
        if (("flower".equals(look.accessory) && days<3) || ("crown".equals(look.accessory) && days<7)
                || ("medal".equals(look.accessory) && days<100) || ("halo".equals(look.accessory) && days<365))
            throw new BusinessException(400,"尚未解锁这件配饰");
        db.update("""
                insert into cat_companion(user_id,nickname,coat,accessory,personality,room) values (?,?,?,?,?,?)
                on duplicate key update nickname=?,coat=?,accessory=?,personality=?,room=?
                """,uid,name,look.coat,look.accessory,personality,room,name,look.coat,look.accessory,personality,room);
        return ApiResponse.success(read(uid));
    }

    @Transactional
    @PostMapping("/pet")
    public ApiResponse<Cat> pet(@RequestHeader("Authorization") String token) {
        long uid = auth.requireUser(token);
        LocalDate day = LocalDate.now(ai.userZone(uid));
        // One atomic increment per account day even when two devices interact together.
        db.update("""
                insert into cat_companion(user_id,visits,last_visit) values (?,1,?)
                on duplicate key update visits=visits+case when last_visit is null or last_visit<? then 1 else 0 end,
                last_visit=case when last_visit is null or last_visit<? then ? else last_visit end
                """,uid,day,day,day,day);
        recordActivity(uid,"visit",day.toEpochDay(),day,0);
        return ApiResponse.success(read(uid));
    }

    private void recordActivity(long uid,String kind,long end,LocalDate date,int minutes) {
        db.update("""
                insert into cat_activity(user_id,kind,ended_at,local_date,minutes) values(?,?,?,?,?)
                on duplicate key update minutes=minutes
                """,uid,kind,end,date,minutes);
    }

    public record Round(String kind,long endedAt,int minutes) {}

    @PostMapping("/round")
    public ApiResponse<Boolean> round(@RequestHeader("Authorization") String token,@RequestBody Round round) {
        long uid=auth.requireUser(token);
        Instant now=Instant.now(),end=Instant.ofEpochMilli(round.endedAt);
        if (!("focus".equals(round.kind)||"rest".equals(round.kind)) || round.minutes<1
                || round.minutes>("focus".equals(round.kind)?120:30)
                || end.isBefore(now.minus(Duration.ofDays(30))) || end.isAfter(now.plusSeconds(60)))
            throw new BusinessException(400,"计时记录超出范围");
        recordActivity(uid,round.kind,round.endedAt,end.atZone(ai.userZone(uid)).toLocalDate(),round.minutes);
        return ApiResponse.success(true);
    }

    public static class Page {
        public int completed,focus,rests;
        public Integer score;
        public boolean visited;
    }

    @GetMapping("/diary")
    public ApiResponse<Map<LocalDate,Page>> diary(@RequestHeader("Authorization") String token,
                                                @RequestParam String month) {
        long uid=auth.requireUser(token);
        ZoneId zone=ai.userZone(uid);
        YearMonth ym;
        try { ym=YearMonth.parse(month); }
        catch (DateTimeException ex) { throw new BusinessException(400,"请选择月份"); }
        if (ym.getYear()<2000 || ym.isAfter(YearMonth.now(zone))) throw new BusinessException(400,"请选择有效月份");
        LocalDate from=ym.atDay(1),to=from.plusMonths(1);
        Map<LocalDate,Page> pages=new TreeMap<>();
        java.util.function.Function<LocalDate,Page> page=d->pages.computeIfAbsent(d,k->new Page());
        db.query("""
                select completed_at from schedule where user_id=? and status='completed' and deleted_at is null
                and recovery_type is null and completed_at>=? and completed_at<?
                """,rs->{
            page.apply(rs.getTimestamp(1).toInstant().atZone(zone).toLocalDate()).completed++;
        },uid,Timestamp.from(from.atStartOfDay(zone).toInstant()),Timestamp.from(to.atStartOfDay(zone).toInstant()));
        db.query("select local_date,kind,minutes from cat_activity where user_id=? and local_date>=? and local_date<?",rs->{
            Page p=page.apply(rs.getObject(1,LocalDate.class));
            switch(rs.getString(2)) {
                case "focus" -> p.focus+=rs.getInt(3);
                case "rest" -> p.rests++;
                case "visit" -> p.visited=true;
            }
        },uid,from,to);
        db.query("select local_date from fatigue_recovery where user_id=? and local_date>=? and local_date<? and deleted_at is null",
                rs->{page.apply(rs.getObject(1,LocalDate.class)).rests++;},uid,from,to);
        if (fatigue.trackingEnabledFor(uid)) {
            db.query("select local_date,score from fatigue_survey where user_id=? and local_date>=? and local_date<?",
                    rs->{page.apply(rs.getObject(1,LocalDate.class)).score=rs.getInt(2);},uid,from,to);
        }
        LocalDate last=read(uid).lastVisit;
        if (last!=null && !last.isBefore(from) && last.isBefore(to)) page.apply(last).visited=true;
        return ApiResponse.success(pages);
    }

    @PostMapping("/message")
    public ApiResponse<Map<String,Object>> message(@RequestHeader("Authorization") String token) {
        long uid = auth.requireUser(token);
        var now = ZonedDateTime.now(ai.userZone(uid));
        LocalDate day = now.toLocalDate();
        var facts = new LinkedHashMap<String,Object>();
        facts.put("hour",now.getHour());
        Cat cat=read(uid);
        facts.put("daysTogether",cat.days);
        facts.put("tone",cat.personality);
        facts.put("pendingToday",db.queryForObject("""
                select count(*) from schedule where user_id=? and status='pending' and deleted_at is null
                and recovery_type is null and coalesce(start_time,deadline_time)>=? and coalesce(start_time,deadline_time)<?
                """,Integer.class,uid,Timestamp.from(day.atStartOfDay(now.getZone()).toInstant()),
                Timestamp.from(day.plusDays(1).atStartOfDay(now.getZone()).toInstant())));
        facts.putAll(fatigue.planningSignals(uid));
        if (fatigue.trackingEnabledFor(uid)) {
            db.query("select score from fatigue_survey where user_id=? and local_date=?",rs->{
                int score=rs.getInt(1);
                facts.put("selfRating",score>=70?"high":score>=50?"moderate":"low");
            },uid,day);
        }
        return ApiResponse.success(ai.companionMessage(uid,facts));
    }
}
