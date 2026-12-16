package com.photoshot.demo.admin.member.controller;

import com.photoshot.demo.admin.member.dto.OrderRedeliverRequest;
import com.photoshot.demo.admin.member.service.AdminMemberOrderService;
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

/** 订单人工补发（F-ADM-06）。 */
@RestController
@RequestMapping("/api/admin/member/orders")
@RequiredArgsConstructor
public class AdminMemberOrderController {

    private final AdminMemberOrderService service;

    @PostMapping("/{orderNo}/redeliver")
    public ApiResult<Map<String, Object>> redeliver(@PathVariable String orderNo,
                                                    @Valid @RequestBody OrderRedeliverRequest request,
                                                    HttpServletRequest http) {
        return ApiResult.ok(service.redeliver(orderNo, request.remark(), WebUtils.clientIp(http)));
    }
}
