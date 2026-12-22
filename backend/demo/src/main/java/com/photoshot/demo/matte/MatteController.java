package com.photoshot.demo.matte;

import com.photoshot.demo.common.ApiResult;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 用户端抠图代理（F-ID-02 / F-STU-02）。
 * 登录态由 AuthInterceptor 统一校验；代理本身不落库、不产生 OSS 对象。
 */
@RestController
@RequestMapping("/api/ai/matte")
@RequiredArgsConstructor
public class MatteController {

    private final MatteService matteService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<MatteResult> matte(@RequestParam("file") MultipartFile file) {
        return ApiResult.ok(matteService.matte(file));
    }

    @GetMapping("/health")
    public ApiResult<MatteHealth> health() {
        return ApiResult.ok(matteService.health());
    }
}
