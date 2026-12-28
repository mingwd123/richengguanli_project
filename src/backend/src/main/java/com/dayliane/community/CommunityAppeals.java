package com.dayliane.community;

import com.dayliane.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Map;

@Service
public class CommunityAppeals {
    public record Entry(long id, String kind, String summary, String until, String state,
                        String reason, String reply, String submittedAt, String reviewedAt, boolean active,
                        Long subject, Long target, Long post) {}
    private final JdbcTemplate jdbc;
    private static final String ACTIVE = "active=true and (until_at is null or until_at>utc_timestamp())";

    public CommunityAppeals(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    // Runs in the same transaction as the moderation action, after locking its target.
    void record(String kind, long target) {
        String source = switch (kind) {
            case "post" -> "select author_id,'post',id,title,null from community_post where id=?";
            case "comment" -> "select author_id,'comment',id,content,null from community_comment where id=?";
            case "mute" -> "select user_id,'mute',user_id,'社区禁言',until_at from community_mute where user_id=?";
            default -> throw new IllegalArgumentException(kind);
        };
        jdbc.update("insert into community_case(subject_id,kind,target_id,summary,until_at) " + source, target);
    }

    void close(String kind, long target) {
        jdbc.update("""
            update community_case set active=null, state=case when state in ('open','pending') then 'closed' else state end
            where kind=? and target_id=? and active=true
            """, kind, target);
    }

    private static String iso(Timestamp value) {
        return value == null ? null : value.toInstant().toString();
    }

    CommunityService.Page<Entry> list(Long user, int page) {
        return list(user, page, false);
    }

    // Never expose a reporter's identity or their private statement to the subject.
    CommunityService.Page<Entry> list(Long user, int page, boolean reviewed) {
        if (page < 1 || page > 100000) throw new BusinessException(400, "无效页码");
        String filter = user != null ? "subject_id=?" :
                reviewed ? "reviewed_at is not null" : "state='pending' and " + ACTIVE;
        int offset = (page - 1) * 20;
        var rows = jdbc.query("select *,case when " + ACTIVE + " then true else false end in_force,"
                        + "case when kind='post' then target_id when kind='comment' then "
                        + "(select c.post_id from community_comment c where c.id=community_case.target_id) end post_ref from community_case where "
                        + filter + " order by id desc limit 21 offset ?",
                (rs, i) -> {
                    boolean active = rs.getBoolean("in_force");
                    String state = rs.getString("state");
                    if (!active && ("pending".equals(state) || "open".equals(state))) state = "closed";
                    return new Entry(rs.getLong("id"), rs.getString("kind"), rs.getString("summary"),
                            iso(rs.getTimestamp("until_at")), state, rs.getString("reason"), rs.getString("reply"),
                            iso(rs.getTimestamp("submitted_at")), iso(rs.getTimestamp("reviewed_at")), active,
                            user == null ? rs.getLong("subject_id") : null, user == null ? rs.getLong("target_id") : null,
                            user == null ? rs.getObject("post_ref", Long.class) : null);
                }, user == null ? new Object[]{offset} : new Object[]{user, offset});
        return new CommunityService.Page<>(rows.stream().limit(20).toList(), rows.size() > 20);
    }

    @Transactional
    public void submit(long user, long id, String reason) {
        if (jdbc.update("update community_case set reason=?,submitted_at=utc_timestamp(),state='pending' "
                + "where id=? and subject_id=? and state='open' and " + ACTIVE,
                CommunityService.field(reason, 500), id, user) != 1) throw stale();
    }

    // Read the target first. Lock/update it before the case, as for a manual restoration.
    @Transactional
    public Map<String,Object> review(long id, boolean approve, String reply) {
        String answer = CommunityService.field(reply, 500);
        var rows = jdbc.queryForList("select kind,target_id from community_case where id=? and state='pending' and " + ACTIVE, id);
        if (rows.isEmpty()) throw stale();
        String kind = (String)rows.get(0).get("kind");
        long target = ((Number)rows.get(0).get("target_id")).longValue();
        if (approve) {
            String restore = switch (kind) {
                case "post" -> "update community_post set state='published' where id=? and state='hidden'";
                case "comment" -> "update community_comment set hidden=false where id=? and hidden=true";
                case "mute" -> "delete from community_mute where user_id=? and until_at>utc_timestamp()";
                default -> throw stale();
            };
            if (jdbc.update(restore, target) != 1) throw stale();
        }
        String decision = approve ? "approved" : "rejected";
        if (jdbc.update("update community_case set state=?,reply=?,reviewed_at=utc_timestamp(),active=? "
                        + "where id=? and state='pending' and " + ACTIVE, decision, answer, approve ? null : Boolean.TRUE, id) != 1)
            throw stale();
        return Map.of("kind", kind, "target", target, "decision", decision);
    }

    private static BusinessException stale() {
        return new BusinessException(409, "该处置不存在、已失效或已处理，请刷新后重试");
    }
}
