package com.dayliane.community;

import com.dayliane.notification.NotificationService;

import com.dayliane.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class CommunitySocial {
    public record Profile(long id, String name, String bio, int posts, int plans, int followers,
                          int following, boolean followed, boolean mine, int likes, int saves,
                          boolean showChallenges, List<CommunityChallenges.Milestone> milestones) {}
    public record Topic(String name, int count) {}
    public record Person(long id, String name, boolean followed) {}
    private final JdbcTemplate db;
    private final CommunityService community;

    private final CommunityChallenges challenges;
    private final NotificationService notifications;

    public CommunitySocial(JdbcTemplate db, CommunityService community, CommunityChallenges challenges,NotificationService notifications) {
        this.challenges=challenges;
        this.notifications=notifications;
        this.db=db;
        this.community=community;
    }

    public List<Topic> topics(long actor) {
        community.requireEnabled();
        return db.query("""
                select t.topic,count(*) amount from community_topic t join community_post p on p.id=t.post_id
                where
                """ + CommunityService.POST_VISIBLE + """
                group by t.topic order by amount desc,max(p.id) desc,t.topic limit 12
                """,(r,i)->new Topic(r.getString(1),r.getInt(2)),actor,actor);
    }

    static final String AVAILABLE="""
        u.status='active' and u.deleted_at is null and not exists(
            select 1 from community_block b where (b.user_id=? and b.blocked_id=u.id)
                or (b.blocked_id=? and b.user_id=u.id))
        """;

    long userOf(long profile) {
        community.requireEnabled();
        return db.queryForList("select user_id from community_profile where profile_id=?",Long.class,profile)
            .stream().findFirst().orElseThrow(()->new BusinessException(404,"社区主页不可见"));
    }

    public Profile profile(long actor,long author) {
        community.requireEnabled();
        var rows=db.query("""
            select pr.profile_id,u.nickname,coalesce(pr.bio,''),
              (select count(*) from community_post p where p.author_id=u.id and p.state='published'),
              (select count(*) from community_post p where p.author_id=u.id and p.state='published' and p.item_count>0),
              (select count(*) from community_follow f where f.author_id=u.id),
              (select count(*) from community_follow f where f.follower_id=u.id),
              exists(select 1 from community_follow f where f.follower_id=? and f.author_id=u.id),
              (select count(*) from community_reaction r join community_post p on p.id=r.post_id
                where p.author_id=u.id and p.state='published' and r.kind='like'),
              (select count(*) from community_reaction r join community_post p on p.id=r.post_id
                where p.author_id=u.id and p.state='published' and r.kind='save'),
              pr.show_challenges
            from `user` u left join community_profile pr on pr.user_id=u.id
            where u.id=? and
            """+AVAILABLE+"""
            and (u.id=? or exists(select 1 from community_post p where p.author_id=u.id and p.state='published')
              or exists(select 1 from community_follow f where (f.author_id=u.id and f.follower_id=?)
                or (f.follower_id=u.id and f.author_id=?)))
            """,(r,i)->new Profile(r.getLong(1),r.getString(2),r.getString(3),r.getInt(4),r.getInt(5),
                r.getInt(6),r.getInt(7),r.getBoolean(8),actor==author,r.getInt(9),r.getInt(10),r.getBoolean(11),
                actor==author||r.getBoolean(11)?challenges.milestones(author):List.of()),actor,author,actor,actor,actor,actor,actor);
        return rows.stream().findFirst().orElseThrow(()->new BusinessException(404,"社区主页不可见"));
    }

    public List<Person> people(long actor,boolean fans) {
        community.requireEnabled();
        String join=fans?"f.follower_id=u.id and f.author_id=?":"f.author_id=u.id and f.follower_id=?";
        return db.query("""
            select (select profile_id from community_profile where user_id=u.id),u.nickname,exists(select 1 from community_follow g where g.author_id=u.id and g.follower_id=?)
            from community_follow f join `user` u on
            """+join+" where "+AVAILABLE+" order by u.id desc",
            (r,i)->new Person(r.getLong(1),r.getString(2),r.getBoolean(3)),actor,actor,actor,actor);
    }

    public Profile bio(long actor,String text) {
        return bio(actor,text,null);
    }

    @Transactional
    public Profile bio(long actor,String text,Boolean showChallenges) {
        community.requireWriting(actor);
        if(text==null || text.length()>120) throw new BusinessException(400,"简介不能超过 120 字");
        db.update("insert into community_profile(user_id,bio) values(?,?) on duplicate key update bio=?",actor,text.strip(),text.strip());
        if(showChallenges!=null)db.update("update community_profile set show_challenges=? where user_id=?",showChallenges,actor);
        return profile(actor,actor);
    }

    @Transactional
    public void follow(long actor,long author,boolean active) {
        if (actor==author) throw new BusinessException(400,"不能关注自己");
        if (active) {
            community.requireWriting(actor);
            profile(actor,author);
            community.ensureProfile(actor);
            db.update("insert into community_follow(follower_id,author_id) values(?,?) on duplicate key update author_id=?",actor,author,author);
            long profileId=db.queryForObject("select profile_id from community_profile where user_id=?",Long.class,actor);
            notifications.interaction(author,actor,"community_follow",profileId,null);
        } else {
            community.requireEnabled();
            db.update("delete from community_follow where follower_id=? and author_id=?",actor,author);
        }
    }
}
