package com.photoshot.demo.admin.user.controller;

import com.photoshot.demo.admin.user.dto.UserQuotaAdjustRequest;
import com.photoshot.demo.admin.user.dto.UserStatusRequest;
import com.photoshot.demo.admin.user.service.AdminUserService;
import com.photoshot.demo.common.ApiResult;
import com.photoshot.demo.common.WebUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 用户封禁 / 解封与额度调整（F-ADM-02）。
 * 只允许超级管理员 / 运营专员写；审计员只读。
 */
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

    private final AdminUserService service;

    @PutMapping("/{id}/status")
    public ApiResult<Map<String, Object>> updateStatus(@PathVariable long id,
                                                       @Valid @RequestBody UserStatusRequest request,
                                                       HttpServletRequest http) {
        return ApiResult.ok(service.updateStatus(id, request.status(), request.reason(),
                WebUtils.clientIp(http)));
    }

    @PutMapping("/{id}/quota")
    public ApiResult<Map<String, Object>> adjustQuota(@PathVariable long id,
                                                      @Valid @RequestBody UserQuotaAdjustRequest request,
                                                      HttpServletRequest http) {
        return ApiResult.ok(service.adjustQuota(id, request, WebUtils.clientIp(http)));
    }
}
