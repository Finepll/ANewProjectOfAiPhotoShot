package com.photoshot.demo.admin.user.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 人工调整额度（F-ADM-02 / F-SRV-03） */
public record UserQuotaAdjustRequest(
        @Min(value = -100000, message = "单次扣减不能超过 100000")
        @Max(value = 100000, message = "单次发放不能超过 100000")
        int delta,

        @NotBlank(message = "额度调整必须填写原因")
        @Size(max = 120, message = "调整原因最长 120 字")
        String reason
) {
}
