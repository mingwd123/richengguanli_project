package com.dayliane.schedule;

import com.dayliane.auth.AuthService;
import com.dayliane.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/schedules")
public class ScheduleAttachmentController {
    private final AuthService auth;
    private final ScheduleAttachmentService attachments;

    public ScheduleAttachmentController(AuthService auth, ScheduleAttachmentService attachments) {
        this.auth = auth;
        this.attachments = attachments;
    }

    @PostMapping(path="/with-attachments", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String,Object>> create(HttpServletRequest request, @RequestPart("schedule") Map<String,Object> form,
                                                 @RequestPart("files") List<MultipartFile> files) {
        return ApiResponse.success(attachments.create(auth.requireUser(request.getHeader("Authorization")),form,files));
    }

    @PostMapping(path="/{id}/attachments", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<List<ScheduleAttachmentService.Info>> append(HttpServletRequest request, @PathVariable long id,
                                                                    @RequestPart("files") List<MultipartFile> files) {
        return ApiResponse.success(attachments.append(auth.requireUser(request.getHeader("Authorization")), id, files));
    }

    @DeleteMapping("/{id}/attachments/{fileId}")
    public ApiResponse<Boolean> remove(HttpServletRequest request, @PathVariable long id, @PathVariable long fileId) {
        attachments.remove(auth.requireUser(request.getHeader("Authorization")), id, fileId);
        return ApiResponse.success(true);
    }

    @GetMapping("/{id}/attachments")
    public ApiResponse<List<ScheduleAttachmentService.Info>> list(HttpServletRequest request, @PathVariable long id) {
        return ApiResponse.success(attachments.list(auth.requireUser(request.getHeader("Authorization")),id));
    }

    @GetMapping("/{id}/attachments/{fileId}")
    public ResponseEntity<byte[]> download(HttpServletRequest request, @PathVariable long id, @PathVariable long fileId) {
        var file = attachments.download(auth.requireUser(request.getHeader("Authorization")),id,fileId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM).cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options","nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(file.name(), StandardCharsets.UTF_8).build().toString())
                .body(file.bytes());
    }
}
