package com.dayliane.push;

import com.dayliane.auth.AuthService;
import com.dayliane.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 移动端推送设备登记接口。
 *
 * <p>移动端在取得 APNs / FCM token 后调用这里登记，退出登录时注销。
 * 接口必须登录后调用，设备与账号的绑定关系由服务端保存，客户端不保存归属信息。
 */
@RestController
@RequestMapping("/api/v1/push/devices")
public class PushDeviceController {

    private final PushDeviceService pushDeviceService;
    private final AuthService authService;

    public PushDeviceController(PushDeviceService pushDeviceService, AuthService authService) {
        this.pushDeviceService = pushDeviceService;
        this.authService = authService;
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> register(HttpServletRequest request,
                                                     @RequestBody(required = false) Map<String, Object> body) {
        long userId = authService.requireUser(request.getHeader("Authorization"));
        return ApiResponse.success(pushDeviceService.register(userId, body == null ? Map.of() : body));
    }

    @DeleteMapping
    public ApiResponse<Map<String, Object>> unregister(HttpServletRequest request,
                                                       @RequestBody(required = false) Map<String, Object> body) {
        long userId = authService.requireUser(request.getHeader("Authorization"));
        return ApiResponse.success(pushDeviceService.unregister(userId, body == null ? Map.of() : body));
    }
}
