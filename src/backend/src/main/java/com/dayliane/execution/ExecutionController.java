package com.dayliane.execution;

import com.dayliane.auth.AuthService;
import com.dayliane.common.ApiResponse;
import com.dayliane.common.BusinessException;
import com.dayliane.execution.ExecutionService.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/execution/{owner}/{kind}/{id}")
public class ExecutionController {
    private final AuthService auth;
    private final ExecutionService service;

    public ExecutionController(AuthService auth, ExecutionService service) {
        this.auth = auth;
        this.service = service;
    }

    private long verify(HttpServletRequest request, long owner) {
        long user = auth.requireUser(request.getHeader("Authorization"));
        if (user != owner) throw new BusinessException(403, "账号已切换，请重新打开任务");
        return user;
    }

    @GetMapping
    public ApiResponse<Snapshot> read(HttpServletRequest request, @PathVariable long owner,
                                      @PathVariable String kind, @PathVariable long id) {
        return ApiResponse.success(service.read(verify(request, owner), kind, id));
    }

    @PutMapping
    public ApiResponse<Snapshot> save(HttpServletRequest request, @PathVariable long owner,
                                      @PathVariable String kind, @PathVariable long id, @RequestBody Sheet sheet) {
        return ApiResponse.success(service.save(verify(request, owner), kind, id, sheet));
    }

    @PostMapping("/focus")
    public ApiResponse<Snapshot> append(HttpServletRequest request, @PathVariable long owner,
                                       @PathVariable String kind, @PathVariable long id, @RequestBody List<Round> rounds) {
        return ApiResponse.success(service.append(verify(request, owner), kind, id, rounds));
    }
}
