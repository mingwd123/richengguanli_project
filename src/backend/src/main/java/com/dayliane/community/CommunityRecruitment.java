package com.dayliane.community;

import com.dayliane.common.BusinessException;
import com.dayliane.common.PermissionService;
import com.dayliane.notification.NotificationService;
import com.dayliane.team.TeamService;
import com.dayliane.team.TeamSettingService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class CommunityRecruitment {
    public record Draft(long teamId,String title,String description,int capacity) {}
    public record Team(long id,String name,boolean recruiting) {}
    public record Application(long id,String nickname,String message,String state,String createdAt) {}
    public record Listing(long id,String teamName,Long teamId,String title,String description,int capacity,
                          int admitted,boolean accepting,boolean manager,String state,String message,
                          List<Application> applications) {}
    public record Board(List<Team> teams,List<Listing> items,boolean more) {}
    private record Campaign(long teamId,String title) {}

    private final JdbcTemplate db;
    private final CommunityService community;
    private final TeamSettingService setting;
    private final TeamService teams;
    private final PermissionService permissions;
    private final NotificationService notices;

    public CommunityRecruitment(JdbcTemplate db,CommunityService community,TeamSettingService setting,
                                TeamService teams,PermissionService permissions,NotificationService notices) {
        this.db=db;
        this.community=community;
        this.setting=setting;
        this.teams=teams;
        this.permissions=permissions;
        this.notices=notices;
    }

    private void checkEnabled() {
        community.requireEnabled();
        if(!setting.isEnabled()) throw new BusinessException(503,"团队功能暂未开放");
    }

    // Exclude applicants with a block in either direction with a current team manager.
    private static String available(String viewer,String team) {
        return """
             not exists(select 1 from team_member mgr join community_block b on
                (mgr.user_id=b.user_id and b.blocked_id=%s) or (mgr.user_id=b.blocked_id and b.user_id=%s)
                where mgr.team_id=%s and mgr.status='active' and mgr.role in ('owner','admin'))
             """.formatted(viewer,viewer,team);
    }

    public Board board(long actor,String view,int page,String keyword) {
        checkEnabled();
        if(page<1||page>10000||keyword.length()>60)throw new BusinessException(400,"请检查分页或关键词");
        String filter=switch(view) {
            case "discover" -> "r.accepting=true and (m.user_id is not null or "+available("u.id","t.id")+")";
            case "mine" -> "a.id is not null";
            case "manage" -> "m.role in ('owner','admin')";
            default -> throw new BusinessException(400,"未知招募栏目");
        };
        var managed=db.query("""
            select t.id,t.name,exists(select 1 from community_recruitment r where r.team_id=t.id and r.accepting=true)
            from team t join team_member m on m.team_id=t.id and m.user_id=? and m.status='active'
            where t.status='active' and t.deleted_at is null and m.role in ('owner','admin') order by t.id desc
            """,(r,i)->new Team(r.getLong(1),r.getString(2),r.getBoolean(3)),actor);
        String search="%"+keyword.strip()+"%";
        var rows=db.query("""
            select r.*,t.name,m.role,a.state,a.message
            from community_recruitment r join team t on t.id=r.team_id
            join `user` u on u.id=?
            left join team_member m on m.team_id=t.id and m.user_id=u.id and m.status='active'
            left join community_application a on a.recruitment_id=r.id and a.applicant_id=u.id
            where t.status='active' and t.deleted_at is null and (t.name like ? or r.title like ? or r.description like ?) and
            """+filter+" order by r.accepting desc,r.id desc limit 13 offset ?",(r,i)->{
                long id=r.getLong("id");
                String role=r.getString("role");
                boolean manager="owner".equals(role)||"admin".equals(role);
                return new Listing(id,r.getString("name"),role==null?null:r.getLong("team_id"),
                    r.getString("title"),r.getString("description"),r.getInt("capacity"),r.getInt("admitted"),
                    r.getBoolean("accepting"),manager,r.getString("state"),r.getString("message"),
                    manager&&view.equals("manage")?applications(id):List.of());
            },actor,search,search,search,(page-1)*12);
        return new Board(managed,rows.stream().limit(12).toList(),rows.size()>12);
    }

    private List<Application> applications(long id) {
        return db.query("""
            select a.id,u.nickname,a.message,a.state,a.created_at from community_application a
            join community_recruitment r on r.id=a.recruitment_id
            join `user` u on u.id=a.applicant_id and u.status='active' and u.deleted_at is null
            where r.id=? and a.state<>'withdrawn' and
            """+available("a.applicant_id","r.team_id")+" order by case when a.state='pending' then 0 else 1 end,a.id desc",
            (r,i)->new Application(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),
                r.getTimestamp(5).toInstant().toString()),id);
    }

    private void lockTeam(long team) {
        if(db.queryForList("select id from team where id=? and status='active' and deleted_at is null for update",
                Long.class,team).isEmpty())throw new BusinessException(404,"团队不存在或已停用");
    }

    private Campaign lock(long id) {
        checkEnabled();
        var campaign=db.query("select team_id,title from community_recruitment where id=?",
            (r,i)->new Campaign(r.getLong(1),r.getString(2)),id).stream().findFirst()
            .orElseThrow(()->new BusinessException(404,"招募不存在"));
        lockTeam(campaign.teamId);
        if(db.queryForList("select id from community_recruitment where id=? and accepting=true and admitted<capacity for update",
                Long.class,id).isEmpty())throw new BusinessException(409,"本次招募已结束，请刷新");
        return campaign;
    }

    private void manager(long team,long actor) {
        if(db.queryForList("""
            select id from team_member where team_id=? and user_id=? and role in ('owner','admin')
            and status='active' for update
            """,Long.class,team,actor).isEmpty())throw new BusinessException(403,"仅团队所有者或管理员可管理招募");
    }

    private void eligible(long team,long user) {
        if(permissions.isActiveMember(team,user)) throw new BusinessException(409,"已是团队成员");
        if(db.queryForList("select u.id from `user` u where u.id=? and u.deleted_at is null and u.status='active' and "
            +available("u.id","?"),Long.class,user,team).isEmpty())throw new BusinessException(403,"当前无法申请加入该团队");
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void publish(long actor,Draft draft) {
        checkEnabled();
        community.requireWriting(actor);
        if(draft.capacity<1||draft.capacity>50)throw new BusinessException(400,"每次可招募 1 至 50 人");
        lockTeam(draft.teamId);
        manager(draft.teamId,actor);
        if(db.queryForObject("select count(*) from community_recruitment where team_id=? and accepting=true",
            Integer.class,draft.teamId)>0)throw new BusinessException(409,"该团队已有进行中的招募");
        String title=CommunityService.field(draft.title,60);
        String description=CommunityService.field(draft.description,600);
        String invite=db.queryForObject("select invite_code from team where id=?",String.class,draft.teamId);
        if((title+" "+description).toUpperCase(Locale.ROOT).contains(invite.toUpperCase(Locale.ROOT)))
            throw new BusinessException(400,"请从公开招募中移除团队邀请码");
        db.update("insert into community_recruitment(team_id,publisher_id,title,description,capacity) values(?,?,?,?,?)",
            draft.teamId,actor,title,description,draft.capacity);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void apply(long actor,long id,String note) {
        community.requireWriting(actor);
        var campaign=lock(id);
        eligible(campaign.teamId,actor);
        String message=CommunityService.field(note,240);
        var previous=db.queryForList("select state from community_application where recruitment_id=? and applicant_id=?",
            String.class,id,actor);
        if(!previous.isEmpty()){
            if(!previous.get(0).equals("withdrawn"))throw new BusinessException(409,"本轮已申请过，请查看我的申请");
            // A stale review screen must not approve a different application after resubmission.
            db.update("delete from community_application where recruitment_id=? and applicant_id=? and state='withdrawn'",id,actor);
        }
        db.update("insert into community_application(recruitment_id,applicant_id,message) values(?,?,?)",id,actor,message);
        long application=db.queryForObject("select id from community_application where recruitment_id=? and applicant_id=?",
            Long.class,id,actor);
        for(long user:db.queryForList("""
            select user_id from team_member where team_id=? and role in ('owner','admin') and status='active'
            """,Long.class,campaign.teamId)){
            notices.createNotification(user,"community","收到新的入队申请",campaign.title,
                "recruit_request",application,null,null,"/community?recruit=manage",0L);
        }
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void withdraw(long actor,long id) {
        lock(id);
        if(db.update("update community_application set state='withdrawn',message='' where recruitment_id=? and applicant_id=? and state='pending'",
            id,actor)!=1)throw new BusinessException(409,"只能撤回本人待审批的申请");
        db.update("""
            update notification set deleted_at=utc_timestamp() where related_type='recruit_request'
            and related_id=(select id from community_application where recruitment_id=? and applicant_id=?)
            """,id,actor);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void review(long actor,long id,long application,String decision) {
        var campaign=lock(id);
        manager(campaign.teamId,actor);
        if(!Set.of("approve","reject").contains(decision))throw new BusinessException(400,"请选择通过或拒绝");
        long applicant=db.queryForList("""
            select applicant_id from community_application where id=? and recruitment_id=? and state='pending' for update
            """,Long.class,application,id).stream().findFirst()
            .orElseThrow(()->new BusinessException(409,"申请已处理或已撤回"));
        eligible(campaign.teamId,applicant);
        boolean approve=decision.equals("approve");
        if(approve) {
            teams.admitApplicant(campaign.teamId,applicant,actor);
            db.update("update community_recruitment set admitted=admitted+1 where id=?",id);
        }
        db.update("update community_application set state=?,reviewer_id=?,reviewed_at=utc_timestamp() where id=?",
            approve?"approved":"rejected",actor,application);
        result(applicant,application,campaign,approve?"入队申请已通过":"入队申请未通过");
        if(approve && db.queryForObject("select admitted=capacity from community_recruitment where id=?",Boolean.class,id))
            finish(id,campaign);
    }

    private void result(long user,long application,Campaign campaign,String title) {
        notices.createNotification(user,"community",title,campaign.title,"recruit_result",application,
            null,null,"/community?recruit=mine",0L);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void close(long actor,long id) {
        var campaign=lock(id);
        manager(campaign.teamId,actor);
        finish(id,campaign);
    }

    private void finish(long id,Campaign campaign) {
        db.update("update community_recruitment set accepting=false where id=?",id);
        var pending=db.query("select id,applicant_id from community_application where recruitment_id=? and state='pending'",
                (r,i)->new long[]{r.getLong(1),r.getLong(2)},id);
        db.update("update community_application set state='closed',reviewed_at=utc_timestamp() where recruitment_id=? and state='pending'",id);
        for(var entry:pending)result(entry[1],entry[0],campaign,"本轮招募已结束");
    }
}
