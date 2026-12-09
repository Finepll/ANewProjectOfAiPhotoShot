package com.photoshot.demo.admin.read;

import com.photoshot.demo.common.ApiResult;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 管理后台只读接口（F-ADM-01~07 / F-CLD / F-SRV）。
 * 当前阶段只提供查询；写操作仍由各自的业务接口负责，避免管理端绕过状态机直接改库。
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminReadController {

    private final AdminReadService service;

    @GetMapping("/dashboard/overview")
    public ApiResult<Map<String, Object>> dashboard() {
        return ApiResult.ok(service.dashboard());
    }

    @GetMapping("/templates")
    public ApiResult<Map<String, Object>> templates() {
        return ApiResult.ok(service.templates());
    }

    @GetMapping("/users")
    public ApiResult<Map<String, Object>> users() {
        return ApiResult.ok(service.users());
    }

    @GetMapping("/users/{id}/quota-flows")
    public ApiResult<List<Map<String, Object>>> quotaFlows(@PathVariable String id) {
        String digits = id.replaceAll("\\D", "");
        long userId = digits.isBlank() ? -1 : Long.parseLong(digits);
        return ApiResult.ok(service.quotaFlows(userId));
    }

    @GetMapping("/member/plans")
    public ApiResult<Map<String, Object>> memberPlans() {
        return ApiResult.ok(service.memberPlans());
    }

    @GetMapping("/member/orders")
    public ApiResult<Map<String, Object>> memberOrders() {
        return ApiResult.ok(service.memberOrders());
    }

    @GetMapping("/member/refunds")
    public ApiResult<Map<String, Object>> memberRefunds() {
        return ApiResult.ok(service.memberRefunds());
    }

    @GetMapping("/cloud-tasks")
    public ApiResult<Map<String, Object>> cloudTasks() {
        return ApiResult.ok(service.cloudTasks());
    }

    @GetMapping("/service-ledger")
    public ApiResult<Map<String, Object>> serviceLedger() {
        return ApiResult.ok(service.serviceLedger());
    }

    @GetMapping("/notifications/summary")
    public ApiResult<Map<String, Object>> notifications() {
        return ApiResult.ok(service.notifications());
    }
}
