package com.dayliane.push;

import com.dayliane.common.BusinessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 移动端推送设备登记。
 *
 * <p>职责边界：只回答「这台设备属于哪个账号、是否还能收推送」。
 * 真正的 FCM / APNs 投递需要服务商凭证，属于后续独立任务；本类不做网络调用。
 */
@Service
public class PushDeviceService {

    /** 单账号保留设备上限；超出后淘汰最久未上报的设备，防止异常客户端把表撑大。 */
    static final int MAX_DEVICES_PER_USER = 10;

    private static final int MIN_TOKEN_LENGTH = 8;
    private static final int MAX_TOKEN_LENGTH = 512;
    private static final int MAX_APP_VERSION_LENGTH = 40;
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9:_\\-.=+/]+");
    private static final Pattern APP_VERSION_PATTERN = Pattern.compile("[A-Za-z0-9._\\-+]+");

    private final JdbcTemplate jdbc;

    public PushDeviceService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 注册或刷新一台设备。同一 token 重复上报是幂等更新；
     * 同一台设备换账号登录时，归属会转移到当前账号（旧账号不再收到该设备的推送）。
     */
    public Map<String, Object> register(long userId, Map<String, Object> request) {
        String platform = platform(request.get("platform"));
        String token = token(request.get("token"));
        String appVersion = appVersion(request.get("appVersion"));

        int updated = updateExisting(userId, platform, token, appVersion);
        if (updated == 0) {
            try {
                jdbc.update("""
                        insert into push_device
                            (user_id, platform, token, app_version, enabled, last_seen_at, created_at, updated_at)
                        values (?,?,?,?,true,utc_timestamp(),utc_timestamp(),utc_timestamp())
                        """, userId, platform, token, appVersion);
            } catch (DuplicateKeyException concurrentInsert) {
                // 同一 token 并发首登：唯一键兜底，退化为更新。
                updateExisting(userId, platform, token, appVersion);
            }
        }
        trimDevices(userId);
        return Map.of("ok", true, "platform", platform);
    }

    /**
     * 注销一台设备。退出登录、重装、切换账号都会重复调用，因此保持幂等：
     * 不存在或不属于当前账号时同样返回成功，且不会影响其他账号的登记。
     */
    public Map<String, Object> unregister(long userId, Map<String, Object> request) {
        String token = token(request.get("token"));
        int removed = jdbc.update("delete from push_device where token=? and user_id=?", token, userId);
        return Map.of("ok", true, "removed", removed);
    }

    private int updateExisting(long userId, String platform, String token, String appVersion) {
        return jdbc.update("""
                update push_device
                   set user_id=?, platform=?, app_version=?, enabled=true,
                       last_seen_at=utc_timestamp(), updated_at=utc_timestamp()
                 where token=?
                """, userId, platform, appVersion, token);
    }

    private void trimDevices(long userId) {
        List<Long> ids = jdbc.queryForList("""
                select id from push_device
                 where user_id=? and enabled=true
                 order by last_seen_at desc, id desc
                """, Long.class, userId);
        for (int index = MAX_DEVICES_PER_USER; index < ids.size(); index++) {
            jdbc.update("delete from push_device where id=?", ids.get(index));
        }
    }

    private static String platform(Object raw) {
        String value = text(raw);
        if (value == null) {
            throw new BusinessException(400, "platform is required");
        }
        value = value.toLowerCase(Locale.ROOT);
        if (!"android".equals(value) && !"ios".equals(value)) {
            throw new BusinessException(400, "unsupported platform");
        }
        return value;
    }

    private static String token(Object raw) {
        String value = text(raw);
        if (value == null) {
            throw new BusinessException(400, "token is required");
        }
        if (value.length() < MIN_TOKEN_LENGTH
                || value.length() > MAX_TOKEN_LENGTH
                || !TOKEN_PATTERN.matcher(value).matches()) {
            throw new BusinessException(400, "invalid push token");
        }
        return value;
    }

    private static String appVersion(Object raw) {
        String value = text(raw);
        if (value == null) {
            return null;
        }
        if (value.length() > MAX_APP_VERSION_LENGTH || !APP_VERSION_PATTERN.matcher(value).matches()) {
            throw new BusinessException(400, "invalid appVersion");
        }
        return value;
    }

    private static String text(Object raw) {
        if (!(raw instanceof String value)) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
