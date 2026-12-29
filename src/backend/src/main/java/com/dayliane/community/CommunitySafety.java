package com.dayliane.community;

import com.dayliane.common.BusinessException;
import com.dayliane.ticket.TicketRateLimiter;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class CommunitySafety {
    private final CommunityService community;
    private final CommunityAppeals appeals;
    private final JdbcTemplate jdbc;
    private final TicketRateLimiter limits;
    private final Duration retention;

    public CommunitySafety(CommunityService community, JdbcTemplate jdbc, TicketRateLimiter limits, CommunityAppeals appeals,
                           @Value("${app.community.evidence-retention-days:30}") int retentionDays) {
        if (retentionDays < 1 || retentionDays > 3650) throw new IllegalArgumentException("举报图片保留天数应在 1 到 3650 之间");
        this.retention = Duration.ofDays(retentionDays);
        this.appeals = appeals;
        this.community = community;
        this.jdbc = jdbc;
        this.limits = limits;
    }

    public record Report(long id, long post, long comment, String author, String reason, String evidence,
                         String state, String createdAt, boolean muted, Integer postRevision,
                         boolean capturedImage, String imageExpiresAt, boolean imageAvailable, boolean previousVersion) {}
    public record Block(long id, String name) {}

    @Transactional
    public void report(long user, long post, Long comment, String reason) {
        report(user, post, comment, reason, null);
    }

    @Transactional
    public void report(long user, long post, Long comment, String reason, Integer revision) {
        var target = community.subject(user, post, comment);
        if (target.author() == user) throw new BusinessException(400, "不能举报自己的内容");
        if (comment == null && revision != null && !revision.equals(target.revision()))
            throw new BusinessException(409, "帖子已更新，请刷新并核对内容后再举报");
        limits.checkAndRecord(user, "community_report", 5, 30);
        try {
            jdbc.update("""
                    insert into community_report(post_id,comment_id,reporter_id,subject_id,reason,evidence,post_revision,captured_image)
                    values(?,?,?,?,?,?,?,?)
                    """, post, comment == null ? 0 : comment, user, target.author(), CommunityService.field(reason, 300),
                    target.text(), target.revision(), target.publicImage());
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(409, "已举报过此内容");
        }
        // subject() holds the post lock until both the text and the image are persisted.
        if (target.publicImage()) jdbc.update("""
                insert into community_report_image(post_id,revision,image_data)
                select post_id,?,image_data from community_image where post_id=? and review_state='approved'
                on duplicate key update revision=?
                """, target.revision(), post, target.revision());
    }

    byte[] evidence(long report) {
        var rows = jdbc.queryForList("""
                select i.image_data from community_report r
                join community_report_image i on i.post_id=r.post_id and i.revision=r.post_revision
                where r.id=? and r.captured_image=true and (r.image_expires_at is null or r.image_expires_at>utc_timestamp())
                """, byte[].class, report);
        if (rows.isEmpty()) throw new BusinessException(404, "没有可用的举报图片或已过保留期");
        return rows.get(0);
    }

    @Scheduled(cron="0 17 * * * *", zone="UTC")
    public void purgeExpiredEvidence() {
        jdbc.update("""
                delete from community_report_image where not exists (
                    select 1 from community_report r where r.post_id=community_report_image.post_id
                    and r.post_revision=community_report_image.revision and r.captured_image=true
                    and (r.image_expires_at is null or r.image_expires_at>utc_timestamp()))
                """);
    }

    void reviewImage(long post, int revision, boolean approve, String note) {
        String reason = approve ? null : CommunityService.field(note, 300);
        if (jdbc.update("update community_post set revision=revision+1 where id=? and state='published' and revision=?",
                post, revision) != 1) throw new BusinessException(409, "帖子发生变化，请刷新后重新核对图片");
        if (jdbc.update("update community_image set review_state=?,review_note=? where post_id=? and review_state='pending'",
                approve ? "approved" : "rejected", reason, post) != 1)
            throw new BusinessException(409, "图片已处理或已移除");
    }

    @Transactional
    public void block(long user, long post, Long comment) {
        long author = community.subject(user, post, comment).author();
        blockAuthor(user,author);
    }

    void blockAuthor(long user,long author) {
        if (author == user) throw new BusinessException(400, "不能屏蔽自己");
        jdbc.update("delete from community_follow where (follower_id=? and author_id=?) or (follower_id=? and author_id=?)",
                user, author, author, user);
        jdbc.update("insert into community_block(user_id,blocked_id) values(?,?) on duplicate key update blocked_id=?", user, author, author);
    }

    public List<Block> blocks(long user) {
        community.requireEnabled();
        return jdbc.query("select u.id,u.nickname from community_block b join `user` u on u.id=b.blocked_id where b.user_id=?",
                (rs, i) -> new Block(rs.getLong(1), rs.getString(2)), user);
    }

    public void unblock(long user, long blocked) {
        community.requireEnabled();
        jdbc.update("delete from community_block where user_id=? and blocked_id=?", user, blocked);
    }

    public CommunityService.Page<Report> reports(boolean pending, int page) {
        if (page < 1 || page > 100000) throw new BusinessException(400, "无效页码");
        var rows = jdbc.query("""
                select r.*,u.nickname,exists(select 1 from community_mute m where m.user_id=r.subject_id and m.until_at>utc_timestamp()) muted,
                    r.captured_image and (r.image_expires_at is null or r.image_expires_at>utc_timestamp()) image_available,
                    r.comment_id=0 and (p.state='withdrawn' or p.revision<>r.post_revision) previous_version
                from community_report r join `user` u on u.id=r.subject_id
                join community_post p on p.id=r.post_id
                where (r.state='pending')=? order by r.id desc limit 21 offset ?
                """, (rs, i) -> new Report(rs.getLong("id"), rs.getLong("post_id"), rs.getLong("comment_id"),
                rs.getString("nickname"), rs.getString("reason"), rs.getString("evidence"), rs.getString("state"),
                rs.getTimestamp("created_at").toInstant().toString(), rs.getBoolean("muted"), rs.getObject("post_revision", Integer.class),
                rs.getBoolean("captured_image"), rs.getTimestamp("image_expires_at") == null ? null :
                rs.getTimestamp("image_expires_at").toInstant().toString(), rs.getBoolean("image_available"),
                rs.getBoolean("previous_version")), pending, (page - 1) * 20);
        return new CommunityService.Page<>(rows.stream().limit(20).toList(), rows.size() > 20);
    }

    // Invoked inside the administrator's audit transaction.
    Map<String, Object> resolve(long report, String action) {
        var rows = jdbc.queryForList("select post_id,comment_id,subject_id,state,post_revision from community_report where id=? for update", report);
        if (rows.isEmpty()) throw new BusinessException(404, "举报不存在");
        var row = rows.get(0);
        long subject = ((Number)row.get("subject_id")).longValue();
        long post = ((Number)row.get("post_id")).longValue();
        long comment = ((Number)row.get("comment_id")).longValue();
        switch (action) {
            case "mute", "unmute" -> {
                if (!"hidden".equals(row.get("state")) && !"confirmed".equals(row.get("state")))
                    throw new BusinessException(409, "仅可针对已确认违规的举报调整禁言");
                if ("mute".equals(action)) {
                    Timestamp until = Timestamp.from(Instant.now().plus(Duration.ofDays(7)));
                    jdbc.update("insert into community_mute(user_id,until_at) values (?,?) on duplicate key update until_at=?", subject, until, until);
                } else jdbc.update("delete from community_mute where user_id=?", subject);
                appeals.close("mute", subject);
                if ("mute".equals(action)) appeals.record("mute", subject);
            }
            case "hidden", "confirmed", "dismissed" -> {
                if (!"pending".equals(row.get("state"))) throw new BusinessException(409, "举报已处理");
                if (!"dismissed".equals(action)) {
                    boolean previous = comment == 0 && Boolean.TRUE.equals(jdbc.queryForObject("""
                            select state='withdrawn' or revision<>? from community_post where id=? for update
                            """, Boolean.class, row.get("post_revision"), post));
                    if (previous != "confirmed".equals(action))
                        throw new BusinessException(409, "帖子版本已变化，请刷新举报列表后重新核对");
                }
                if ("hidden".equals(action)) {
                    if (comment == 0) {
                        if (jdbc.update("update community_post set state='hidden',featured=false where id=? and state='published'", post) == 1)
                            appeals.record("post", post);
                    } else if (jdbc.update("update community_comment set hidden=true where post_id=? and id=? and hidden=false", post, comment) == 1)
                        appeals.record("comment", comment);
                }
                jdbc.update("""
                        update community_report set state=?,resolved_at=utc_timestamp(),
                        image_expires_at=case when captured_image=true then ? else null end where id=?
                        """, action, Timestamp.from(Instant.now().plus(retention)), report);
            }
            default -> throw new BusinessException(400, "无效操作");
        }
        return Map.of("action", action, "subject", subject, "post", post, "comment", comment);
    }
}
