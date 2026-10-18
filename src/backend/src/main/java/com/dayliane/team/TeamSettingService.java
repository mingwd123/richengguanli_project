package com.dayliane.team;

import com.dayliane.admin.AdminService;
import com.dayliane.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 团队模块功能开关：数据库单行配置，默认开启。
 *
 * 与工单开关（TicketSettingService）、注册开关同一套写法：
 * 用户端每次访问都读库，不依赖前端菜单或进程内缓存；超级管理员才能切换，切换写入管理操作日志。
 *
 * 默认值与工单相反：团队是既有在用模块，默认关闭会让所有既有用户的团队功能凭空消失，
 * 因此迁移里初始化为 TRUE，管理端可显式关闭。
 *
 * 关闭时的边界：只拦用户端 TeamController / TeamTaskController，管理端的团队运维接口不受限，
 * 表数据一律保留，再开启即恢复可见。
 */
@Service
public class TeamSettingService {

    private static final long SETTINGS_ID = 1L;
    /** 前端集中处理的统一业务错误标识。 */
    public static final String DISABLED_MESSAGE = "TEAM_FEATURE_DISABLED";

    private final JdbcTemplate jdbc;
    private final AdminService adminService;

    public TeamSettingService(JdbcTemplate jdbc, AdminService adminService) {
        this.jdbc = jdbc;
        this.adminService = adminService;
    }

    public boolean isEnabled() {
        List<Boolean> rows = jdbc.query("select enabled from team_setting where id=?",
                (rs, index) -> rs.getBoolean("enabled"), SETTINGS_ID);
        // 记录缺失时按开启处理：团队是既有功能，无法确认状态时不应让用户突然失去入口。
        return rows.isEmpty() || rows.get(0);
    }

    public void requireEnabled() {
        if (!isEnabled()) throw new BusinessException(503, DISABLED_MESSAGE);
    }

    public Map<String, Object> current() {
        List<Map<String, Object>> rows = jdbc.query(
                "select enabled,version,updated_at from team_setting where id=?",
                (rs, index) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("enabled", rs.getBoolean("enabled"));
                    row.put("version", rs.getLong("version"));
                    row.put("updatedAt", rs.getTimestamp("updated_at"));
                    return row;
                }, SETTINGS_ID);
        if (rows.isEmpty()) return view(true, 0L, null);
        Map<String, Object> row = rows.get(0);
        return view((Boolean) row.get("enabled"),
                (Long) row.get("version"),
                (Timestamp) row.get("updatedAt"));
    }

    public long currentVersion() {
        return ((Number) current().getOrDefault("version", 0L)).longValue();
    }

    @Transactional
    public Map<String, Object> update(boolean enabled, long updatedBy) {
        return update(enabled, updatedBy, null, null);
    }

    @Transactional
    public Map<String, Object> update(boolean enabled, long updatedBy, String ipAddress, String userAgent) {
        Map<String, Object> before = current();
        if (Boolean.TRUE.equals(before.get("enabled")) == enabled && before.get("updatedAt") != null
                && !"".equals(before.get("updatedAt"))) {
            return before;
        }
        int updated = jdbc.update("update team_setting set enabled=?,updated_by=?,version=version+1,updated_at=utc_timestamp() where id=?",
                enabled, updatedBy, SETTINGS_ID);
        if (updated == 0) {
            jdbc.update("insert into team_setting (id,enabled,updated_by,version) values (?,?,?,1)",
                    SETTINGS_ID, enabled, updatedBy);
        }
        Map<String, Object> after = current();
        adminService.writeAdminOperationLog(updatedBy, "set_team_enabled", "team_setting", SETTINGS_ID,
                before, after, ipAddress, userAgent);
        return after;
    }

    private static Map<String, Object> view(boolean enabled, long version, Timestamp updatedAt) {
        return new LinkedHashMap<>(Map.of(
                "enabled", enabled,
                "version", version,
                "updatedAt", updatedAt == null ? "" : OffsetDateTime.ofInstant(updatedAt.toInstant(), ZoneOffset.UTC).toString()));
    }
}
