package com.photoshot.demo.oss;

import com.photoshot.demo.common.ApiResult;
import com.photoshot.demo.security.AuthContext;
import com.photoshot.demo.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 管理端 OSS 素材上传与留痕查询。
 *
 * /api/admin/** 由 AuthInterceptor 强制校验管理员令牌；上传成功后 URL 一定先写入
 * app_oss_object，再返回给前端。
 */
@RestController
@RequestMapping("/api/admin/files")
@RequiredArgsConstructor
public class AdminOssFileController {

    private final OssStorageService storageService;

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<OssUploadResult> upload(@RequestParam("file") MultipartFile file,
                                             @RequestParam(value = "category", defaultValue = "OTHER") String category,
                                             @RequestParam(value = "bizType", defaultValue = "") String bizType,
                                             @RequestParam(value = "bizId", defaultValue = "") String bizId) {
        LoginUser uploader = AuthContext.require();
        return ApiResult.ok(storageService.upload(file, category, bizType, bizId, uploader));
    }

    @GetMapping("/traces")
    public ApiResult<List<OssObjectDao.OssObjectRow>> traces(
            @RequestParam(value = "category", defaultValue = "") String category,
            @RequestParam(value = "limit", defaultValue = "50") int limit) {
        return ApiResult.ok(storageService.list(category, limit));
    }
}
