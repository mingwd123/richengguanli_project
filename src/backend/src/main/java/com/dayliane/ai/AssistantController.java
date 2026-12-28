package com.dayliane.ai;

import com.dayliane.auth.AuthService;
import com.dayliane.common.ApiResponse;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/ai/assistant")
public class AssistantController {
    private final AuthService auth;
    private final AssistantService service;

    public AssistantController(AuthService auth, AssistantService service) {
        this.auth = auth;
        this.service = service;
    }

    @PostMapping("/preview")
    public ApiResponse<Map<String,Object>> preview(@RequestHeader("Authorization") String token,
                                                  @RequestBody AssistantService.Query query,
                                                  @RequestParam(defaultValue="false") boolean local) {
        return ApiResponse.success(service.preview(auth.requireUser(token),query,local));
    }

    @PostMapping("/apply")
    public ApiResponse<Map<String,Object>> apply(@RequestHeader("Authorization") String token,
                                                @RequestBody AssistantService.Selection selection) {
        return ApiResponse.success(service.commit(auth.requireUser(token),selection,false));
    }

    @GetMapping("/status")
    public ApiResponse<Map<String,Object>> lastUndo(@RequestHeader("Authorization") String token) {
        return ApiResponse.success(service.status(auth.requireUser(token)));
    }

    @PostMapping("/undo")
    public ApiResponse<Map<String,Object>> undo(@RequestHeader("Authorization") String token,
                                               @RequestBody AssistantService.Selection selection) {
        return ApiResponse.success(service.commit(auth.requireUser(token),selection,true));
    }

    @PostMapping("/review")
    public ApiResponse<Map<String,Object>> review(@RequestHeader("Authorization") String token,
                                                 @RequestParam String period, @RequestParam(defaultValue="false") boolean generate) {
        return ApiResponse.success(service.review(auth.requireUser(token),period,generate));
    }
}
