package com.photoshot.demo.admin.template.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** 背景模板上下架请求（F-ADM-01）。 */
public record TemplateStatusRequest(
        @Min(value = 0, message = "状态值不合法")
        @Max(value = 1, message = "状态值不合法")
        int status,
        @Size(max = 120, message = "操作原因最长 120 字")
        String reason
) {
}
