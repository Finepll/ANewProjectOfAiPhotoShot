package com.photoshot.demo.material.controller;

import com.photoshot.demo.common.ApiResult;
import com.photoshot.demo.material.service.PublicMaterialService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 小程序公开素材 manifest：无需登录，只返回已上架的模板与贴纸。 */
@RestController
@RequestMapping("/api/materials")
@RequiredArgsConstructor
public class PublicMaterialController {

    private final PublicMaterialService service;

    @GetMapping("/manifest")
    public ApiResult<Map<String, Object>> manifest() {
        return ApiResult.ok(service.manifest());
    }
}
