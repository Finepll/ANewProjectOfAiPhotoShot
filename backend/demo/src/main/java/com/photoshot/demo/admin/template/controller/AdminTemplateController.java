package com.photoshot.demo.admin.template.controller;

import com.photoshot.demo.admin.template.dto.TemplateStatusRequest;
import com.photoshot.demo.admin.template.dto.TemplateUpsertRequest;
import com.photoshot.demo.admin.template.service.AdminTemplateService;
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

/** 背景模板 CRUD（F-ADM-01）。管理员写，审计员只读。 */
@RestController
@RequestMapping("/api/admin/templates")
@RequiredArgsConstructor
public class AdminTemplateController {

    private final AdminTemplateService service;

    @PostMapping
    public ApiResult<Map<String, Object>> create(@Valid @RequestBody TemplateUpsertRequest request,
                                                 HttpServletRequest http) {
        return ApiResult.ok(service.create(request, WebUtils.clientIp(http)));
    }

    @PutMapping("/{templateCode}")
    public ApiResult<Map<String, Object>> update(@PathVariable String templateCode,
                                                 @Valid @RequestBody TemplateUpsertRequest request,
                                                 HttpServletRequest http) {
        return ApiResult.ok(service.update(templateCode, request, WebUtils.clientIp(http)));
    }

    @PutMapping("/{templateCode}/status")
    public ApiResult<Map<String, Object>> updateStatus(@PathVariable String templateCode,
                                                       @Valid @RequestBody TemplateStatusRequest request,
                                                       HttpServletRequest http) {
        return ApiResult.ok(service.updateStatus(templateCode, request.status(), request.reason(),
                WebUtils.clientIp(http)));
    }

    @DeleteMapping("/{templateCode}")
    public ApiResult<Void> delete(@PathVariable String templateCode,
                                  @RequestParam(value = "reason", defaultValue = "") String reason,
                                  HttpServletRequest http) {
        service.delete(templateCode, reason, WebUtils.clientIp(http));
        return ApiResult.ok();
    }
}
