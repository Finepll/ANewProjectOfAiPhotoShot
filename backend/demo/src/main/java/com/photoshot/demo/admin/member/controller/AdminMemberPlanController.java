package com.photoshot.demo.admin.member.controller;

import com.photoshot.demo.admin.member.dto.MemberPlanStatusRequest;
import com.photoshot.demo.admin.member.dto.MemberPlanUpsertRequest;
import com.photoshot.demo.admin.member.service.AdminMemberPlanService;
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

/**
 * 会员规格 CRUD（F-ADM-05）。
 * 只允许超级管理员 / 运营专员写；审计员只读。
 */
@RestController
@RequestMapping("/api/admin/member/plans")
@RequiredArgsConstructor
public class AdminMemberPlanController {

    private final AdminMemberPlanService service;

    @PostMapping
    public ApiResult<Map<String, Object>> create(@Valid @RequestBody MemberPlanUpsertRequest request,
                                                 HttpServletRequest http) {
        return ApiResult.ok(service.create(request, WebUtils.clientIp(http)));
    }

    @PutMapping("/{planCode}")
    public ApiResult<Map<String, Object>> update(@PathVariable String planCode,
                                                 @Valid @RequestBody MemberPlanUpsertRequest request,
                                                 HttpServletRequest http) {
        return ApiResult.ok(service.update(planCode, request, WebUtils.clientIp(http)));
    }

    @PutMapping("/{planCode}/status")
    public ApiResult<Map<String, Object>> updateStatus(@PathVariable String planCode,
                                                       @Valid @RequestBody MemberPlanStatusRequest request,
                                                       HttpServletRequest http) {
        return ApiResult.ok(service.updateStatus(planCode, request.status(), request.reason(),
                WebUtils.clientIp(http)));
    }

    /** 仅未被订单 / 会员引用的规格可删除；已使用的规格请下架。 */
    @DeleteMapping("/{planCode}")
    public ApiResult<Void> delete(@PathVariable String planCode,
                                  @RequestParam(value = "reason", defaultValue = "") String reason,
                                  HttpServletRequest http) {
        service.delete(planCode, reason, WebUtils.clientIp(http));
        return ApiResult.ok();
    }

}
