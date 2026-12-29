package com.photoshot.demo.cloud;

import com.photoshot.demo.common.ApiResult;
import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** C 端云端生成接口（需用户登录态；上行前要求逐次明确授权）。 */
@RestController
@RequestMapping("/api/cloud")
@RequiredArgsConstructor
public class CloudController {

    private final CloudTaskService service;

    @PostMapping(value = "/tasks", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<Map<String, Object>> create(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "capability", required = false) String capability,
            @RequestParam(value = "prompt", required = false) String prompt,
            @RequestParam(value = "paramsJson", required = false) String paramsJson,
            @RequestParam(value = "authScope", required = false) String authScope,
            @RequestParam(value = "authorized", required = false) String authorized) {
        long userId = AuthContext.requireUserId();
        boolean confirmed = "true".equalsIgnoreCase(authorized) || "1".equals(authorized);
        return ApiResult.ok(service.create(userId, file, capability, prompt, paramsJson, authScope, confirmed));
    }

    @GetMapping("/tasks/{taskNo}")
    public ApiResult<Map<String, Object>> get(@PathVariable("taskNo") String taskNo) {
        long userId = AuthContext.requireUserId();
        return ApiResult.ok(service.getTask(userId, taskNo));
    }

    @GetMapping("/tasks/{taskNo}/download")
    public ResponseEntity<?> download(@PathVariable("taskNo") String taskNo) {
        long userId = AuthContext.requireUserId();
        try {
            CloudTaskService.ResultFile file = service.downloadResult(userId, taskNo);
            MediaType mediaType = MediaType.APPLICATION_OCTET_STREAM;
            try {
                mediaType = MediaType.parseMediaType(file.contentType());
            } catch (IllegalArgumentException ignored) {
            }
            ContentDisposition disposition = ContentDisposition.attachment()
                    .filename(file.fileName(), StandardCharsets.UTF_8).build();
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .contentLength(file.bytes().length)
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                    .cacheControl(CacheControl.noStore())
                    .body(file.bytes());
        } catch (BizException exception) {
            int status = switch (exception.getCode()) {
                case ErrorCodes.CLOUD_TASK_NOT_FOUND -> HttpStatus.NOT_FOUND.value();
                case ErrorCodes.CLOUD_TASK_STATE_INVALID -> HttpStatus.GONE.value();
                default -> HttpStatus.BAD_GATEWAY.value();
            };
            return ResponseEntity.status(status)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ApiResult.fail(exception.getCode(), exception.getMessage()));
        }
    }

    @GetMapping("/tasks")
    public ApiResult<List<Map<String, Object>>> list(
            @RequestParam(value = "limit", defaultValue = "20") int limit) {
        long userId = AuthContext.requireUserId();
        return ApiResult.ok(service.listTasks(userId, limit));
    }

    @PostMapping("/tasks/{taskNo}/cancel")
    public ApiResult<Map<String, Object>> cancel(@PathVariable("taskNo") String taskNo) {
        long userId = AuthContext.requireUserId();
        return ApiResult.ok(service.cancel(userId, taskNo));
    }
}
