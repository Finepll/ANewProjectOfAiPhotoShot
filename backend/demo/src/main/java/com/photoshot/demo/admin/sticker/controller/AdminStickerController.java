package com.photoshot.demo.admin.sticker.controller;

import com.photoshot.demo.admin.sticker.dto.StickerStatusRequest;
import com.photoshot.demo.admin.sticker.dto.StickerUpsertRequest;
import com.photoshot.demo.admin.sticker.service.AdminStickerService;
import com.photoshot.demo.common.ApiResult;
import com.photoshot.demo.common.WebUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 单张图像贴纸 CRUD（F-ADM-01）。管理员写，审计员只读。 */
@RestController
@RequestMapping("/api/admin/stickers")
@RequiredArgsConstructor
public class AdminStickerController {

    private final AdminStickerService service;

    @PostMapping
    public ApiResult<Map<String, Object>> create(@Valid @RequestBody StickerUpsertRequest request,
                                                 HttpServletRequest http) {
        return ApiResult.ok(service.create(request, WebUtils.clientIp(http)));
    }

    @PutMapping("/{stickerCode}")
    public ApiResult<Map<String, Object>> update(@PathVariable String stickerCode,
                                                 @Valid @RequestBody StickerUpsertRequest request,
                                                 HttpServletRequest http) {
        return ApiResult.ok(service.update(stickerCode, request, WebUtils.clientIp(http)));
    }

    @PutMapping("/{stickerCode}/status")
    public ApiResult<Map<String, Object>> updateStatus(@PathVariable String stickerCode,
                                                       @Valid @RequestBody StickerStatusRequest request,
                                                       HttpServletRequest http) {
        return ApiResult.ok(service.updateStatus(stickerCode, request.status(), request.reason(),
                WebUtils.clientIp(http)));
    }

    @DeleteMapping("/{stickerCode}")
    public ApiResult<Void> delete(@PathVariable String stickerCode,
                                  @RequestParam(value = "reason", defaultValue = "") String reason,
                                  HttpServletRequest http) {
        service.delete(stickerCode, reason, WebUtils.clientIp(http));
        return ApiResult.ok();
    }
}
