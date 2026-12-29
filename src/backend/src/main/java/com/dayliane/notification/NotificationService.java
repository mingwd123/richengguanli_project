package com.dayliane.notification;

import com.dayliane.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

@Service
public class NotificationService {
    private static final List<Integer> DEFAULT_REMINDER_PRESET_MINUTES = List.of(15, 30, 60, 1440);
    private static final int MAX_REMINDER_PRESETS = 8;
    private static final int MAX_REMINDER_OFFSET_MINUTES = 30 * 24 * 60;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public NotificationService(JdbcTemplate jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    public Map<String, Object> listNotifications(long userId, int page, int size, Boolean isRead) {
        return listNotifications(userId, page, size, isRead, "created_desc");
    }

    public Map<String, Object> listNotifications(long userId, int page, int size, Boolean isRead, String sort) {
        return list(userId,page,size,isRead,sort,"");
    }

    public Map<String,Object> interactions(long userId, int page, String filter) {
        String clause = switch (filter) {
            case "all","unread" -> "";
            case "recruit" -> " and related_type in ('recruit_request','recruit_result')";
            case "likes" -> " and related_type='community_like'";
            case "follows" -> " and related_type='community_follow'";
            case "comments" -> " and related_type in ('community_post','community_reply')";
            default -> throw new BusinessException(400,"未知互动类型");
        };
        return list(userId,page,15,"unread".equals(filter)?Boolean.FALSE:null,"created_desc",
                " and type='community' and related_type<>'community_dm'"+clause);
    }

    public int unreadMessages(long userId) {
        return jdbc.queryForObject("select count(*) from notification where user_id=? and type='community' and related_type='community_dm' and is_read=false and deleted_at is null"
                +USER_NOTIFICATION_VISIBILITY,Integer.class,userId);
    }

    public int unreadInteractions(long userId) {
        return jdbc.queryForObject("select count(*) from notification where user_id=? and type='community' and related_type<>'community_dm' and is_read=false and deleted_at is null"
                +USER_NOTIFICATION_VISIBILITY,Integer.class,userId);
    }

    public void readInteractions(long userId) {
        jdbc.update("update notification set is_read=true,read_at=utc_timestamp() where user_id=? and type='community' and related_type<>'community_dm' and deleted_at is null and is_read=false"
                +USER_NOTIFICATION_VISIBILITY,userId);
    }

    private Map<String,Object> list(long userId,int page,int size,Boolean isRead,String sort,String filter) {
        String where = " from notification where user_id=:userId and deleted_at is null" + USER_NOTIFICATION_VISIBILITY + filter;
        MapSqlParameterSource p = new MapSqlParameterSource("userId", userId);
        if (isRead != null) {
            where += " and is_read=:isRead";
            p.addValue("isRead", isRead);
        }
        String order = notificationOrder(sort);
        Integer totalValue = named.queryForObject("select count(*)" + where, p, Integer.class);
        int total = totalValue == null ? 0 : totalValue;
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        p.addValue("limit", safeSize).addValue("offset", (safePage - 1) * safeSize);
        String select = "select id,user_id userId,type,title,content,related_type relatedType,related_id relatedId,reminder_id reminderId,local_date localDate,target_route targetRoute,data_revision dataRevision,is_read isRead,read_at readAt,created_at createdAt";
        List<Map<String, Object>> rows = named.query(select + where + " order by " + order + " limit :limit offset :offset", p, notificationMapper());
        return Map.of("list", rows, "total", total, "page", safePage, "size", safeSize);
    }

    private static String notificationOrder(String sort) {
        return switch (sort == null ? "created_desc" : sort) {
            case "created_desc" -> "created_at desc, id desc";
            case "created_asc" -> "created_at asc, id asc";
            case "unread_first" -> "is_read asc, created_at desc, id desc";
            default -> throw new BusinessException(400, "sort is invalid");
        };
    }

    public long unreadCount(long userId) {
        Integer n = jdbc.queryForObject(
                "select count(*) from notification where user_id=? and is_read=false and deleted_at is null" + USER_NOTIFICATION_VISIBILITY,
                Integer.class, userId);
        return n == null ? 0 : n;
    }

    /** 工单与团队通知对用户可见的条件：对应模块开启（工单还要求未被隐藏）（计划 §八）。 */
    private static final String USER_NOTIFICATION_VISIBILITY =
            " and not (type='ticket' and (not exists (select 1 from ticket_setting ts where ts.id=1 and ts.enabled = true)"
            + " or exists (select 1 from ticket tk where tk.id = notification.related_id and tk.hidden_at is not null)))"
            + """
             and (type<>'community' or (
               exists(select 1 from community_setting cs where cs.id=1 and cs.enabled=true)
               and (community_actor_id is null or exists(
                 select 1 from `user` cu where cu.id=notification.community_actor_id
                   and cu.status='active' and cu.deleted_at is null
                   and not exists(select 1 from community_block b
                     where (b.user_id=notification.user_id and b.blocked_id=cu.id)
                        or (b.user_id=cu.id and b.blocked_id=notification.user_id))))
               and ((related_type='community_follow' and exists(
                 select 1 from community_follow f where f.follower_id=notification.community_actor_id
                   and f.author_id=notification.user_id))
                 or (related_type in ('recruit_request','recruit_result')
                   and not exists(select 1 from team_setting ts where ts.id=1 and ts.enabled=false)
                   and exists(select 1 from community_application ca
                     join community_recruitment cr on cr.id=ca.recruitment_id
                     join team ct on ct.id=cr.team_id and ct.status='active' and ct.deleted_at is null
                     where ca.id=notification.related_id and (
                        (notification.related_type='recruit_result' and ca.applicant_id=notification.user_id)
                        or (notification.related_type='recruit_request' and ca.state='pending'
                          and exists(select 1 from team_member cm where cm.team_id=ct.id and cm.status='active'
                             and cm.user_id=notification.user_id and cm.role in ('owner','admin'))
                          and not exists(select 1 from community_block cb join team_member mg on mg.team_id=ct.id
                             and mg.status='active' and mg.role in ('owner','admin')
                             where (mg.user_id=cb.user_id and ca.applicant_id=cb.blocked_id)
                                or (mg.user_id=cb.blocked_id and ca.applicant_id=cb.user_id)))
                     )))
                 or (related_type='community_dm' and community_actor_id is not null)
                 or (related_type not in ('community_follow','recruit_request','recruit_result','community_dm') and exists(
                   select 1 from community_post cp join `user` au on au.id=cp.author_id
                   where cp.id=notification.related_id and cp.state='published' and au.status='active' and au.deleted_at is null
                   and not exists(select 1 from community_block b where (b.user_id=notification.user_id and b.blocked_id=cp.author_id)
                     or (b.user_id=cp.author_id and b.blocked_id=notification.user_id)))
                   and (related_type<>'community_like' or exists(
                     select 1 from community_reaction r where r.post_id=notification.related_id
                       and r.user_id=notification.community_actor_id and r.kind='like'))
                   and (community_comment_id is null or exists(
                     select 1 from community_comment cc where cc.id=notification.community_comment_id and cc.hidden=false))
                 ))
             ))
            """
            // 团队模块关闭时，团队任务相关通知一并隐藏，避免点进去是 503 的死链。
            + " and not (related_type='team_task'"
            + " and not exists (select 1 from team_setting ts where ts.id=1 and ts.enabled = true))";

    public Map<String, Object> preferences(long userId) {
        List<Map<String, Object>> rows = jdbc.query("select browser_enabled browserEnabled,task_assigned_enabled taskAssignedEnabled,task_status_enabled taskStatusEnabled,reminder_enabled reminderEnabled,fatigue_alert_enabled fatigueAlertEnabled,fatigue_survey_enabled fatigueSurveyEnabled,quiet_start_time quietStartTime,quiet_end_time quietEndTime from notification_preference where user_id=?", (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("browserEnabled", rs.getBoolean("browserEnabled"));
            row.put("taskAssignedEnabled", rs.getBoolean("taskAssignedEnabled"));
            row.put("taskStatusEnabled", rs.getBoolean("taskStatusEnabled"));
            row.put("reminderEnabled", rs.getBoolean("reminderEnabled"));
            row.put("fatigueAlertEnabled", rs.getBoolean("fatigueAlertEnabled"));
            row.put("fatigueSurveyEnabled", rs.getBoolean("fatigueSurveyEnabled"));
            Time quietStart = rs.getTime("quietStartTime");
            Time quietEnd = rs.getTime("quietEndTime");
            row.put("quietStartTime", quietStart == null ? "" : quietStart.toString());
            row.put("quietEndTime", quietEnd == null ? "" : quietEnd.toString());
            return row;
        }, userId);
        Map<String, Object> preferences = new LinkedHashMap<>(rows.isEmpty() ? defaultPreferences() : rows.get(0));
        preferences.put("reminderPresetMinutes", reminderPresetMinutes(userId));
        return preferences;
    }

    @Transactional
    public Map<String, Object> updatePreferences(long userId, Map<String, Object> req) {
        Map<String, Object> current = preferences(userId);
        boolean browserEnabled = bool(req, "browserEnabled", current);
        boolean taskAssignedEnabled = bool(req, "taskAssignedEnabled", current);
        boolean taskStatusEnabled = bool(req, "taskStatusEnabled", current);
        boolean reminderEnabled = bool(req, "reminderEnabled", current);
        boolean fatigueAlertEnabled = bool(req, "fatigueAlertEnabled", current);
        boolean fatigueSurveyEnabled = bool(req, "fatigueSurveyEnabled", current);
        Time quietStartTime = parseOptionalTime(req.containsKey("quietStartTime") ? req.get("quietStartTime") : current.get("quietStartTime"));
        Time quietEndTime = parseOptionalTime(req.containsKey("quietEndTime") ? req.get("quietEndTime") : current.get("quietEndTime"));
        List<Integer> reminderPresetMinutes = reminderPresetMinutes(req, current);
        if (count("select count(*) from notification_preference where user_id=?", userId) == 0) {
            jdbc.update("insert into notification_preference (user_id,browser_enabled,task_assigned_enabled,task_status_enabled,reminder_enabled,fatigue_alert_enabled,fatigue_survey_enabled,quiet_start_time,quiet_end_time) values (?,?,?,?,?,?,?,?,?)",
                    userId, browserEnabled, taskAssignedEnabled, taskStatusEnabled, reminderEnabled, fatigueAlertEnabled, fatigueSurveyEnabled, quietStartTime, quietEndTime);
        } else {
            jdbc.update("update notification_preference set browser_enabled=?,task_assigned_enabled=?,task_status_enabled=?,reminder_enabled=?,fatigue_alert_enabled=?,fatigue_survey_enabled=?,quiet_start_time=?,quiet_end_time=?,updated_at=utc_timestamp() where user_id=?",
                    browserEnabled, taskAssignedEnabled, taskStatusEnabled, reminderEnabled, fatigueAlertEnabled, fatigueSurveyEnabled, quietStartTime, quietEndTime, userId);
        }
        jdbc.update("delete from reminder_preset where user_id=?", userId);
        for (int index = 0; index < reminderPresetMinutes.size(); index++) {
            jdbc.update("insert into reminder_preset (user_id,offset_minutes,sort_order) values (?,?,?)",
                    userId, reminderPresetMinutes.get(index), (index + 1) * 10);
        }
        return preferences(userId);
    }

    public boolean createNotification(long userId, String type, String title, String content,
                                      String relatedType, long relatedId, Long reminderId) {
        return createNotification(userId, type, title, content, relatedType, relatedId, reminderId, null, null, 0L);
    }

    public boolean createNotification(long userId, String type, String title, String content,
                                      String relatedType, Long relatedId, Long reminderId,
                                      LocalDate localDate, String targetRoute, long dataRevision) {
        Map<String, Object> preference = preferences(userId);
        boolean enabled = switch (type) {
            case "reminder" -> (boolean) preference.get("reminderEnabled");
            case "task_assigned" -> (boolean) preference.get("taskAssignedEnabled");
            case "fatigue_plan_warning", "fatigue_actual_warning" -> (boolean) preference.get("fatigueAlertEnabled");
            case "fatigue_survey" -> (boolean) preference.get("fatigueSurveyEnabled");
            default -> !type.startsWith("task_") || (boolean) preference.get("taskStatusEnabled");
        };
        if (!enabled) return false;
        jdbc.update("insert into notification (user_id,type,title,content,related_type,related_id,reminder_id,local_date,target_route,data_revision,is_read) values (?,?,?,?,?,?,?,?,?,?,false)",
                userId, type, title, content, relatedType, relatedId, reminderId, localDate, targetRoute, dataRevision == 0L ? null : dataRevision);
        return true;
    }

    // A like or follow owns one inbox row, even after retries or toggling the action.
    public void interaction(long recipient,long actor,String kind,long target,Long comment) {
        if(recipient==actor)return;
        boolean follow=kind.equals("community_follow");
        String action=switch(kind) {
            case "community_follow" -> " 关注了你";
            case "community_like" -> " 赞了你的动态";
            case "community_post" -> " 评论了你的动态";
            case "community_reply" -> " 回复了你的评论";
            default -> throw new IllegalArgumentException(kind);
        };
        String name=jdbc.queryForObject("select nickname from `user` where id=?",String.class,actor);
        String content=follow?"查看对方的社区主页":jdbc.queryForObject("select title from community_post where id=?",String.class,target);
        String key=comment==null?kind+":"+recipient+":"+actor+":"+target:null;
        jdbc.update("""
            insert into notification(user_id,type,title,content,related_type,related_id,target_route,is_read,
                community_actor_id,community_comment_id,community_event_key)
            values (?,'community',?,?,?,?,?,false,?,?,?) on duplicate key update community_event_key=?
            """,recipient,name+action,content,kind,target,(follow?"/community?profile=":"/community?post=")+target,
            actor,comment,key,key);
    }

    public boolean hasNotificationForDate(long userId, String type, LocalDate localDate) {
        Integer count = jdbc.queryForObject("select count(*) from notification where user_id=? and type=? and local_date=? and deleted_at is null", Integer.class, userId, type, localDate);
        return count != null && count > 0;
    }

    public void readNotification(long id, long userId) {
        int updated = jdbc.update("update notification set is_read=true, read_at=utc_timestamp() where id=? and user_id=? and deleted_at is null", id, userId);
        if (updated == 0) throw new BusinessException(404, "notification not found");
    }

    public void readAll(long userId) {
        jdbc.update("update notification set is_read=true, read_at=utc_timestamp() where user_id=? and deleted_at is null", userId);
    }

    public RowMapper<Map<String, Object>> notificationMapper() {
        return (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong("id"));
            m.put("userId", rs.getLong("userId"));
            m.put("type", rs.getString("type"));
            m.put("title", rs.getString("title"));
            m.put("content", rs.getString("content"));
            m.put("relatedType", rs.getString("relatedType"));
            m.put("relatedId", rs.getObject("relatedId"));
            m.put("reminderId", rs.getObject("reminderId"));
            Object localDate = rs.getObject("localDate");
            m.put("localDate", localDate == null ? "" : localDate.toString());
            m.put("targetRoute", rs.getString("targetRoute"));
            m.put("dataRevision", rs.getObject("dataRevision"));
            m.put("isRead", rs.getBoolean("isRead"));
            m.put("readAt", iso(rs.getTimestamp("readAt")));
            m.put("createdAt", iso(rs.getTimestamp("createdAt")));
            return m;
        };
    }

