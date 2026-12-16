package com.photoshot.demo.admin.user.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** 用户封禁 / 解封（F-ADM-02） */
public record UserStatusRequest(
        @Min(value = 0, message = "状态值不合法")
        @Max(value = 1, message = "状态值不合法")
        int status,

        @Size(max = 200, message = "封禁原因最长 200 字")
        String reason
) {
}
