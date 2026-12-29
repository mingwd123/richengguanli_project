package com.dayliane.community;

import com.dayliane.common.BusinessException;
import com.dayliane.ticket.TicketRateLimiter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class CommunityMessages {
    public record Contact(long profileId,String name,String preview,String time,boolean unread,boolean mine) {}
    public record Message(long id,String text,String time,boolean mine) {}
    public record History(String name,List<Message> items,boolean more) {}
    private record Peer(long user,String name) {}
    private final JdbcTemplate db;
    private final CommunityService community;
    private final CommunitySocial social;
    private final CommunitySafety safety;
    private final TicketRateLimiter limits;

    public CommunityMessages(JdbcTemplate db,CommunityService community,CommunitySocial social,
                             CommunitySafety safety,TicketRateLimiter limits) {
        this.db=db;
        this.community=community;
        this.social=social;
        this.safety=safety;
        this.limits=limits;
    }

    // Initiation follows the public profile rules. Either participant can reply even
    // if the other person has never published a post.
    private Peer peer(long user,long profile) {
        community.requireEnabled();
        var target=db.query("""
            select u.id,u.nickname,exists(select 1 from community_message m where
              (m.sender_id=? and m.recipient_id=u.id) or (m.recipient_id=? and m.sender_id=u.id)) contacted
            from community_profile pr join `user` u on u.id=pr.user_id where pr.profile_id=? and u.id<>? and
            """+CommunitySocial.AVAILABLE,(r,i)->{
                long id=r.getLong(1);
                if(!r.getBoolean(3))social.profile(user,id);
                return new Peer(id,r.getString(2));
            },user,user,profile,user,user,user);
        return target.stream().findFirst().orElseThrow(()->new BusinessException(404,"当前无法与该用户私信"));
    }

    public List<Contact> contacts(long user) {
        community.requireEnabled();
        return db.query("""
            select pr.profile_id,u.nickname,left(m.content,80),m.created_at,
              exists(select 1 from notification n where n.user_id=? and n.related_type='community_dm'
                and n.community_actor_id=u.id and n.is_read=false and n.deleted_at is null),
              m.sender_id=?
            from (
              select case when sender_id=? then recipient_id else sender_id end peer_id,max(id) latest
              from community_message where sender_id=? or recipient_id=? group by peer_id
            ) recent
            join community_message m on m.id=recent.latest
            join `user` u on u.id=recent.peer_id join community_profile pr on pr.user_id=u.id
            where
            """+CommunitySocial.AVAILABLE+" order by m.id desc",
            (r,i)->new Contact(r.getLong(1),r.getString(2),r.getString(3),
                r.getTimestamp(4).toInstant().toString(),r.getBoolean(5),r.getBoolean(6)),
            user,user,user,user,user,user,user);
    }

    public History history(long user,long profile,Long before,Long after) {
        var peer=peer(user,profile);
        if(before!=null&&after!=null)throw new BusinessException(400,"查询方向无效");
        boolean forward=after!=null;
        var rows=db.query("""
            select id,sender_id,content,created_at from community_message
            where ((sender_id=? and recipient_id=?) or (sender_id=? and recipient_id=?))
            """+(forward?" and id>? order by id asc":" and id<? order by id desc")+" limit 41",
            (r,i)->new Message(r.getLong(1),r.getString(3),r.getTimestamp(4).toInstant().toString(),r.getLong(2)==user),
            user,peer.user,peer.user,user,forward?after:before==null?Long.MAX_VALUE:before);
        boolean more=rows.size()>40;
        if(more)rows.remove(40);
        if(!forward)Collections.reverse(rows);
        return new History(peer.name,rows,more);
    }

    @Transactional
    public Message send(long user,long profile,String body) {
        community.requireWriting(user);
        String text=CommunityService.field(body,1000);
        var peer=peer(user,profile);
        limits.checkAndRecord(user,"community_dm",30,500);
        community.ensureProfile(user);
        long sender=db.queryForObject("select profile_id from community_profile where user_id=?",Long.class,user);
        var key=new GeneratedKeyHolder();
        db.update(conn->{
            var ps=conn.prepareStatement("insert into community_message(sender_id,recipient_id,content) values(?,?,?)",
                new String[]{"id"});
            ps.setLong(1,user);
            ps.setLong(2,peer.user);
            ps.setString(3,text);
            return ps;
        },key);
        long id=Objects.requireNonNull(key.getKey()).longValue();
        // Keep one generic notification per conversation. No private text in notification payloads.
        db.update("""
            insert into notification(user_id,type,title,content,related_type,related_id,community_actor_id,
              community_event_key,target_route,is_read,data_revision)
            values(?,'community','收到新私信','进入社区私信查看','community_dm',?,?,?,?,false,?)
            on duplicate key update is_read=false,read_at=null,deleted_at=null,created_at=utc_timestamp(),data_revision=?
            """,peer.user,sender,user,"dm:"+user+":"+peer.user,"/community?dm="+sender,id,id);
        return db.queryForObject("select created_at from community_message where id=?",
            (r,i)->new Message(id,text,r.getTimestamp(1).toInstant().toString(),true),id);
    }

    @Transactional
    public void read(long user,long profile,long through) {
        var peer=peer(user,profile);
        db.update("""
            update notification set is_read=true,read_at=utc_timestamp()
            where user_id=? and community_actor_id=? and related_type='community_dm' and is_read=false
              and data_revision<=? and deleted_at is null
            """,user,peer.user,through);
    }

    @Transactional
    public void block(long user,long profile) {
        safety.blockAuthor(user,peer(user,profile).user);
    }
}
