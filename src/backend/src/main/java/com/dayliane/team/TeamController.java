package com.dayliane.team;

import com.dayliane.auth.AuthService;
import com.dayliane.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 团队模块用户端接口。
 *
 * 模块开关（{@link TeamSettingService}）：除 {@code GET /teams/settings} 外，所有端点都先校验开关，
 * 关闭时返回 503 + {@code TEAM_FEATURE_DISABLED}。管理端的团队接口不受开关限制。
 */
@RestController
@RequestMapping("/api/v1/teams")
public class TeamController {
    private final TeamService teamService;
    private final AuthService authService;
    private final TeamSettingService teamSettingService;

    public TeamController(TeamService teamService, AuthService authService, TeamSettingService teamSettingService) {
        this.teamService = teamService;
        this.authService = authService;
        this.teamSettingService = teamSettingService;
    }

    /** 开关读取：模块关闭时前端仍需此接口判断状态，故不受开关限制。 */
    @GetMapping("/settings")
    public ApiResponse<Map<String, Object>> settings(HttpServletRequest request) {
        authService.requireUser(request.getHeader("Authorization"));
        return ApiResponse.success(teamSettingService.current());
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(HttpServletRequest request, @RequestBody Map<String, Object> req) {
        long userId = authService.requireUser(request.getHeader("Authorization"));
        teamSettingService.requireEnabled();
        return ApiResponse.success(teamService.createTeam(userId, String.valueOf(req.getOrDefault("name", ""))));
    }

    @GetMapping
    public ApiResponse<Map<String, Object>> list(HttpServletRequest request,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int size,
                                                  @RequestParam(defaultValue = "created_desc") String sort) {
        long userId = authService.requireUser(request.getHeader("Authorization"));
        teamSettingService.requireEnabled();
        return ApiResponse.success(teamService.listTeams(userId, page, size, sort));
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(HttpServletRequest request, @PathVariable long id) {
        long userId = authService.requireUser(request.getHeader("Authorization"));
        teamSettingService.requireEnabled();
        return ApiResponse.success(teamService.teamDetail(id, userId));
    }

    @PostMapping("/join")
    public ApiResponse<Map<String, Object>> join(HttpServletRequest request, @RequestBody Map<String, Object> req) {
        long userId = authService.requireUser(request.getHeader("Authorization"));
        teamSettingService.requireEnabled();
        return ApiResponse.success(teamService.joinTeam(userId, String.valueOf(req.getOrDefault("inviteCode", ""))));
    }

    @GetMapping("/{id}/members")
    public ApiResponse<Map<String, Object>> members(HttpServletRequest request, @PathVariable long id) {
        long userId = authService.requireUser(request.getHeader("Authorization"));
        teamSettingService.requireEnabled();
        teamService.teamDetail(id, userId);
        return ApiResponse.success(Map.of("list", teamService.activeMembers(id), "total", teamService.activeMembers(id).size()));
    }

    @PutMapping("/{teamId}/members/{userId}/role")
    public ApiResponse<Map<String, Object>> role(HttpServletRequest request, @PathVariable long teamId, @PathVariable long userId, @RequestBody Map<String, Object> req) {
        long operatorId = authService.requireUser(request.getHeader("Authorization"));
        teamSettingService.requireEnabled();
        teamService.changeRole(teamId, userId, operatorId, String.valueOf(req.getOrDefault("role", "member")));
        return ApiResponse.success(Map.of("ok", true));
    }

    @DeleteMapping("/{teamId}/members/{userId}")
    public ApiResponse<Map<String, Object>> remove(HttpServletRequest request, @PathVariable long teamId, @PathVariable long userId) {
        long operatorId = authService.requireUser(request.getHeader("Authorization"));
        teamSettingService.requireEnabled();
        teamService.removeMember(teamId, userId, operatorId);
        return ApiResponse.success(Map.of("ok", true));
    }

    @PostMapping("/{id}/regenerate-invite-code")
    public ApiResponse<Map<String, Object>> regenerateInvite(HttpServletRequest request, @PathVariable long id) {
        long userId = authService.requireUser(request.getHeader("Authorization"));
        teamSettingService.requireEnabled();
        return ApiResponse.success(teamService.regenerateInvite(id, userId));
    }
}
