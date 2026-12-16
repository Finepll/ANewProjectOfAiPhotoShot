package com.photoshot.demo.admin.member.controller;

import com.photoshot.demo.admin.member.dto.RefundDecisionRequest;
import com.photoshot.demo.admin.member.service.AdminRefundService;
import com.photoshot.demo.common.ApiResult;
import com.photoshot.demo.common.WebUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 退款审批（F-ADM-07）。 */
@RestController
@RequestMapping("/api/admin/member/refunds")
@RequiredArgsConstructor
public class AdminRefundController {

    private final AdminRefundService service;

    @PostMapping("/{refundNo}/review")
    public ApiResult<Map<String, Object>> review(@PathVariable String refundNo,
                                                 @Valid @RequestBody RefundDecisionRequest request,
                                                 HttpServletRequest http) {
        return ApiResult.ok(service.decide(refundNo, request.action(), request.opinion(),
                request.recycle(), WebUtils.clientIp(http)));
    }
}
