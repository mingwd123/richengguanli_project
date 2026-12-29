package com.dayliane.community;

import com.dayliane.common.BusinessException;
import com.dayliane.schedule.ScheduleService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;
import java.util.stream.IntStream;

@Service
public class CommunityChallenges {
    public record Challenge(int id,String title,String topic,String description,String badge,
                            int goal,int minutes,int level,String time) {
        // Import IDs at or below -10001 are reserved for recurring challenge plans.
        public long planId() { return -10000L-id; }
        List<CommunityService.Item> items() {
            return IntStream.rangeClosed(1,Math.min(7,goal))
                .mapToObj(day->new CommunityService.Item(title,day,time,minutes,level)).toList();
        }
    }
    private static final List<Challenge> CATALOG=List.of(
        new Challenge(1,"每天读几页","一起阅读","翻开一本喜欢的书，读完记下一句触动你的话。","书页收藏家",21,20,2,"20:00"),
        new Challenge(2,"专注一小步","专注一小步","关掉干扰，只做今天最重要的一件事。","专注新星",7,25,3,"09:00"),
        new Challenge(3,"桌面焕新","桌面焕新","每天整理一个小区域，给桌面留一点空白。","整理小能手",3,10,1,"18:30"),
        new Challenge(4,"晨间随笔","晨间随笔","写三行小事，给今天留一段自己的时间。","晨光记录员",14,10,1,"08:00"),
        new Challenge(5,"学一点新知识","每日新知","学一个新概念，再用自己的话讲一遍。","好奇探索家",30,30,3,"19:00"),
        new Challenge(6,"睡前回顾","今天完成了什么","记下一件完成的事，想好明天的第一步。","星夜观察员",7,10,1,"21:00"),
        new Challenge(7,"今天先做一件事","今天先做一件事","选一件拖了很久的小事，花五分钟迈出第一步。","行动第一步",1,5,1,"19:30")
    );
    public record Entry(LocalDate day,String note,String source) {}
    public record Status(Challenge challenge,String state,LocalDate joined,int participants,List<Entry> entries,
                         List<LocalDate> scheduled,Set<LocalDate> completed,long planId,List<CommunityService.Item> items) {}
    public record Board(LocalDate today,String timezone,List<Status> challenges) {}
    public record Check(LocalDate day,String note,boolean fromSchedule) {}
    private record Member(String state,LocalDate joined) {}
    private record Linked(LocalDate scheduled,LocalDate completed) {}

    private final CommunityService community;
    private final JdbcTemplate db;
    private final ScheduleService schedules;
    public CommunityChallenges(CommunityService community,JdbcTemplate db,ScheduleService schedules) {
        this.community=community;
        this.db=db;
        this.schedules=schedules;
    }

    private Challenge find(long id) {
        return CATALOG.stream().filter(c->c.id==id).findFirst()
            .orElseThrow(()->new BusinessException(404,"挑战不存在"));
    }

    private Member member(long user,int id,boolean lock) {
        return db.query("select state,joined_on from community_challenge_member where user_id=? and challenge_id=?"
            +(lock?" for update":""),(rs,i)->new Member(rs.getString(1),rs.getDate(2).toLocalDate()),user,id)
            .stream().findFirst().orElse(new Member("none",null));
    }

    private List<Entry> entries(long user,int id) {
        return db.query("""
            select local_day,note,source from community_checkin
            where user_id=? and challenge_id=? order by local_day desc
            """,(rs,i)->new Entry(rs.getDate(1).toLocalDate(),rs.getString(2),rs.getString(3)),user,id);
    }

    private List<Linked> linked(long user,int id,ZoneId zone) {
        return db.query("""
            select coalesce(s.start_time,s.deadline_time),case when s.status='completed' then s.completed_at end
            from community_challenge_schedule l join schedule s on s.id=l.schedule_id and s.user_id=l.user_id
            where l.user_id=? and l.challenge_id=? and s.deleted_at is null and s.status<>'cancelled'
            order by 1
            """,(rs,i)->new Linked(rs.getTimestamp(1).toInstant().atZone(zone).toLocalDate(),
                rs.getTimestamp(2)==null?null:rs.getTimestamp(2).toInstant().atZone(zone).toLocalDate()),user,id);
    }

    public record Milestone(int id,String title,String badge,int goal,int days,boolean paused) {}

    // Only the public challenge description and aggregate progress can leave the personal board.
    List<Milestone> milestones(long user) {
        return db.query("""
            select m.challenge_id,m.state,count(c.local_day)
            from community_challenge_member m left join community_checkin c
              on c.user_id=m.user_id and c.challenge_id=m.challenge_id
            where m.user_id=? and m.state<>'left'
            group by m.challenge_id,m.state order by m.challenge_id
            """,(rs,i)->{
                Challenge c=find(rs.getInt(1));
                return new Milestone(c.id,c.title,c.badge,c.goal,rs.getInt(3),"paused".equals(rs.getString(2)));
            },user);
    }

