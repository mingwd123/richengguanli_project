package com.dayliane.community;

import com.dayliane.auth.AuthService;
import com.dayliane.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/community")
public class CommunityController {
    private final AuthService auth;
    private final CommunityService community;
    private final CommunityAppeals appeals;
    private final CommunityPlanService plans;
    private final CommunitySafety safety;

    public CommunityController(AuthService auth, CommunityService community, CommunityPlanService plans, CommunitySafety safety, CommunityAppeals appeals) {
        this.appeals = appeals;
        this.safety = safety;
        this.auth = auth;
        this.community = community;
        this.plans = plans;
    }

    private long user(HttpServletRequest request) {
        return auth.requireUser(request.getHeader("Authorization"));
    }

    @GetMapping("/settings")
    public ApiResponse<?> settings(HttpServletRequest request) {
        user(request);
        return ApiResponse.success(Map.of("enabled", community.enabled()));
    }

    @GetMapping("/appeals")
    public ApiResponse<?> appeals(HttpServletRequest request, @RequestParam(defaultValue="1") int page) {
        long actor = user(request);
        community.requireEnabled();
        return ApiResponse.success(appeals.list(actor, page));
    }

    record Appeal(String reason) {}

    @PostMapping("/appeals/{id}")
    public ApiResponse<?> appeal(HttpServletRequest request, @PathVariable long id, @RequestBody Appeal body) {
        long actor = user(request);
        community.requireEnabled();
        appeals.submit(actor, id, body.reason());
        return ApiResponse.success(true);
    }

    @GetMapping("/posts")
    public ApiResponse<?> feed(HttpServletRequest request, @RequestParam(defaultValue="latest") String view,
                               @RequestParam(defaultValue="") String category, @RequestParam(defaultValue="") String keyword,
                               @RequestParam(defaultValue="1") int page) {
        return ApiResponse.success(community.feed(user(request), view, category, keyword, page));
    }

    @PostMapping("/posts")
    public ApiResponse<?> publish(HttpServletRequest request, @RequestBody CommunityService.Draft draft) {
        return ApiResponse.success(community.publish(user(request), draft));
    }

    @GetMapping("/posts/{id}")
    public ApiResponse<?> detail(HttpServletRequest request, @PathVariable long id) {
        return ApiResponse.success(community.detail(user(request), id));
    }

    @GetMapping("/posts/{id}/author")
    public ApiResponse<?> author(HttpServletRequest request, @PathVariable long id, @RequestParam(defaultValue="1") int page) {
        return ApiResponse.success(community.authorPosts(user(request), id, page));
    }

    @GetMapping("/posts/{id}/image")
    public org.springframework.http.ResponseEntity<byte[]> image(HttpServletRequest request, @PathVariable long id) {
        return imageResponse(community.image(user(request), id));
    }

    static org.springframework.http.ResponseEntity<byte[]> imageResponse(byte[] bytes) {
        return org.springframework.http.ResponseEntity.ok().header("Cache-Control", "private, no-store")
                .header("X-Content-Type-Options", "nosniff").contentType(org.springframework.http.MediaType.IMAGE_JPEG).body(bytes);
    }

    @PutMapping("/posts/{id}")
    public ApiResponse<?> edit(HttpServletRequest request, @PathVariable long id, @RequestBody CommunityService.Edit body) {
        community.edit(user(request), id, body);
        return ApiResponse.success(true);
    }

    public record Target(Long commentId, String reason, Integer revision) {}

    @PostMapping("/posts/{id}/reports")
    public ApiResponse<?> report(HttpServletRequest request, @PathVariable long id, @RequestBody Target target) {
        safety.report(user(request), id, target.commentId(), target.reason(), target.revision());
        return ApiResponse.success(true);
    }

    @PostMapping("/posts/{id}/block")
    public ApiResponse<?> block(HttpServletRequest request, @PathVariable long id, @RequestBody Target target) {
        safety.block(user(request), id, target.commentId());
        return ApiResponse.success(true);
    }

    @GetMapping("/blocks")
    public ApiResponse<?> blocks(HttpServletRequest request) {
        return ApiResponse.success(safety.blocks(user(request)));
    }

    @DeleteMapping("/blocks/{id}")
    public ApiResponse<?> unblock(HttpServletRequest request, @PathVariable long id) {
        safety.unblock(user(request), id);
        return ApiResponse.success(true);
    }

    @DeleteMapping("/posts/{id}")
    public ApiResponse<?> withdraw(HttpServletRequest request, @PathVariable long id) {
        community.withdraw(user(request), id);
        return ApiResponse.success(true);
    }

    @PutMapping("/posts/{id}/reactions/{kind}")
    public ApiResponse<?> react(HttpServletRequest request, @PathVariable long id, @PathVariable String kind,
                                @RequestParam boolean active) {
        community.react(user(request), id, kind, active);
        return ApiResponse.success(true);
    }

    @GetMapping("/posts/{id}/comments")
    public ApiResponse<?> comments(HttpServletRequest request, @PathVariable long id, @RequestParam(defaultValue="1") int page) {
        return ApiResponse.success(community.comments(user(request), id, page));
    }

    public record Reply(String content, Long replyTo) {}
    @PostMapping("/posts/{id}/comments")
    public ApiResponse<?> comment(HttpServletRequest request, @PathVariable long id, @RequestBody Reply body) {
        community.comment(user(request), id, body.content(), body.replyTo());
        return ApiResponse.success(true);
    }

    @DeleteMapping("/posts/{id}/comments/{commentId}")
    public ApiResponse<?> remove(HttpServletRequest request, @PathVariable long id, @PathVariable long commentId) {
        community.removeComment(user(request), id, commentId);
        return ApiResponse.success(true);
    }

    @GetMapping("/imports")
    public ApiResponse<?> imports(HttpServletRequest request) {
        return ApiResponse.success(plans.history(user(request)));
    }

    @DeleteMapping("/imports/{id}")
    public ApiResponse<?> undo(HttpServletRequest request, @PathVariable long id, @RequestParam java.time.LocalDate start) {
        return ApiResponse.success(plans.undo(user(request), id, start));
    }

    @PostMapping("/posts/{id}/preview")
    public ApiResponse<?> preview(HttpServletRequest request, @PathVariable long id, @RequestBody CommunityPlanService.Request body) {
        return ApiResponse.success(plans.preview(user(request), id, body));
    }

    @PostMapping("/posts/{id}/import")
    public ApiResponse<?> apply(HttpServletRequest request, @PathVariable long id, @RequestBody CommunityPlanService.Request body) {
        return ApiResponse.success(plans.apply(user(request), id, body));
    }
}
