package com.dayliane.community;

import com.dayliane.auth.AuthService;
import com.dayliane.common.ApiResponse;
import com.dayliane.notification.NotificationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/community")
public class CommunityPersonalController {
    private final AuthService auth;
    private final CommunityFolders folders;
    private final CommunityMessages messages;
    private final NotificationService notifications;

    public CommunityPersonalController(AuthService auth,CommunityFolders folders,CommunityMessages messages,
                                       NotificationService notifications) {
        this.auth=auth;
        this.folders=folders;
        this.messages=messages;
        this.notifications=notifications;
    }

    private long user(HttpServletRequest request) {
        return auth.requireUser(request.getHeader("Authorization"));
    }

    record Name(String name) {}
    record Text(String text) {}

    @GetMapping("/folders")
    public ApiResponse<?> folders(HttpServletRequest request) {
        return ApiResponse.success(folders.list(user(request)));
    }

    @PostMapping("/folders")
    public ApiResponse<?> create(HttpServletRequest request,@RequestBody Name body) {
        return ApiResponse.success(folders.save(user(request),null,body.name()));
    }

    @PutMapping("/folders/{id}")
    public ApiResponse<?> rename(HttpServletRequest request,@PathVariable long id,@RequestBody Name body) {
        return ApiResponse.success(folders.save(user(request),id,body.name()));
    }

    @DeleteMapping("/folders/{id}")
    public ApiResponse<?> remove(HttpServletRequest request,@PathVariable long id) {
        folders.remove(user(request),id);
        return ApiResponse.success(true);
    }

    @PutMapping("/posts/{id}/folder/{folder}")
    public ApiResponse<?> move(HttpServletRequest request,@PathVariable long id,@PathVariable long folder) {
        folders.move(user(request),id,folder);
        return ApiResponse.success(true);
    }

    @GetMapping("/messages")
    public ApiResponse<?> contacts(HttpServletRequest request) {
        return ApiResponse.success(messages.contacts(user(request)));
    }

    @GetMapping("/messages/unread")
    public ApiResponse<?> unread(HttpServletRequest request) {
        return ApiResponse.success(notifications.unreadMessages(user(request)));
    }

    @GetMapping("/messages/{profile}")
    public ApiResponse<?> history(HttpServletRequest request,@PathVariable long profile,
                                  @RequestParam(required=false) Long before,@RequestParam(required=false) Long after) {
        return ApiResponse.success(messages.history(user(request),profile,before,after));
    }

    @PostMapping("/messages/{profile}")
    public ApiResponse<?> send(HttpServletRequest request,@PathVariable long profile,@RequestBody Text body) {
        return ApiResponse.success(messages.send(user(request),profile,body.text()));
    }

    @PutMapping("/messages/{profile}/read")
    public ApiResponse<?> read(HttpServletRequest request,@PathVariable long profile,@RequestParam long through) {
        messages.read(user(request),profile,through);
        return ApiResponse.success(true);
    }

    @PutMapping("/messages/{profile}/block")
    public ApiResponse<?> block(HttpServletRequest request,@PathVariable long profile) {
        messages.block(user(request),profile);
        return ApiResponse.success(true);
    }
}
