package com.dayliane.community;

import com.dayliane.common.BusinessException;
import com.dayliane.notification.NotificationService;
import com.dayliane.ticket.TicketRateLimiter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class CommunityService {
    public record Item(String title, int day, String time, int minutes, int level) {}
    public record Draft(String title, String content, String category, List<Item> items, String image,
                        String kind, List<String> topics, List<String> images) {
        public Draft(String title,String content,String category,List<Item> items,String image) {
            this(title,content,category,items,image,null,null,null);
        }
        public Draft(String title, String content, String category, List<Item> items) {
            this(title, content, category, items, null);
        }
    }
    public record Edit(String title, String content, String category, int revision, String image,
                       String kind, List<String> topics, List<String> images) {
        public Edit(String title,String content,String category,int revision,String image) {
            this(title,content,category,revision,image,null,null,null);
        }
    }
    public record Post(long id, String title, String content, String category, String author, String createdAt,
                       boolean mine, String state, List<Item> items, int likes, boolean liked,
                       boolean saved, int comments, int revision, boolean hasImage, boolean featured,
                       String imageState, String imageNote, int imageCount, long profileId,
                       boolean following, String kind, List<String> topics, boolean pinned, Long acceptedComment, Long folderId) {}
    public record Comment(long id, String author, String content, String createdAt, boolean mine,
                          Long replyTo, String replyAuthor, boolean hidden) {}
    public record Page<T>(List<T> items, boolean more) {}

    private static final Set<String> CATEGORIES = Set.of("学习备考", "工作效率", "生活日常", "运动健身", "习惯养成",
            "时间管理", "疲劳与休息", "经验交流", "求助问答", "其他");
    private static final String POST_QUERY = """
            select p.*, pr.profile_id, u.nickname, img.review_state, img.review_note,
              case when pr.pinned_post=p.id then 1 else 0 end is_pinned,
              (select a.id from community_comment a join `user` au on au.id=a.author_id where a.post_id=p.id
                and a.id=p.accepted_comment and a.hidden=false and au.deleted_at is null and au.status='active'
                and not exists(select 1 from community_block b where (b.user_id=? and b.blocked_id=a.author_id)
                   or (b.user_id=a.author_id and b.blocked_id=?))) visible_answer,
              (select count(*) from community_photo ph where ph.post_id=p.id) photo_count,
              exists(select 1 from community_follow f where f.follower_id=? and f.author_id=p.author_id) is_following,
              (select count(*) from community_reaction r where r.post_id=p.id and r.kind='save') saves,
              (select count(*) from community_reaction r where r.post_id=p.id and r.kind='like') likes,
              exists(select 1 from community_reaction r where r.post_id=p.id and r.kind='like' and r.user_id=?) liked,
              exists(select 1 from community_reaction r where r.post_id=p.id and r.kind='save' and r.user_id=?) saved,
              (select r.folder_id from community_reaction r where r.post_id=p.id and r.kind='save' and r.user_id=?) saved_folder,
              (select count(*) from community_comment c join `user` cu on cu.id=c.author_id
               where c.post_id=p.id and cu.deleted_at is null and cu.status='active' and c.hidden=false
               and not exists(select 1 from community_block b where (b.user_id=? and b.blocked_id=c.author_id)
                       or (b.user_id=c.author_id and b.blocked_id=?))) comments
            from community_post p join `user` u on u.id=p.author_id
            left join community_profile pr on pr.user_id=p.author_id
            left join community_image img on img.post_id=p.id
            """;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TicketRateLimiter limits;
    private final NotificationService notifications;
    static final String POST_VISIBLE = """
             p.state='published' and exists(select 1 from `user` u where u.id=p.author_id and u.status='active' and u.deleted_at is null)
             and not exists(select 1 from community_block b where (b.user_id=? and b.blocked_id=p.author_id)
                     or (b.user_id=p.author_id and b.blocked_id=?))
            """;

    private final CommunityAppeals appeals;
    public CommunityService(JdbcTemplate jdbc, ObjectMapper json, TicketRateLimiter limits, NotificationService notifications, CommunityAppeals appeals) {
        this.appeals = appeals;
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.json = json;
        this.limits = limits;
    }

    public boolean enabled() {
        return jdbc.queryForObject("select count(*) from community_setting where id=1 and enabled=true", Integer.class) == 1;
    }

    void requireEnabled() {
        if (!enabled()) throw new BusinessException(503, "社区暂未开放");
    }

    void requireWriting(long user) {
        requireEnabled();
        if (jdbc.queryForObject("select count(*) from community_mute where user_id=? and until_at>utc_timestamp()", Integer.class, user) > 0)
            throw new BusinessException(403, "当前处于社区禁言期");
    }

    static String field(String value, int max) {
        if (value == null || value.isBlank() || value.length() > max) throw new BusinessException(400, "内容为空或超过长度限制");
        return value.strip();
    }

    static Item check(Item item) {
        if (item == null || item.day < 1 || item.day > 7 || item.level < 1 || item.level > 5
                || item.time == null || !item.time.matches("([01][0-9]|2[0-3]):[0-5][0-9]")
                || item.minutes < 1 || java.time.LocalTime.parse(item.time).toSecondOfDay()/60 + (long) item.minutes >= 1440)
            throw new BusinessException(400, "请检查天数、疲劳等级与时间段，计划需在当天结束");
        return new Item(field(item.title, 80), item.day, item.time, item.minutes, item.level);
    }

    private List<Item> decode(String value) {
        try { return List.of(json.readValue(value, Item[].class)); }
        catch (JsonProcessingException e) { throw new IllegalStateException("无法读取计划", e); }
    }

    String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException("无法保存计划", e); }
    }

    @Transactional
    public long publish(long user, Draft draft) {
        requireWriting(user);
        if (draft.category == null || !CATEGORIES.contains(draft.category) || draft.items == null || draft.items.size() > 28)
            throw new BusinessException(400, "请选择分类，计划最多包含 28 项");
        String title = field(draft.title, 80);
        String content = field(draft.content, 5000);
        List<Item> items = draft.items.stream().map(CommunityService::check).toList();
        limits.checkAndRecord(user, "community_publish", 5, 50);
        ensureProfile(user);
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into community_post(author_id,title,content,category,plan_json,item_count)
                    values (?,?,?,?,?,?)
                    """, new String[]{"id"});
            ps.setLong(1, user);
            ps.setString(2, title);
            ps.setString(3, content);
            ps.setString(4, draft.category);
            ps.setString(5, encode(items));
            ps.setInt(6, items.size());
            return ps;
        }, keys);
        long post = Objects.requireNonNull(keys.getKey()).longValue();
        metadata(post, draft.kind == null ? "动态" : draft.kind, draft.topics);
        replaceImages(post, draft.image, draft.images);
        return post;
    }

    void ensureProfile(long user) {
        jdbc.update("insert into community_profile(user_id,bio) values(?,'') on duplicate key update user_id=?",user,user);
    }

    private void metadata(long post, String kind, List<String> tags) {
        if (kind != null) {
            if (!Set.of("动态","计划","复盘","打卡","经验","问答","猫猫日记").contains(kind))
                throw new BusinessException(400, "请选择帖子类型");
            if (kind.equals("计划") && jdbc.queryForObject("select item_count from community_post where id=?",Integer.class,post)==0)
                throw new BusinessException(400,"计划分享需要至少一项安排");
            if (!kind.equals("问答")) jdbc.update("update community_post set accepted_comment=null where id=?",post);
            jdbc.update("update community_post set post_kind=case when item_count>0 then '计划' else ? end where id=?",kind,post);
        }
        if (tags == null) return;
        if (tags.size()>3) throw new BusinessException(400,"最多添加三个话题");
        jdbc.update("delete from community_topic where post_id=?",post);
        Set<String> unique=new LinkedHashSet<>();
        for (String raw:tags) {
            String tag=field(raw,24).toLowerCase(Locale.ROOT);
            if (!tag.matches("[\\p{L}\\p{N}_-]{1,24}")) throw new BusinessException(400,"话题仅支持文字、数字、下划线和短横线");
            unique.add(tag);
        }
        for (String tag:unique) jdbc.update("insert into community_topic(post_id,topic) values(?,?)",post,tag);
    }

    private void replaceImages(long post, String legacy, List<String> images) {
        if (images == null && legacy == null) return;
        if (images == null) images = legacy.isBlank() ? List.of() : List.of(legacy);
        if (images.size()>9 || images.stream().anyMatch(s->s==null||s.isBlank())
                || images.stream().mapToLong(String::length).sum()>12*1024*1024)
            throw new BusinessException(400,"最多 9 张图片，合计不超过 9 MB");
        var photos=images.stream().map(CommunityImage::encode).toList();
        jdbc.update("delete from community_photo where post_id=?",post);
        jdbc.update("delete from community_image where post_id=?", post);
        if (photos.isEmpty()) return;
        var cover=photos.size()==1 ? photos.get(0) : CommunityImage.sheet(photos);
        jdbc.update("insert into community_image (post_id,image_data,review_state) values(?,?,'pending')",post,cover);
        if (photos.size()>1) for (int i=0;i<photos.size();i++)
            jdbc.update("insert into community_photo(post_id,position_no,image_data) values(?,?,?)",post,i,photos.get(i));
    }

    public byte[] photo(long user,long post,int index) {
        requireEnabled();
        var rows=jdbc.queryForList("""
                select ph.image_data from community_post p join community_image img on img.post_id=p.id
                join community_photo ph on ph.post_id=p.id
                where p.id=? and ph.position_no=? and (p.author_id=? or img.review_state='approved') and
                """+POST_VISIBLE,byte[].class,post,index,user,user,user);
        if(rows.isEmpty()) throw new BusinessException(404,"图片不存在或不可见");
        return rows.get(0);
    }

    public byte[] image(long user, long post) {
        requireEnabled();
        var rows = jdbc.queryForList("""
                select img.image_data from community_post p join community_image img on img.post_id=p.id
                where p.id=? and (p.author_id=? or img.review_state='approved') and
                """ + POST_VISIBLE, byte[].class, post, user, user, user);
        if (rows.isEmpty()) throw new BusinessException(404, "图片不存在或不可见");
        return rows.get(0);
    }

    byte[] adminImage(long post) {
        var rows = jdbc.queryForList("select image_data from community_image i join community_post p on p.id=i.post_id where p.id=? and p.state<>'withdrawn'", byte[].class, post);
        if (rows.isEmpty()) throw new BusinessException(404, "图片不存在");
        return rows.get(0);
    }

    @Transactional
    public void edit(long user, long post, Edit edit) {
        requireWriting(user);
        if (edit.category == null || !CATEGORIES.contains(edit.category)) throw new BusinessException(400, "请选择分类");
        limits.checkAndRecord(user, "community_edit", 10, 100);
        if (jdbc.update("""
                update community_post set title=?,content=?,category=?,revision=revision+1,featured=false
                where id=? and author_id=? and state='published' and revision=?
                """, field(edit.title, 80), field(edit.content, 5000), edit.category, post, user, edit.revision) != 1)
            throw new BusinessException(409, "帖子已变化或不可编辑，请刷新后重试");
        metadata(post, edit.kind, edit.topics);
        replaceImages(post, edit.image, edit.images);
    }

    public Page<Post> feed(long user, String view, String category, String keyword, int page) {
        requireEnabled();
        return query(user, view, category, keyword, page, false, null);
    }

    public Page<Post> authorPosts(long user, long post, int page) {
        visibleItems(user, post, false);
        return query(user, "author", "", "", page, false, post);
    }

    public Post detail(long user, long id) {
        requireEnabled();
        return query(user, "latest", "", "", 1, false, id).items.stream().findFirst()
                .orElseThrow(() -> new BusinessException(404, "帖子不存在或已下架"));
    }

    Post adminDetail(long id) {
        return query(0, "latest", "", "", 1, true, id).items.stream().findFirst()
                .orElseThrow(() -> new BusinessException(404, "原帖已撤回"));
    }

    Page<Post> adminFeed(String keyword, int page) {
        return query(0, "latest", "", keyword, page, true, null);
    }

    Page<Post> pendingImages(String keyword, int page) {
        return query(0, "pendingImages", "", keyword, page, true, null);
    }

    private Page<Post> query(long user, String view, String category, String keyword, int page, boolean admin, Long id) {
        return query(user,view,category,keyword,page,admin,id,"","",null,null);
    }

    Page<Post> discover(long user,String view,String category,String keyword,int page,String topic,String kind,Long author) {
        return discover(user,view,category,keyword,page,topic,kind,author,null);
    }

    Page<Post> discover(long user,String view,String category,String keyword,int page,String topic,String kind,Long author,Long folder) {
        requireEnabled();
        return query(user,view,category,keyword,page,false,null,topic,kind,author,folder);
    }

    private Page<Post> query(long user,String view,String category,String keyword,int page,boolean admin,Long id,
                             String topic,String kind,Long author,Long folder) {
        String sql = POST_QUERY + (admin ? " where p.state<>'withdrawn'" : " where " + POST_VISIBLE);
        List<Object> args = new ArrayList<>(List.of(user, user, user, user, user, user, user, user));
        if (!admin) args.addAll(List.of(user, user));
        if (id != null && !"author".equals(view)) { sql += " and p.id=?"; args.add(id); }
        switch (view) {
            case "latest", "recommended" -> {}
            case "following" -> {
                sql+=" and exists(select 1 from community_follow f where f.follower_id=? and f.author_id=p.author_id)";
                args.add(user);
            }
            case "hot" -> {
                sql+=" and p.created_at>=?";
                args.add(java.sql.Timestamp.from(java.time.Instant.now().minus(java.time.Duration.ofDays(7))));
            }
            case "pendingImages" -> {
                if (!admin) throw new BusinessException(400, "未知栏目");
                sql += " and p.state='published' and img.review_state='pending'";
            }
            case "featured" -> sql += " and p.featured=true";
            case "author" -> {
                if (id == null) throw new BusinessException(400, "缺少来源帖子");
                sql += " and p.author_id=(select a.author_id from community_post a where a.id=? and a.state='published')";
                args.add(id);
            }
            case "plans" -> sql += " and p.item_count>0";
            case "mine" -> { sql += " and p.author_id=?"; args.add(user); }
            case "saved" -> {
                sql += " and exists(select 1 from community_reaction s where s.post_id=p.id and s.kind='save' and s.user_id=?";
                args.add(user);
                if(folder!=null) {
                    if(folder==0)sql+=" and s.folder_id is null";
                    else {sql+=" and s.folder_id=?";args.add(folder);}
                }
                sql+=")";
            }
            default -> throw new BusinessException(400, "未知栏目");
        }
        if (author!=null) {sql+=" and pr.profile_id=?";args.add(author);}
        if (!topic.isBlank()) {
            sql+=" and exists(select 1 from community_topic t where t.post_id=p.id and t.topic=?)";
            args.add(field(topic,24).toLowerCase(Locale.ROOT));
        }
        if (!kind.isBlank()) {sql+=" and p.post_kind=?";args.add(field(kind,16));}
        if (!category.isBlank()) { sql += " and p.category=?"; args.add(category); }
        if (!keyword.isBlank()) {
            String q = field(keyword, 80);
            sql += " and (locate(?,p.title)>0 or locate(?,p.content)>0 or locate(?,u.nickname)>0 "
                    +"or exists(select 1 from community_topic t where t.post_id=p.id and locate(?,t.topic)>0))";
            args.add(q);
            args.add(q);
            args.add(q);
            args.add(q.startsWith("#") && q.length()>1 ? q.substring(1) : q);
        }
        if (view.equals("hot") || view.equals("recommended")) {
            // Rank only visible posts, using the viewer-filtered comment counts above.
            sql="select ranked.* from ("+sql+") ranked order by (likes+2*saves+2*comments"
                    +(view.equals("recommended") ? "+case when featured then 5 else 0 end+case when is_following then 3 else 0 end" : "")+") desc, id desc";
        } else if (author!=null || "mine".equals(view) || "author".equals(view)) sql+=" order by is_pinned desc,p.id desc";
        else sql += " order by p.id desc";
        sql+=" limit 13 offset ?";
        args.add(offset(page, 12));
        Map<Long,List<String>> tags=new HashMap<>();
        var rows = jdbc.query(sql, (rs, i) -> {
            boolean canReview = admin || rs.getLong("author_id") == user;
            String imageState = rs.getString("review_state");
            boolean hasImage = "approved".equals(imageState) || (canReview && imageState != null);
            return new Post(rs.getLong("id"), rs.getString("title"), rs.getString("content"),
                rs.getString("category"), rs.getString("nickname"), rs.getTimestamp("created_at").toInstant().toString(),
                rs.getLong("author_id") == user, rs.getString("state"), decode(rs.getString("plan_json")),
                rs.getInt("likes"), rs.getBoolean("liked"), rs.getBoolean("saved"), rs.getInt("comments"),
                rs.getInt("revision"), hasImage, rs.getBoolean("featured"), canReview ? imageState : null,
                canReview ? rs.getString("review_note") : null,hasImage?Math.max(1,rs.getInt("photo_count")):0,
                rs.getLong("profile_id"),rs.getBoolean("is_following"),rs.getString("post_kind"),
                tags.computeIfAbsent(rs.getLong("id"), ignored->new ArrayList<>()),
                rs.getBoolean("is_pinned"),rs.getObject("visible_answer",Long.class),rs.getObject("saved_folder",Long.class));
        }, args.toArray());
        if (!tags.isEmpty()) jdbc.query("select post_id,topic from community_topic where post_id in ("+
                String.join(",",Collections.nCopies(tags.size(),"?"))+") order by topic",
                (org.springframework.jdbc.core.RowCallbackHandler) rs->{tags.get(rs.getLong(1)).add(rs.getString(2));},tags.keySet().toArray());
        return new Page<>(rows.stream().limit(12).toList(), rows.size() > 12);
    }

    private static int offset(int page, int size) {
        if (page < 1 || page > 100000) throw new BusinessException(400, "页码无效");
        return (page - 1) * size;
    }

    List<Item> visibleItems(long user, long id, boolean lock) {
        requireEnabled();
        var rows = jdbc.queryForList("select p.plan_json from community_post p where p.id=? and " + POST_VISIBLE
                + (lock ? " for update" : ""), String.class, id, user, user);
        if (rows.isEmpty()) throw new BusinessException(404, "帖子不存在或已下架");
        return decode(rows.get(0));
    }

    @Transactional
    public void withdraw(long user, long id) {
        requireEnabled();
        if (jdbc.update("update community_post set state='withdrawn' where id=? and author_id=? and state<>'withdrawn'", id, user) != 1)
            throw new BusinessException(404, "没有可撤回的帖子");
        appeals.close("post", id);
    }

    @Transactional
    public void react(long user, long id, String kind, boolean active) {
        if (!Set.of("like", "save").contains(kind)) throw new BusinessException(400, "未知操作");
        if (active) requireWriting(user);
        visibleItems(user, id, true);
        if (active) {
            jdbc.update("insert into community_reaction(post_id,user_id,kind) values (?,?,?) on duplicate key update kind=?",
                    id, user, kind, kind);
            if ("like".equals(kind)) {
                long author=jdbc.queryForObject("select author_id from community_post where id=?",Long.class,id);
                notifications.interaction(author,user,"community_like",id,null);
            }
        } else {
            jdbc.update("delete from community_reaction where post_id=? and user_id=? and kind=?", id, user, kind);
        }
    }

    @Transactional
    public void pin(long user,long id,boolean active) {
        requireWriting(user);
        if(subject(user,id,null).author()!=user) throw new BusinessException(403,"只能置顶自己的帖子");
        if(active) jdbc.update("update community_profile set pinned_post=? where user_id=?",id,user);
        else jdbc.update("update community_profile set pinned_post=null where user_id=? and pinned_post=?",user,id);
    }

    @Transactional
    public void answer(long user,long id,Long comment) {
        requireWriting(user);
        if(subject(user,id,null).author()!=user) throw new BusinessException(403,"只有提问者可以采纳回答");
        if(comment!=null && subject(user,id,comment).author()==user)
            throw new BusinessException(400,"请选择其他人的回答");
        if(jdbc.update("update community_post set accepted_comment=? where id=? and post_kind='问答'",comment,id)!=1)
            throw new BusinessException(400,"只有问答帖可以采纳回答");
    }

    public Page<Comment> comments(long user, long id, int page) {
        visibleItems(user, id, false);
        return discussion(user, id, page);
    }

    Page<Comment> discussion(long user, long id, int page) {
        var rows = jdbc.query("""
                select c.*,u.nickname, a.nickname reply_name from community_comment c join `user` u on c.author_id=u.id
                left join community_comment r on r.id=c.reply_to and r.post_id=c.post_id and r.hidden=false
                left join `user` a on a.id=r.author_id and a.status='active' and a.deleted_at is null
                    and not exists(select 1 from community_block b where (b.user_id=? and b.blocked_id=r.author_id)
                           or (b.user_id=r.author_id and b.blocked_id=?))
                where c.post_id=? and u.deleted_at is null and u.status='active' and (?=0 or c.hidden=false)
                and not exists(select 1 from community_block b where (b.user_id=? and b.blocked_id=c.author_id)
                       or (b.user_id=c.author_id and b.blocked_id=?))
                order by case when c.id=(select p.accepted_comment from community_post p where p.id=c.post_id)
                    then 0 else 1 end,c.id desc limit 21 offset ?
                """, (rs, i) -> new Comment(rs.getLong("id"), rs.getString("nickname"), rs.getString("content"),
                rs.getTimestamp("created_at").toInstant().toString(), rs.getLong("author_id") == user,
                rs.getObject("reply_to", Long.class), rs.getString("reply_name"), rs.getBoolean("hidden")),
                user, user, id, user, user, user, offset(page, 20));
        return new Page<>(rows.stream().limit(20).toList(), rows.size() > 20);
    }

    @Transactional
    public void comment(long user, long id, String content) {
        comment(user, id, content, null);
    }

    record Subject(long author, String text, Integer revision, boolean publicImage) {}

    Subject subject(long user, long post, Long comment) {
        visibleItems(user, post, true);
        if (comment == null) return jdbc.queryForObject("""
                select p.author_id,p.title,p.content,p.revision,img.review_state
                from community_post p left join community_image img on img.post_id=p.id where p.id=? for update
                """, (rs, i) -> new Subject(rs.getLong(1), rs.getString(2) + "\n" + rs.getString(3),
                        rs.getInt(4), "approved".equals(rs.getString(5))), post);
        var rows = jdbc.query("""
                select c.author_id,c.content from community_comment c join `user` u on u.id=c.author_id
                where c.post_id=? and c.id=? and c.hidden=false and u.status='active' and u.deleted_at is null
                and not exists(select 1 from community_block b where (b.user_id=? and b.blocked_id=c.author_id)
                       or (b.user_id=c.author_id and b.blocked_id=?)) for update
                """, (rs, i) -> new Subject(rs.getLong(1), rs.getString(2), null, false), post, comment, user, user);
        if (rows.isEmpty()) throw new BusinessException(404, "评论不存在或已隐藏");
        return rows.get(0);
    }

    @Transactional
    public void comment(long user, long id, String content, Long replyTo) {
        requireWriting(user);
        Subject target = subject(user, id, replyTo);
        limits.checkAndRecord(user, "community_comment", 15, 300);
        var keys=new GeneratedKeyHolder();
        String text=field(content,800);
        jdbc.update(connection->{
            var ps=connection.prepareStatement("insert into community_comment(post_id,author_id,content,reply_to) values (?,?,?,?)",new String[]{"id"});
            ps.setLong(1,id);
            ps.setLong(2,user);
            ps.setString(3,text);
            ps.setObject(4,replyTo);
            return ps;
        },keys);
        notifications.interaction(target.author,user,replyTo==null?"community_post":"community_reply",id,
                Objects.requireNonNull(keys.getKey()).longValue());
    }

    @Transactional
    public void removeComment(long user, long id, long commentId) {
        visibleItems(user, id, false);
        if (jdbc.update("delete from community_comment where id=? and post_id=? and author_id=?", commentId, id, user) != 1)
            throw new BusinessException(404, "没有可删除的评论");
        appeals.close("comment", commentId);
    }
}
