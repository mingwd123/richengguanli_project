package com.dayliane.community;

import com.dayliane.admin.AdminService;
import com.dayliane.auth.AuthService;
import com.dayliane.common.ApiResponse;
import com.dayliane.common.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/community")
public class AdminCommunityController {
    private final AuthService auth;
    private final CommunityService community;
    private final CommunityAppeals appeals;
    private final AdminService admins;
    private final JdbcTemplate jdbc;
    private final CommunitySafety safety;

    public AdminCommunityController(AuthService auth, CommunityService community, AdminService admins, JdbcTemplate jdbc, CommunitySafety safety, CommunityAppeals appeals) {
        this.appeals = appeals;
        this.safety = safety;
        this.auth = auth;
        this.community = community;
        this.admins = admins;
        this.jdbc = jdbc;
    }

    private long admin(HttpServletRequest request) {
        return auth.requireAdmin(request.getHeader("Authorization"));
    }

    @GetMapping
    public ApiResponse<?> list(HttpServletRequest request, @RequestParam(defaultValue="") String keyword,
                               @RequestParam(defaultValue="false") boolean pendingImages,
                               @RequestParam(defaultValue="1") int page) {
        admin(request);
        return ApiResponse.success(Map.of("enabled", community.enabled(), "posts", pendingImages
                ? community.pendingImages(keyword, page) : community.adminFeed(keyword, page)));
    }

    @GetMapping("/posts/{id}")
    public ApiResponse<?> detail(HttpServletRequest request, @PathVariable long id) {
        admin(request);
        return ApiResponse.success(community.adminDetail(id));
    }

    @Transactional
    @PutMapping("/posts/{id}/featured")
    public ApiResponse<?> feature(HttpServletRequest request, @PathVariable long id, @RequestParam boolean active,
                                  @RequestParam int revision) {
        long actor = admin(request);
        if (jdbc.update("update community_post set featured=? where id=? and revision=? and state='published' and featured=?",
                active, id, revision, !active) != 1) throw new BusinessException(409, "帖子已变更，请刷新后确认内容");
        admins.writeAdminOperationLog(actor, "feature_community_post", "community_post", id,
                Map.of("featured", !active), Map.of("featured", active), request.getRemoteAddr(), request.getHeader("User-Agent"));
        return ApiResponse.success(true);
    }

    @GetMapping("/posts/{id}/image")
    public org.springframework.http.ResponseEntity<byte[]> image(HttpServletRequest request, @PathVariable long id) {
        admin(request);
        return CommunityController.imageResponse(community.adminImage(id));
    }

    record ImageReview(int revision, Boolean approve, String note) {}

    @Transactional
    @PutMapping("/posts/{id}/image")
    public ApiResponse<?> reviewImage(HttpServletRequest request, @PathVariable long id, @RequestBody ImageReview body) {
        long actor = admin(request);
        if (body.approve() == null) throw new BusinessException(400, "请选择图片审核结果");
        safety.reviewImage(id, body.revision(), body.approve(), body.note());
        admins.writeAdminOperationLog(actor, "review_community_image", "community_post", id,
                Map.of("revision", body.revision()), Map.of("approved", body.approve()),
                request.getRemoteAddr(), request.getHeader("User-Agent"));
        return ApiResponse.success(true);
    }

    @Transactional
    @GetMapping("/reports/{id}/image")
    public org.springframework.http.ResponseEntity<byte[]> evidence(HttpServletRequest request, @PathVariable long id) {
        long actor = admin(request);
        byte[] image = safety.evidence(id);
        admins.writeAdminOperationLog(actor, "view_community_evidence", "community_report", id,
                Map.of(), Map.of(), request.getRemoteAddr(), request.getHeader("User-Agent"));
        return CommunityController.imageResponse(image);
    }

    @GetMapping("/appeals")
    public ApiResponse<?> appeals(HttpServletRequest request, @RequestParam(defaultValue="1") int page,
                                  @RequestParam(defaultValue="false") boolean reviewed) {
        admin(request);
        return ApiResponse.success(appeals.list(null, page, reviewed));
    }

