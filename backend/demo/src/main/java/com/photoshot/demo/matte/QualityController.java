package com.photoshot.demo.matte;

import com.photoshot.demo.common.ApiResult;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 用户端照片质检代理（F-CAP-03）。
 * 登录态由 AuthInterceptor 统一校验；照片只在内存中转发，不落库、不写 OSS。
 */
@RestController
@RequestMapping("/api/ai/quality")
@RequiredArgsConstructor
public class QualityController {

    private final MatteService matteService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<PhotoQualityResult> quality(@RequestParam("file") MultipartFile file) {
        return ApiResult.ok(matteService.quality(file));
    }
}