    private static String iso(Timestamp ts) {
        return ts == null ? "" : OffsetDateTime.ofInstant(ts.toInstant(), ZoneOffset.UTC).toString();
    }

    private static Map<String, Object> defaultPreferences() {
        return Map.of(
                "browserEnabled", false,
                "taskAssignedEnabled", true,
                "taskStatusEnabled", true,
                "reminderEnabled", true,
                "fatigueAlertEnabled", true,
                "fatigueSurveyEnabled", true,
                "quietStartTime", "",
                "quietEndTime", ""
        );
    }

    private List<Integer> reminderPresetMinutes(long userId) {
        List<Integer> values = jdbc.queryForList(
                "select offset_minutes from reminder_preset where user_id=? order by sort_order,id",
                Integer.class, userId);
        return values.isEmpty() ? DEFAULT_REMINDER_PRESET_MINUTES : values;
    }

    private static List<Integer> reminderPresetMinutes(Map<String, Object> req, Map<String, Object> current) {
        if (!req.containsKey("reminderPresetMinutes")) {
            Object existing = current.get("reminderPresetMinutes");
            if (existing instanceof List<?> list) return list.stream().map(NotificationService::positiveInt).toList();
            return DEFAULT_REMINDER_PRESET_MINUTES;
        }
        Object raw = req.get("reminderPresetMinutes");
        if (!(raw instanceof List<?> list)) throw new BusinessException(400, "reminderPresetMinutes must be a list");
        if (list.isEmpty()) throw new BusinessException(400, "at least one reminder preset is required");
        if (list.size() > MAX_REMINDER_PRESETS) throw new BusinessException(400, "too many reminder presets");
        TreeSet<Integer> values = new TreeSet<>();
        for (Object item : list) {
            int minutes = positiveInt(item);
            if (minutes > MAX_REMINDER_OFFSET_MINUTES) throw new BusinessException(400, "reminder preset is too large");
            if (!values.add(minutes)) throw new BusinessException(400, "reminder presets must be unique");
        }
        return List.copyOf(values);
    }

    private static int positiveInt(Object value) {
        try {
            int parsed = value instanceof Number number ? number.intValue() : Integer.parseInt(String.valueOf(value));
            if (parsed <= 0) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException e) {
            throw new BusinessException(400, "reminder preset must be a positive integer");
        }
    }

    private static boolean bool(Map<String, Object> req, String key, Map<String, Object> current) {
        Object value = req.get(key);
        return value == null ? (boolean) current.get(key) : value instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(value));
    }

    private static Time parseOptionalTime(Object value) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        try {
            String text = String.valueOf(value);
            if (text.length() == 5) text += ":00";
            return Time.valueOf(text);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(400, "quiet time is invalid");
        }
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