    record Review(Boolean approve, String reply) {}

    @Transactional
    @PutMapping("/appeals/{id}")
    public ApiResponse<?> review(HttpServletRequest request, @PathVariable long id, @RequestBody Review body) {
        long actor = admin(request);
        if (body.approve() == null) throw new BusinessException(400, "请选择复核结果");
        var result = appeals.review(id, body.approve(), body.reply());
        admins.writeAdminOperationLog(actor, "review_community_appeal", "community_case", id, Map.of(), result,
                request.getRemoteAddr(), request.getHeader("User-Agent"));
        return ApiResponse.success(true);
    }

    @GetMapping("/reports")
    public ApiResponse<?> reports(HttpServletRequest request, @RequestParam boolean pending, @RequestParam int page) {
        admin(request);
        return ApiResponse.success(safety.reports(pending, page));
    }

    @Transactional
    @PutMapping("/reports/{id}")
    public ApiResponse<?> resolve(HttpServletRequest request, @PathVariable long id, @RequestParam String action) {
        long actor = admin(request);
        Map<String,Object> result = safety.resolve(id, action);
        admins.writeAdminOperationLog(actor, "community_" + action, "community_report", id, Map.of(), result,
                request.getRemoteAddr(), request.getHeader("User-Agent"));
        return ApiResponse.success(true);
    }

    @Transactional
    @PutMapping("/comments/{id}/hidden")
    public ApiResponse<?> commentHidden(HttpServletRequest request, @PathVariable long id, @RequestParam boolean hidden) {
        long actor = admin(request);
        if (jdbc.update("update community_comment set hidden=? where id=? and hidden=?", hidden, id, !hidden) != 1)
            throw new BusinessException(409, "评论状态已变化");
        if (hidden) appeals.record("comment", id);
        else appeals.close("comment", id);
        admins.writeAdminOperationLog(actor, "moderate_community_comment", "community_comment", id,
                Map.of("hidden", !hidden), Map.of("hidden", hidden), request.getRemoteAddr(), request.getHeader("User-Agent"));
        return ApiResponse.success(true);
    }

    @GetMapping("/posts/{id}/comments")
    public ApiResponse<?> comments(HttpServletRequest request, @PathVariable long id, @RequestParam(defaultValue="1") int page) {
        admin(request);
        return ApiResponse.success(community.discussion(0, id, page));
    }

    @Transactional
    @PutMapping("/settings")
    public ApiResponse<?> settings(HttpServletRequest request, @RequestParam boolean enabled) {
        long actor = admin(request);
        admins.requireSuperAdmin(actor);
        Boolean old = jdbc.queryForObject("select enabled from community_setting where id=1 for update", Boolean.class);
        if (!Boolean.valueOf(enabled).equals(old)) {
            jdbc.update("update community_setting set enabled=? where id=1", enabled);
            admins.writeAdminOperationLog(actor, "set_community_enabled", "community_setting", 1L,
                    Map.of("enabled", old), Map.of("enabled", enabled), request.getRemoteAddr(), request.getHeader("User-Agent"));
        }
        return ApiResponse.success(enabled);
    }

    @Transactional
    @PutMapping("/posts/{id}/hidden")
    public ApiResponse<?> moderate(HttpServletRequest request, @PathVariable long id, @RequestParam boolean hidden) {
        long actor = admin(request);
        String before = hidden ? "published" : "hidden";
        String after = hidden ? "hidden" : "published";
        if (jdbc.update("update community_post set state=?,featured=false where id=? and state=?", after, id, before) != 1)
            throw new BusinessException(409, "帖子状态已变化，请刷新");
        if (hidden) appeals.record("post", id);
        else appeals.close("post", id);
        admins.writeAdminOperationLog(actor, "moderate_community_post", "community_post", id, Map.of("state", before),
                Map.of("state", after), request.getRemoteAddr(), request.getHeader("User-Agent"));
        return ApiResponse.success(true);
    }
}