    public Board board(long user) {
        community.requireEnabled();
        ZoneId zone=schedules.userZone(user);
        LocalDate today=LocalDate.now(zone);
        Map<Integer,Integer> counts=new HashMap<>();
        db.query("select challenge_id,count(*) from community_challenge_member where state<>'left' group by challenge_id",
            (org.springframework.jdbc.core.RowCallbackHandler) rs->{counts.put(rs.getInt(1),rs.getInt(2));});
        var cards=new ArrayList<Status>();
        for(var c:CATALOG) {
            var m=member(user,c.id,false);
            List<Entry> logs=m.joined==null?List.of():entries(user,c.id);
            List<Linked> links=m.joined==null?List.of():linked(user,c.id,zone);
            var days=new ArrayList<LocalDate>();
            var done=new TreeSet<LocalDate>();
            for(var l:links) {
                if(!l.scheduled.isBefore(today)) days.add(l.scheduled);
                if(l.completed!=null&&!l.completed.isBefore(today.minusDays(1))) done.add(l.completed);
            }
            cards.add(new Status(c,m.state,m.joined,counts.getOrDefault(c.id,0),logs,days,done,c.planId(),c.items()));
        }
        return new Board(today,zone.getId(),cards);
    }

    @Transactional
    public void change(long user,int id,String action) {
        community.requireEnabled();
        var c=find(id);
        if("join".equals(action)) {
            db.update("""
                insert into community_challenge_member(user_id,challenge_id,joined_on,state)
                values(?,?,?,'active') on duplicate key update state=case when state='left' then 'active' else state end
                """,user,id,LocalDate.now(schedules.userZone(user)));
            return;
        }
        Member m=member(user,id,true);
        String next=switch(action) {
            case "pause" -> "active".equals(m.state)?"paused":null;
            case "resume" -> "paused".equals(m.state)?"active":null;
            case "leave" -> Set.of("active","paused").contains(m.state)?"left":null;
            default -> null;
        };
        if(next==null||entries(user,id).size()>=c.goal) throw new BusinessException(409,"挑战状态已变化，请刷新");
        db.update("update community_challenge_member set state=? where user_id=? and challenge_id=?",next,user,id);
    }

    @Transactional
    public void check(long user,int id,Check input,boolean remove) {
        community.requireEnabled();
        var c=find(id);
        var m=member(user,id,true);
        ZoneId zone=schedules.userZone(user);
        LocalDate today=LocalDate.now(zone);
        if(!"active".equals(m.state)) throw new BusinessException(409,"请先加入或继续挑战");
        LocalDate day=input.day;
        if(day==null||day.isBefore(m.joined)||day.isBefore(today.minusDays(1))||day.isAfter(today))
            throw new BusinessException(400,"只能记录加入后的今天或昨天");
        if(remove) {
            db.update("delete from community_checkin where user_id=? and challenge_id=? and local_day=?",user,id,day);
            return;
        }
        var logs=entries(user,id);
        if(logs.stream().anyMatch(e->e.day.equals(day))) return;
        if(logs.size()>=c.goal) throw new BusinessException(409,"挑战已完成");
        String note=Objects.toString(input.note,"").strip();
        if(note.length()>240) throw new BusinessException(400,"心得请控制在 240 字以内");
        if(input.fromSchedule&&linked(user,id,zone).stream().noneMatch(l->day.equals(l.completed)))
            throw new BusinessException(409,"未找到这一天已完成的关联日程，请刷新或手动打卡");
        db.update("insert into community_checkin(user_id,challenge_id,local_day,note,source) values(?,?,?,?,?)",
            user,id,day,note,input.fromSchedule?"schedule":"manual");
    }

    static boolean isPlan(long key) { return key < -10000; }
    String planTitle(long key) { return "挑战 · "+find(-10000L-key).title; }

    List<CommunityService.Item> plan(long user,long key,boolean lock) {
        community.requireEnabled();
        Challenge c=find(-10000L-key);
        if(!"active".equals(member(user,c.id,lock).state)||entries(user,c.id).size()>=c.goal)
            throw new BusinessException(409,"请先加入或继续未完成的挑战");
        return c.items();
    }

    void verifyDays(long user,long key,ZoneId zone,Set<LocalDate> days) {
        Challenge c=find(-10000L-key);
        var logs=entries(user,c.id);
        if(days.size()>c.goal-logs.size()) throw new BusinessException(400,"勾选天数超过剩余目标，请减少选择");
        if(Collections.min(days).isBefore(LocalDate.now(zone))) throw new BusinessException(400,"挑战日程不能安排到过去的日期");
        if(linked(user,c.id,zone).stream().anyMatch(l->days.contains(l.scheduled))
            ||logs.stream().anyMatch(e->days.contains(e.day)))
            throw new BusinessException(409,"所选日期已有挑战日程或打卡，请更换日期或取消勾选");
    }

    void link(long user,long key,long schedule) {
        db.update("insert into community_challenge_schedule(schedule_id,user_id,challenge_id) values(?,?,?)",
            schedule,user,find(-10000L-key).id);
    }
}
