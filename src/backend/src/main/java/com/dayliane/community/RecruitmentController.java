package com.dayliane.community;

import com.dayliane.auth.AuthService;
import com.dayliane.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/community/recruitments")
public class RecruitmentController {
    private final AuthService auth;
    private final CommunityRecruitment recruitment;

    public RecruitmentController(AuthService auth,CommunityRecruitment recruitment) {
        this.auth=auth;
        this.recruitment=recruitment;
    }

    private long user(HttpServletRequest request) {
        return auth.requireUser(request.getHeader("Authorization"));
    }

    @GetMapping
    public ApiResponse<?> board(HttpServletRequest request,@RequestParam(defaultValue="discover") String view,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="") String keyword) {
        return ApiResponse.success(recruitment.board(user(request),view,page,keyword));
    }

    @PostMapping
    public ApiResponse<?> publish(HttpServletRequest request,@RequestBody CommunityRecruitment.Draft draft) {
        recruitment.publish(user(request),draft);
        return ApiResponse.success(true);
    }

    record Application(String message) {}

    @PostMapping("/{id}/applications")
    public ApiResponse<?> apply(HttpServletRequest request,@PathVariable long id,@RequestBody Application body) {
        recruitment.apply(user(request),id,body.message());
        return ApiResponse.success(true);
    }

    @DeleteMapping("/{id}/applications/me")
    public ApiResponse<?> withdraw(HttpServletRequest request,@PathVariable long id) {
        recruitment.withdraw(user(request),id);
        return ApiResponse.success(true);
    }

    @PutMapping("/{id}/applications/{application}")
    public ApiResponse<?> review(HttpServletRequest request,@PathVariable long id,@PathVariable long application,
                                 @RequestParam String decision) {
        recruitment.review(user(request),id,application,decision);
        return ApiResponse.success(true);
    }

    @PutMapping("/{id}/close")
    public ApiResponse<?> close(HttpServletRequest request,@PathVariable long id) {
        recruitment.close(user(request),id);
        return ApiResponse.success(true);
    }
}
