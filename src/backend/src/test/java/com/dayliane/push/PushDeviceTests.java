package com.dayliane.push;

import com.dayliane.auth.AuthService;
import com.dayliane.common.GlobalExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * /api/v1/push/devices 的行为覆盖。
 *
 * <p>用 standalone MockMvc 走真实 HTTP 语义（鉴权头、状态码、响应包装），
 * 而不是直接调 Service——移动端依赖的正是这些契约。
 */
@SpringBootTest
@ActiveProfiles("test")
class PushDeviceTests {

    private static final String PHONE_A = "15920003001";
    private static final String PHONE_B = "15920003002";
    private static final String PASSWORD = "Abc12345";

    @Autowired PushDeviceController pushDeviceController;
    @Autowired AuthService authService;
    @Autowired JdbcTemplate jdbc;

    private MockMvc mockMvc;
    private long userId;
    private long otherUserId;
    private String bearer;
    private String otherBearer;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(pushDeviceController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        userId = ensureUser(PHONE_A, "Push Device A");
        otherUserId = ensureUser(PHONE_B, "Push Device B");
        bearer = "Bearer " + login(PHONE_A);
        otherBearer = "Bearer " + login(PHONE_B);
        jdbc.update("delete from push_device where user_id in (?,?)", userId, otherUserId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from push_device where user_id in (?,?)", userId, otherUserId);
    }

    @Test
    void registerStoresDeviceForCurrentUser() throws Exception {
        mockMvc.perform(post("/api/v1/push/devices")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"platform":"android","token":"test-device-0001","appVersion":"1.0.0"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.ok").value(true))
                .andExpect(jsonPath("$.data.platform").value("android"));

        assertThat(jdbc.queryForObject(
                "select user_id from push_device where token=?", Long.class, "test-device-0001"))
                .isEqualTo(userId);
        assertThat(jdbc.queryForObject(
                "select app_version from push_device where token=?", String.class, "test-device-0001"))
                .isEqualTo("1.0.0");
        assertThat(jdbc.queryForObject(
                "select enabled from push_device where token=?", Boolean.class, "test-device-0001"))
                .isTrue();
    }

    @Test
    void reRegisteringSameTokenUpdatesInsteadOfDuplicating() throws Exception {
        register(bearer, "android", "test-device-0002", "1.0.0");
        register(bearer, "android", "test-device-0002", "1.1.0");

        assertThat(deviceCount(userId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select app_version from push_device where token=?", String.class, "test-device-0002"))
                .isEqualTo("1.1.0");
    }

    @Test
    void sharedDeviceMovesToTheLatestAccount() throws Exception {
        register(bearer, "android", "test-device-0003", null);
        // 同一台手机换账号登录：归属必须转移，否则前一个账号会继续收到这个设备的推送。
        register(otherBearer, "ios", "test-device-0003", null);

        assertThat(jdbc.queryForObject(
                "select user_id from push_device where token=?", Long.class, "test-device-0003"))
                .isEqualTo(otherUserId);
        assertThat(deviceCount(userId)).isZero();
    }

    @Test
    void unregisterOnlyRemovesOwnDevice() throws Exception {
        register(bearer, "android", "test-device-0004", null);
        register(otherBearer, "ios", "test-device-0005", null);

        // 拿别人的 token 调注销：接口幂等返回成功，但不能删掉别人的登记。
        mockMvc.perform(delete("/api/v1/push/devices")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"test-device-0005"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.removed").value(0));
        assertThat(deviceCount(otherUserId)).isEqualTo(1);

        mockMvc.perform(delete("/api/v1/push/devices")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"test-device-0004"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.removed").value(1));
        assertThat(deviceCount(userId)).isZero();
    }

    @Test
    void unregisterIsIdempotent() throws Exception {
        register(bearer, "android", "test-device-0006", null);

        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(delete("/api/v1/push/devices")
                            .header("Authorization", bearer)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"token":"test-device-0006"}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }
        assertThat(deviceCount(userId)).isZero();
    }

    @Test
    void rejectsInvalidPayload() throws Exception {
        // 平台白名单
        mockMvc.perform(post("/api/v1/push/devices")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"platform":"windows","token":"test-device-0007"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        // 过短
        mockMvc.perform(post("/api/v1/push/devices")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"platform":"android","token":"short"}
                                """))
                .andExpect(status().isBadRequest());

        // 非法字符（空格）
        mockMvc.perform(post("/api/v1/push/devices")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"platform":"android","token":"test device 0008"}
                                """))
                .andExpect(status().isBadRequest());

        // 缺少 token
        mockMvc.perform(post("/api/v1/push/devices")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"platform":"android"}
                                """))
                .andExpect(status().isBadRequest());

        assertThat(deviceCount(userId)).isZero();
    }

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/v1/push/devices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"platform":"android","token":"test-device-0009"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void keepsOnlyTheMostRecentDevicesPerUser() throws Exception {
        int extra = PushDeviceService.MAX_DEVICES_PER_USER + 2;
        for (int index = 1; index <= extra; index++) {
            register(bearer, "android", String.format("test-cap-token-%04d", index), null);
        }

        assertThat(deviceCount(userId)).isEqualTo(PushDeviceService.MAX_DEVICES_PER_USER);
        // 最早登记的两台被淘汰，最近登记的仍在。
        assertThat(deviceExists("test-cap-token-0001")).isFalse();
        assertThat(deviceExists("test-cap-token-0002")).isFalse();
        assertThat(deviceExists(String.format("test-cap-token-%04d", extra))).isTrue();
    }

    private void register(String authorization, String platform, String token, String appVersion) throws Exception {
        String body = appVersion == null
                ? "{\"platform\":\"" + platform + "\",\"token\":\"" + token + "\"}"
                : "{\"platform\":\"" + platform + "\",\"token\":\"" + token + "\",\"appVersion\":\"" + appVersion + "\"}";
        mockMvc.perform(post("/api/v1/push/devices")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    private long deviceCount(long ownerId) {
        return jdbc.queryForObject(
                "select count(*) from push_device where user_id=?", Long.class, ownerId);
    }

    private boolean deviceExists(String token) {
        return jdbc.queryForObject(
                "select count(*) from push_device where token=?", Long.class, token) > 0;
    }

    private long ensureUser(String phone, String nickname) {
        List<Long> existing = jdbc.queryForList("select id from `user` where phone=?", Long.class, phone);
        return existing.isEmpty()
                ? authService.register(phone, PASSWORD, nickname, "Asia/Shanghai")
                : existing.get(0);
    }

    private String login(String phone) {
        return String.valueOf(authService.login(phone, PASSWORD, "127.0.0.1").get("accessToken"));
    }
}
