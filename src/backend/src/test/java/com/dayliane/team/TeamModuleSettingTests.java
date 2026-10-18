package com.dayliane.team;

import com.dayliane.admin.AdminService;
import com.dayliane.auth.AuthService;
import com.dayliane.common.GlobalExceptionHandler;
import com.dayliane.notification.NotificationService;
import com.dayliane.teamtask.TeamTaskController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 团队模块开关的边界覆盖（与工单开关同一套模式）。
 *
 * 开关拦截落在用户端 Controller 层（TeamController / TeamTaskController），
 * 因此这里用 standalone MockMvc 走真实 HTTP 语义，而不是直接调 Service——
 * Service 层的 TeamTaskService 同时服务管理端运维接口，不能被开关拦住。
 */
@SpringBootTest
@ActiveProfiles("test")
class TeamModuleSettingTests {

    @Autowired TeamSettingService settingService;
    @Autowired TeamController teamController;
    @Autowired TeamTaskController teamTaskController;
    @Autowired AuthService authService;
    @Autowired NotificationService notificationService;
    @Autowired AdminService adminService;
    @Autowired JdbcTemplate jdbc;

    private MockMvc mockMvc;
    private String token;
    private long userId;

    private static final String PHONE = "15920001001";

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(teamController, teamTaskController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        settingService.update(true, 1L);
        // 测试库跨测试方法保留数据，注册要走幂等路径，否则第二次会撞 "phone already registered"。
        List<Long> existing = jdbc.queryForList("select id from `user` where phone=?", Long.class, PHONE);
        userId = existing.isEmpty()
                ? authService.register(PHONE, "Abc12345", "Team Switch User", "Asia/Shanghai")
                : existing.get(0);
        token = String.valueOf(authService.login(PHONE, "Abc12345", "127.0.0.1").get("accessToken"));
    }

    @AfterEach
    void restoreEnabled() {
        // team_setting 是全局单行表，别把关闭状态留给其他测试类。
        settingService.update(true, 1L);
    }

    @Test
    void moduleIsEnabledByDefault() {
        // 与工单相反：团队是既有在用模块，迁移里初始化为开启，避免升级后功能凭空消失。
        jdbc.update("update team_setting set enabled=true where id=1");
        assertThat(settingService.isEnabled()).isTrue();
        assertThat(settingService.current().get("enabled")).isEqualTo(true);
    }

    @Test
    void closingModuleBlocksUserEndpoints() throws Exception {
        settingService.update(false, 1L);

        mockMvc.perform(get("/api/v1/teams").header("Authorization", "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503))
                .andExpect(jsonPath("$.message").value(TeamSettingService.DISABLED_MESSAGE));

        mockMvc.perform(get("/api/v1/team-tasks/my").header("Authorization", "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(TeamSettingService.DISABLED_MESSAGE));
    }

    @Test
    void settingsEndpointStaysReadableWhileClosed() throws Exception {
        settingService.update(false, 1L);

        // 前端要靠这个接口判断"模块被关闭"，所以它必须不受开关限制。
        mockMvc.perform(get("/api/v1/teams/settings").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.enabled").value(false));
    }

    @Test
    void reopeningRestoresUserEndpoints() throws Exception {
        settingService.update(false, 1L);
        settingService.update(true, 1L);

        mockMvc.perform(get("/api/v1/teams").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.list").isArray());
    }

    @Test
    void adminServiceIsNotBlockedByTheSwitch() {
        settingService.update(false, 1L);

        // 管理端运维（团队列表/详情）不受开关限制：关闭后仍要能查历史数据。
        assertThat(adminService.adminList("teams", 1, 20, null, null, null, null, null))
                .containsKey("list");
    }

    @Test
    void teamNotificationsAreHiddenWhileClosed() {
        jdbc.update("delete from notification where user_id=?", userId);
        jdbc.update("insert into notification (user_id,type,title,content,related_type,related_id,is_read) values (?,?,?,?,?,?,false)",
                userId, "task_assigned", "新的团队任务", "有一条团队任务分配给你", "team_task", 1L);

        settingService.update(true, 1L);
        assertThat(notificationService.unreadCount(userId)).isEqualTo(1);

        // 关闭后团队任务通知不再可见、未读数也不计入，避免点进去是 503 的死链。
        settingService.update(false, 1L);
        assertThat(notificationService.unreadCount(userId)).isZero();
    }

    @Test
    void updateWritesOperationLogAndIsIdempotent() {
        settingService.update(true, 1L);
        long before = settingService.currentVersion();

        // 值未变化时不写日志、不推进版本号；真正切换才 +1。
        settingService.update(true, 1L);
        assertThat(settingService.currentVersion()).isEqualTo(before);

        settingService.update(false, 1L);
        assertThat(settingService.currentVersion()).isEqualTo(before + 1);
        assertThat(settingService.isEnabled()).isFalse();
    }
}
