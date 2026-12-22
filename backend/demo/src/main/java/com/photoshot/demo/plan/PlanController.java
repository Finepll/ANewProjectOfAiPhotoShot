package com.photoshot.demo.plan;

import com.photoshot.demo.common.ApiResult;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class PlanController {

    private static final Logger log = LoggerFactory.getLogger(PlanController.class);

    private final PlanService service;
    private final PlanRateLimiter rateLimiter;

    public record PlanRequest(String text) {
    }

    @PostMapping("/plan")
    public ApiResult<PlanResponse> plan(@RequestBody(required = false) PlanRequest request) {
        long userId = AuthContext.requireUserId();
        rateLimiter.check(userId);
        try {
            return ApiResult.ok(service.create(request == null ? null : request.text()));
        } catch (IllegalArgumentException e) {
            String message = e.getMessage() == null ? "请求参数不合法" : e.getMessage();
            return ApiResult.fail(ErrorCodes.PARAM_INVALID, message);
        } catch (IllegalStateException e) {
            log.error("计划解析失败", e);
            return ApiResult.fail(ErrorCodes.INTERNAL_ERROR, "计划解析失败，请稍后重试");
        }
    }
}
