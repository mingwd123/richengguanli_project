package com.dayliane.community;

import com.dayliane.common.BusinessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class CommunityFolders {
    public record Folder(long id,String name,int count) {}
    private final CommunityService community;
    private final JdbcTemplate db;

    public CommunityFolders(CommunityService community,JdbcTemplate db) {
        this.community=community;
        this.db=db;
    }

    public List<Folder> list(long user) {
        community.requireEnabled();
        Map<Long,Integer> counts=new HashMap<>();
        db.query("""
            select coalesce(s.folder_id,0),count(*) from community_reaction s join community_post p on p.id=s.post_id
            where s.kind='save' and s.user_id=? and
            """+CommunityService.POST_VISIBLE+" group by s.folder_id",
            (org.springframework.jdbc.core.RowCallbackHandler) r->counts.put(r.getLong(1),r.getInt(2)),user,user,user);
        var result=new ArrayList<Folder>();
        result.add(new Folder(0,"未分类",counts.getOrDefault(0L,0)));
        result.addAll(db.query("select id,name from community_folder where user_id=? order by id",
            (r,i)->new Folder(r.getLong(1),r.getString(2),counts.getOrDefault(r.getLong(1),0)),user));
        return result;
    }

    private void lock(long user,long id) {
        if(db.queryForList("select id from community_folder where id=? and user_id=? for update",
                Long.class,id,user).isEmpty())throw new BusinessException(404,"找不到该收藏夹");
    }

    @Transactional
    public long save(long user,Long id,String text) {
        community.requireEnabled();
        String name=CommunityService.field(text,24);
        if(Set.of("全部","全部收藏","未分类").contains(name))throw new BusinessException(400,"请换一个收藏夹名称");
        try {
            if(id!=null) {
                lock(user,id);
                db.update("update community_folder set name=? where id=? and user_id=?",name,id,user);
                return id;
            }
            var key=new GeneratedKeyHolder();
            db.update(conn->{
                var ps=conn.prepareStatement("insert into community_folder(user_id,name) values(?,?)",new String[]{"id"});
                ps.setLong(1,user);
                ps.setString(2,name);
                return ps;
            },key);
            return Objects.requireNonNull(key.getKey()).longValue();
        }catch(DuplicateKeyException ex){
            throw new BusinessException(409,"已有同名收藏夹");
        }
    }

    @Transactional
    public void remove(long user,long id) {
        community.requireEnabled();
        lock(user,id);
        db.update("update community_reaction set folder_id=null where user_id=? and kind='save' and folder_id=?",user,id);
        db.update("delete from community_folder where id=? and user_id=?",id,user);
    }

    @Transactional
    public void move(long user,long post,long folder) {
        community.visibleItems(user,post,true);
        if(folder!=0)lock(user,folder);
        if(db.update("update community_reaction set folder_id=? where user_id=? and kind='save' and post_id=?",
                folder==0?null:folder,user,post)==0)throw new BusinessException(409,"请先收藏该帖子");
    }
}
